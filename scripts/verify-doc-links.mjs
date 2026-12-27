import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, extname, posix, relative, resolve, sep } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

// 使用锁定的 CommonMark/GFM 开发依赖，完整识别多行标题与表格单元格边界。
const require = createRequire(
  new URL("../smart-manage-web/package.json", import.meta.url),
);
const [{ fromMarkdown }, { gfm }, { gfmFromMarkdown }, { parseFragment }] =
  await Promise.all(
    [
      "mdast-util-from-markdown",
      "micromark-extension-gfm",
      "mdast-util-gfm",
      "parse5",
    ].map(
      (specifier) => import(pathToFileURL(require.resolve(specifier)).href),
    ),
  );

// 链接、当前文件锚点和跨文件锚点必须共用相同的 GFM 解析规则。
function parseMarkdown(source) {
  return fromMarkdown(source, {
    extensions: [gfm()],
    mdastExtensions: [gfmFromMarkdown()],
  });
}

function* documentNodes(node) {
  yield node;
  for (const child of node.children ?? []) yield* documentNodes(child);
}

function* documentLinks(ast) {
  for (const node of documentNodes(ast)) {
    if (["link", "image", "definition"].includes(node.type)) yield node;
  }
}

function headingText(node) {
  if (["text", "inlineCode"].includes(node.type)) return node.value;
  if (["image", "imageReference"].includes(node.type)) return node.alt ?? "";
  if (node.type === "break") return " ";
  return (node.children ?? []).map(headingText).join("");
}

function anchorsFromAst(ast) {
  const anchors = new Set();
  for (const node of documentNodes(ast)) {
    if (node.type !== "heading") continue;
    const slug = headingText(node)
      .replace(/\r?\n/g, " ")
      .toLowerCase()
      .replace(/[^\p{L}\p{N}_\- ]/gu, "")
      .replace(/ /g, "-");
    let anchor = slug;
    let occurrence = 0;
    while (anchors.has(anchor)) anchor = `${slug}-${++occurrence}`;
    anchors.add(anchor);
  }
  // 合并真实 HTML 节点后解析，保留跨节点的表格等上下文；代码示例不会进入 HTML 树。
  const html = [...documentNodes(ast)]
    .filter((node) => node.type === "html")
    .map((node) => node.value)
    .join("\n");
  function collectHtmlAnchors(node) {
    for (const attribute of node.attrs ?? []) {
      if (attribute.namespace || attribute.prefix || !attribute.value) continue;
      // id 适用于元素；兼容的 name 锚点只属于 a，不能把 data-id 或其他元素的 name 算进去。
      if (
        attribute.name === "id" ||
        (attribute.name === "name" &&
          node.tagName === "a" &&
          node.namespaceURI === "http://www.w3.org/1999/xhtml")
      ) {
        anchors.add(attribute.value);
      }
    }
    for (const child of node.childNodes ?? []) collectHtmlAnchors(child);
  }
  collectHtmlAnchors(parseFragment(html));
  return anchors;
}

export async function headingAnchors(source) {
  return anchorsFromAst(parseMarkdown(source));
}

// 与源码一同裁剪的模块文档由实际目录发现。领域提案不属于生效模块导航。
const moduleDocument =
  /^(?:docs\/platform|smart-manage-server\/domains\/[^/]+\/docs)\/(?!proposals\/)[^/]+\/[^/]+\.md$/;

/** 只检查本地路径和 Markdown 锚点；命令行额外传入 Git 可纳管的路径清单。 */
export async function verifyDocuments(root, documents, repositoryPaths) {
  const errors = [];
  const cache = new Map();
  const missingEntries = new Set(
    documents.filter((name) => moduleDocument.test(name)),
  );
  for (const document of documents) {
    const filename = resolve(root, document);
    const ast = parseMarkdown(readFileSync(filename, "utf8"));
    cache.set(filename, anchorsFromAst(ast));
    // 未使用的引用定义和图片不能充当模块导航。
    const references =
      document === "docs/README.md"
        ? new Set(
            [...documentNodes(ast)]
              .filter((node) => node.type === "linkReference")
              .map((node) => node.identifier),
          )
        : null;
    for (const link of documentLinks(ast)) {
      const target = link.url;
      const line = link.position.start.line;
      // GFM 同名引用只采用第一条定义，即使它指向外站也不能再用后续定义补齐导航。
      const isNavigation =
        references &&
        (link.type === "link" ||
          (link.type === "definition" && references.delete(link.identifier)));
      if (/^(?:[a-z][a-z0-9+.-]*:|\/)/i.test(target) || target.includes("{"))
        continue;
      const split = target.indexOf("#");
      let path, anchor;
      try {
        // 先分离查询参数，保留文件名中编码后的问号、井号。
        path = decodeURIComponent(target.split(/[?#]/, 1)[0]);
        anchor = split < 0 ? "" : decodeURIComponent(target.slice(split + 1));
      } catch {
        errors.push(
          `${relative(root, filename)}:${line}: 非法链接编码: ${target}`,
        );
        continue;
      }
      const destination = path ? resolve(dirname(filename), path) : filename;
      const name = relative(root, destination).split(sep).join("/");
      let reason;
      if (repositoryPaths && !repositoryPaths.has(name))
        reason = "目标不在仓库清单中或大小写不匹配";
      else if (!existsSync(destination)) reason = "目标不存在";
      else if (anchor && extname(destination).toLowerCase() === ".md") {
        if (!cache.has(destination))
          cache.set(
            destination,
            await headingAnchors(readFileSync(destination, "utf8")),
          );
        if (!cache.get(destination).has(anchor)) reason = "章节锚点不存在";
      }
      if (reason)
        errors.push(
          `${relative(root, filename)}:${line}: ${reason}: ${target}`,
        );
      else if (isNavigation) missingEntries.delete(name);
    }
  }
  for (const name of missingEntries)
    errors.push(`docs/README.md: 缺少模块文档入口: ${name}`);
  return errors;
}

if (
  process.argv[1] &&
  pathToFileURL(resolve(process.argv[1])).href === import.meta.url
) {
  const root = resolve(
    process.argv[2] ?? resolve(dirname(fileURLToPath(import.meta.url)), ".."),
  );
  // 本机存在的忽略文件无法随仓库交付。按 Git 原始大小写校验，同时接纳尚未暂存的新文件与目录链接。
  const files = new Set(
    execFileSync(
      "git",
      ["ls-files", "--cached", "--others", "--exclude-standard", "-z"],
      {
        cwd: root,
        encoding: "utf8",
        maxBuffer: 16 * 1024 * 1024,
      },
    )
      .split("\0")
      .filter(Boolean),
  );
  const repositoryPaths = new Set([""]);
  const documents = [];
  for (const file of files) {
    if (!existsSync(resolve(root, file))) continue;
    if (/\.md$/i.test(file)) documents.push(file);
    // 只认可仍有仓库文件的目录，避免本地残留的空目录掩盖失效链接。
    for (
      let name = file;
      name !== "." && !repositoryPaths.has(name);
      name = posix.dirname(name)
    )
      repositoryPaths.add(name);
  }
  const errors = await verifyDocuments(root, documents, repositoryPaths);
  for (const error of errors) console.error(error);
  console.log(
    `Markdown: ${documents.length} files, ${errors.length} navigation/link/anchor errors`,
  );
  process.exitCode = errors.length ? 1 : 0;
}
