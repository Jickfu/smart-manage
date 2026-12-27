import { test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";

// 复用前端锁定的 YAML 解析器，按结构检查，避免注释或 run 脚本伪造声明。
const require = createRequire(
  new URL("../smart-manage-web/package.json", import.meta.url),
);
const { parsers } = require("prettier/plugins/yaml");

function scalar(node) {
  assert.ok(
    ["plain", "quoteDouble", "quoteSingle"].includes(node?.type),
    "必须使用显式标量",
  );
  return node.value;
}

function entries(node) {
  assert.ok(
    ["mapping", "flowMapping"].includes(node?.type),
    "必须使用显式映射",
  );
  const result = new Map();
  for (const item of node.children) {
    const key = scalar(item.children[0].children[0]);
    assert.notEqual(key, "<<", "安全声明不允许 YAML 合并键");
    assert.ok(!result.has(key), `重复的 YAML 键: ${key}`);
    result.set(key, item.children[1].children[0]);
  }
  return result;
}

function sequence(node) {
  assert.ok(
    ["sequence", "flowSequence"].includes(node?.type),
    "必须使用显式列表",
  );
  return node.children.map((item) => item.children[0]);
}

function checkPermissions(node) {
  const permissions = entries(node);
  assert.deepEqual(
    [...permissions.keys()],
    ["contents"],
    "质量门禁只允许 contents 权限",
  );
  assert.equal(
    scalar(permissions.get("contents")),
    "read",
    "质量门禁只允许只读令牌",
  );
}

function checkWorkflow(source) {
  const tree = parsers.yaml.parse(source);
  assert.equal(tree.children.length, 1, "工作流必须只有一个 YAML 文档");
  const body = tree.children[0].children.find(
    (node) => node.type === "documentBody",
  );
  const workflow = entries(body.children[0]);
  checkPermissions(workflow.get("permissions"));

  function visit(node) {
    // 不解析隐式继承，防止安全字段通过锚点、别名或合并绕过检查。
    assert.ok(
      !node.anchor && node.type !== "alias",
      "工作流安全检查不允许 YAML 锚点或别名",
    );
    if (["mapping", "flowMapping"].includes(node.type)) {
      for (const [key, value] of entries(node)) {
        if (key === "uses") {
          assert.match(
            scalar(value),
            /^[\w-]+\/[\w.-]+(?:\/[\w./-]+)?@[a-f0-9]{40}$/,
            "外部 Action 必须固定完整提交 SHA",
          );
        }
        if (key === "permissions") checkPermissions(value);
      }
    }
    for (const child of node.children ?? []) visit(child);
  }
  visit(body);
  return workflow;
}

const validWorkflow = `
name: Fixture
on: pull_request
permissions: { contents: read }
jobs:
  verify:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@${"a".repeat(40)} # v4.4.0
`;

test("仓库全部 GitHub 工作流固定 Action SHA 并使用显式只读权限", () => {
  const directory = new URL("../.github/workflows/", import.meta.url);
  const files = readdirSync(directory).filter((name) => /\.ya?ml$/.test(name));
  assert.ok(files.length > 0);
  for (const name of files)
    checkWorkflow(readFileSync(new URL(name, directory), "utf8"));
});

const qualityGate = readFileSync(
  new URL("../.github/workflows/quality-gate.yml", import.meta.url),
  "utf8",
);

// 矩阵仅声明要跑哪些组合。还要确认对应步骤确实接收了参数，且失败会阻断合并。
function requiredStep(job, command, condition) {
  const steps = sequence(job.get("steps")).map(entries);
  const step = steps.find((item) => command.test(item.get("run")?.value ?? ""));
  assert.ok(step, `缺少质量门禁步骤 ${command}`);
  assert.equal(step.get("if")?.value, condition);
  assert.ok(!step.has("continue-on-error"), "检查失败必须阻断作业");
  return step;
}

function checkQualityGate(source) {
  const workflow = checkWorkflow(source);
  const triggers = entries(workflow.get("on"));
  for (const event of ["push", "pull_request"]) {
    const branches = entries(triggers.get(event)).get("branches");
    assert.ok(
      sequence(branches).map(scalar).includes("main"),
      `缺少 ${event} main 门禁`,
    );
  }
  const jobs = entries(workflow.get("jobs"));
  for (const name of [
    "conventions",
    "windows-tools",
    "design-docs",
    "frontend",
    "backend",
    "migrations",
  ]) {
    const job = entries(jobs.get(name));
    assert.ok(
      !job.has("if") && !job.has("continue-on-error"),
      `${name} 必须执行并通过`,
    );
  }
  const conventions = entries(jobs.get("conventions"));
  requiredStep(conventions, /^\.\/scripts\/verify-module-conventions\.ps1$/);
  requiredStep(
    conventions,
    /^node --test scripts\/workflow-security\.test\.mjs$/,
  );
  const docs = entries(jobs.get("design-docs"));
  requiredStep(docs, /^pnpm test$/);
  requiredStep(docs, /^pnpm build$/);

  const windows = entries(jobs.get("windows-tools"));
  assert.match(scalar(windows.get("runs-on")), /^windows-/);
  for (const command of [
    /^\.\/scripts\/verify-baseline\.tests\.ps1$/,
    /^\.\/scripts\/verify-domain-assembly\.tests\.ps1$/,
    /^node --test scripts\/generate-deployment-keys\.test\.mjs$/,
  ]) {
    assert.equal(scalar(requiredStep(windows, command).get("shell")), "pwsh");
  }
  const backend = entries(jobs.get("backend"));
  requiredStep(
    backend,
    /^find smart-manage-server\/domains /,
    "matrix.profile == '-Pplatform-only'",
  );
  const maven = requiredStep(backend, /^ *mvn .*\$\{\{ matrix\.profile \}\}/m);
  assert.equal(
    scalar(entries(maven.get("env")).get("REDIS_PORT")),
    "${{ job.services.redis.ports['6379'] }}",
  );
  assert.match(
    maven.get("run").value,
    /^\s*-DsmartManage\.testRedisPort=.*\$\{REDIS_PORT:\?.* verify\s*$/m,
  );
  requiredStep(backend, /^\.\/scripts\/verify-ci-artifacts\.ps1 -Redis$/);

  const frontend = entries(jobs.get("frontend"));
  requiredStep(
    frontend,
    /^find smart-manage-web\/src\/domain /,
    "matrix.mode == 'platform-only'",
  );
  requiredStep(frontend, /^pnpm test$/);
  requiredStep(frontend, /^pnpm build$/);
  requiredStep(
    frontend,
    /^\.\/scripts\/verify-ci-artifacts\.ps1 -Frontend \$\{\{ matrix\.mode \}\}$/,
  );
  for (const [name, dimension, expected] of [
    ["backend", "profile", ["", "-Pplatform-only"]],
    ["frontend", "mode", ["current", "platform-only"]],
    ["migrations", "selection", ["", "-PlatformOnly"]],
  ]) {
    const strategy = entries(entries(jobs.get(name)).get("strategy"));
    assert.equal(scalar(strategy.get("fail-fast")), "false");
    const matrix = entries(strategy.get("matrix"));
    assert.deepEqual(
      [...matrix.keys()],
      [dimension],
      `${name} 只允许约定的装配维度`,
    );
    assert.deepEqual(sequence(matrix.get(dimension)).map(scalar), expected);
  }

  const job = entries(jobs.get("migrations"));
  const service = entries(entries(job.get("services")).get("postgres"));
  assert.deepEqual(sequence(service.get("ports")).map(scalar), [
    "127.0.0.1:5432:5432",
  ]);
  const password = scalar(entries(service.get("env")).get("POSTGRES_PASSWORD"));
  assert.ok(
    ["github.run_id", "github.run_attempt", "strategy.job-index"].every((key) =>
      password.includes("${{ " + key + " }}"),
    ),
    "临时库凭据须随运行、重试与装配变化",
  );
  const steps = sequence(job.get("steps")).map(entries);
  const consumers = steps.filter(
    (step) => step.has("env") && entries(step.get("env")).has("PGPASSWORD"),
  );
  assert.equal(consumers.length, 1);
  const step = consumers[0];
  assert.ok(
    !step.has("if") && !step.has("continue-on-error"),
    "空库检查必须实际执行",
  );
  assert.ok(scalar(entries(step.get("env")).get("PGPASSWORD")) === password);
  assert.equal(scalar(step.get("shell")), "pwsh");
  const command = scalar(step.get("run"));
  assert.ok(
    command.startsWith("./scripts/verify-baseline.ps1 ") &&
      command.includes("-DbHost '127.0.0.1'") &&
      command.includes("-PsqlPath /usr/lib/postgresql/16/bin/psql") &&
      command.includes("${{ matrix.selection }}") &&
      !command.includes("-DbPassword"),
    "空库步骤必须使用回环地址和当前装配，凭据仅从环境读取",
  );
}

test("主分支及 PR 覆盖两种装配，检查实际构建结果和 Windows 工具", () => {
  checkQualityGate(qualityGate);
});

test("删除关键触发、跳过装配或丢失测试参数时拒绝通过", () => {
  for (const [original, replacement] of [
    ["pull_request:", "pull_request_target:"],
    ["  migrations:\n", "  migrations:\n    if: false\n"],
    ["find smart-manage-web/src/domain ", "echo "],
    ["-DsmartManage.testRedisPort=", "-Dunused="],
    ["run: pnpm build", "run: echo skipped"],
    ["-Frontend ${{ matrix.mode }}", "-Frontend current"],
    ["verify-ci-artifacts.ps1 -Redis", "verify-ci-artifacts.ps1 -Unused"],
    ["windows-latest", "ubuntu-latest"],
    [
      "mode: ['current', 'platform-only']",
      "mode: ['current', 'platform-only']\n        exclude: [{mode: platform-only}]",
    ],
    [
      "run: ./scripts/verify-baseline.ps1 ",
      "run: echo ./scripts/verify-baseline.ps1 ",
    ],
    [
      "run: pnpm test\n      - name: Build\n",
      "run: echo skipped\n      - name: Build\n",
    ],
  ]) {
    const changed = qualityGate.replaceAll(original, replacement);
    assert.notEqual(changed, qualityGate, `未构造测试场景 ${original}`);
    assert.throws(() => checkQualityGate(changed), original);
  }
});

test("拒绝可变标签、分支、短 SHA 和动态引用", () => {
  for (const reference of [
    "v4",
    "main",
    "a".repeat(7),
    "${{ inputs.action-ref }}",
  ]) {
    assert.throws(() =>
      checkWorkflow(validWorkflow.replace("a".repeat(40), reference)),
    );
  }
});

test("拒绝缺失权限、工作流写权限及作业扩大权限", () => {
  assert.throws(() =>
    checkWorkflow(validWorkflow.replace("permissions: { contents: read }", "")),
  );
  assert.throws(() =>
    checkWorkflow(validWorkflow.replace("contents: read", "contents: write")),
  );
  assert.throws(() =>
    checkWorkflow(
      validWorkflow.replace(
        "    runs-on:",
        "    permissions: write-all\n    runs-on:",
      ),
    ),
  );
  assert.throws(() =>
    checkWorkflow(
      validWorkflow.replace("contents: read", "contents: read, actions: write"),
    ),
  );
});

test("注释不能伪造权限，脚本内的 uses 文本不作为 Action", () => {
  assert.throws(() =>
    checkWorkflow(validWorkflow.replace("permissions:", "# permissions:")),
  );
  checkWorkflow(
    validWorkflow +
      '      - run: |\n          echo "uses: actions/checkout@v4"\n',
  );
});

test("拒绝重复权限键和 YAML 别名继承", () => {
  assert.throws(() =>
    checkWorkflow(
      validWorkflow.replace(
        "contents: read",
        "contents: read, contents: write",
      ),
    ),
  );
  assert.throws(() =>
    checkWorkflow(
      validWorkflow.replace(
        "permissions: { contents: read }",
        "permissions: &policy { contents: read }",
      ),
    ),
  );
  assert.throws(() =>
    checkWorkflow(
      validWorkflow.replace("contents: read", "<<: { contents: read }"),
    ),
  );
});
