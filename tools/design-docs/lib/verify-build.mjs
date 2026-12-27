import { existsSync, readFileSync, readdirSync } from "node:fs";
import { join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parse } from "parse5";
import { documentPaths, pageCoverageErrors } from "./content.mjs";

const outputRoot = fileURLToPath(new URL("../dist/", import.meta.url));
const base = process.env.SM_DESIGN_DOCS_BASE ?? "/";
const errors = [];
const pages = readdirSync(outputRoot, {
  recursive: true,
  withFileTypes: true,
})
  .filter((entry) => entry.isFile() && entry.name.endsWith(".html"))
  .map((entry) =>
    relative(outputRoot, join(entry.parentPath, entry.name)).replaceAll(
      "\\",
      "/",
    ),
  );
const documents = new Map();

function* nodes(node) {
  yield node;
  for (const child of node.childNodes ?? []) yield* nodes(child);
}

function readDocument(filename) {
  if (!documents.has(filename)) {
    const source = readFileSync(filename, "utf8");
    const tree = parse(source);
    const anchors = new Set(
      [...nodes(tree)].flatMap((node) =>
        (node.attrs ?? [])
          .filter((attribute) => attribute.name === "id")
          .map((attribute) => attribute.value),
      ),
    );
    documents.set(filename, { tree, anchors, source });
  }
  return documents.get(filename);
}

for (const relativeFile of pages) {
  const document = readDocument(join(outputRoot, relativeFile));
  for (const node of nodes(document.tree)) {
    for (const attribute of node.attrs ?? []) {
      if (!["href", "src"].includes(attribute.name)) continue;
      const target = attribute.value;
      if (/^(?:[a-z][a-z0-9+.-]*:|\/\/)/i.test(target)) continue;
      const targetUrl = new URL(
        target,
        `https://docs.invalid${base}${relativeFile}`,
      );
      const pathname = decodeURIComponent(targetUrl.pathname);
      if (!pathname.startsWith(base)) {
        errors.push(`${relativeFile}: 引用未使用部署前缀: ${target}`);
        continue;
      }
      const relativeTarget = pathname.slice(base.length);
      const targetFile = resolve(
        outputRoot,
        relativeTarget.endsWith("/") || !relativeTarget
          ? `${relativeTarget}index.html`
          : relativeTarget,
      );
      if (!existsSync(targetFile)) {
        errors.push(`${relativeFile}: 静态引用不存在: ${target}`);
      } else if (targetFile.endsWith(".html") && targetUrl.hash) {
        const anchor = decodeURIComponent(targetUrl.hash.slice(1));
        if (!readDocument(targetFile).anchors.has(anchor)) {
          errors.push(`${relativeFile}: 章节锚点不存在: ${target}`);
        }
      }
    }
  }
}

const docsRoot = fileURLToPath(new URL("../../../docs/", import.meta.url));
errors.push(...pageCoverageErrors(documentPaths(docsRoot), pages));

for (const error of errors) console.error(error);
console.log(
  `Design docs: ${pages.length} HTML pages, ${errors.length} static reference/content errors`,
);
process.exitCode = errors.length ? 1 : 0;
