import { manifestPath, verifyMenuTargets } from './menu-pages.mjs';
import { selectedDomains } from './selected-domains.mjs';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, resolve } from 'node:path';

const webRoot = resolve(import.meta.dirname, '..');
const backendRoot = resolve(webRoot, '..', 'smart-manage-server');
const domains = selectedDomains();
// 迁移验证显式传入后端装配清单，前端继续使用自己的发行选择。
const backendDomainsArgument = process.argv.find((argument) =>
  argument.startsWith('--backend-domains='),
);
const backendDomains = backendDomainsArgument
  ? selectedDomains(backendDomainsArgument.substring('--backend-domains='.length))
  : domains;
const backendRoots = [
  join(backendRoot, 'platform'),
  ...backendDomains
    .filter((domain) => domain !== 'sys')
    .map((domain) => join(backendRoot, 'domains', domain)),
];
const domainFiles = (predicate) =>
  domains.flatMap((domain) => filesUnder(join(webRoot, 'src', 'domain', domain), predicate));
const catalogFileArgument = process.argv.find((argument) => argument.startsWith('--catalog-file='));
const menuCatalogFileArgument = process.argv.find((argument) =>
  argument.startsWith('--menu-catalog-file='),
);
const featureCatalogFileArgument = process.argv.find((argument) =>
  argument.startsWith('--feature-catalog-file='),
);

function filesUnder(directory, predicate) {
  const result = [];
  for (const name of readdirSync(directory)) {
    const path = join(directory, name);
    if (statSync(path).isDirectory()) result.push(...filesUnder(path, predicate));
    else if (predicate(path)) result.push(path);
  }
  return result;
}

const catalog = new Set();
const menuCatalog = new Set();
const featureCatalog = new Set();
if (catalogFileArgument) {
  const catalogFile = catalogFileArgument.substring('--catalog-file='.length);
  for (const permission of readFileSync(catalogFile, 'utf8').split(/\r?\n/)) {
    if (permission.trim()) catalog.add(permission.trim());
  }
} else {
  // 本地快速检查没有数据库时使用迁移字面量；CI 会传入 Flyway 迁移后的最终目录。
  for (const path of backendRoots.flatMap((directory) =>
    filesUnder(join(directory, 'src/main/resources/db'), (file) => file.endsWith('.sql')),
  )) {
    const text = readFileSync(path, 'utf8');
    for (const match of text.matchAll(/['"]([a-z][a-z0-9-]*(?::[A-Za-z][A-Za-z0-9-]*){2,})['"]/g)) {
      catalog.add(match[1]);
    }
  }
}

if (menuCatalogFileArgument) {
  const menuCatalogFile = menuCatalogFileArgument.substring('--menu-catalog-file='.length);
  for (const permission of readFileSync(menuCatalogFile, 'utf8').split(/\r?\n/)) {
    if (permission.trim()) menuCatalog.add(permission.trim());
  }
}
if (featureCatalogFileArgument) {
  const featureCatalogFile = featureCatalogFileArgument.substring('--feature-catalog-file='.length);
  for (const featureKey of readFileSync(featureCatalogFile, 'utf8').split(/\r?\n/)) {
    if (featureKey.trim()) featureCatalog.add(featureKey.trim());
  }
}

// 基线验证无需安装前端依赖。Vitest 另行校验交付清单与真实注册项逐条一致。
const pages = domains.flatMap((domain) =>
  JSON.parse(readFileSync(manifestPath(backendRoot, domain), 'utf8')),
);
const targetFile = process.argv.find((argument) => argument.startsWith('--menu-target-file='));
const targets = targetFile
  ? readFileSync(targetFile.slice('--menu-target-file='.length), 'utf8')
      .split(/\r?\n/)
      .filter(Boolean)
      .map((row) => JSON.parse(row))
  : [];
verifyMenuTargets(pages, targets);
const registeredFeatures = new Set(pages.map((page) => page.featureKey));
if (featureCatalogFileArgument) {
  const missingFeatures = [...registeredFeatures]
    .filter((featureKey) => !featureCatalog.has(featureKey))
    .sort();
  if (missingFeatures.length > 0) {
    console.error(`以下页面注册的功能未在 Flyway 功能目录中注册：\n${missingFeatures.join('\n')}`);
    process.exit(1);
  }
}

const used = new Set();
for (const path of domainFiles((file) => file.endsWith('permissions.ts'))) {
  const text = readFileSync(path, 'utf8');
  const resource = text.match(/defineAccessResource\('([^']+)'\s*,\s*\{([\s\S]*?)\}\)/);
  if (!resource) continue;
  const [, prefix, entries] = resource;
  for (const match of entries.matchAll(/:\s*'([^']+)'/g)) used.add(`${prefix}:${match[1]}`);
}

for (const path of backendRoots.flatMap((directory) =>
  filesUnder(join(directory, 'src/main/java'), (file) => file.endsWith('.java')),
)) {
  const text = readFileSync(path, 'utf8');
  const permissionSource = path.endsWith('Permission.java')
    ? text
    : [...text.matchAll(/@SaCheckPermission\(([^)]*)\)/g)].map((match) => match[1]).join('\n');
  for (const match of permissionSource.matchAll(
    /["']([a-z][a-z0-9-]*(?::[A-Za-z][A-Za-z0-9-]*){2,})["']/g,
  )) {
    used.add(match[1]);
  }
  if (path.endsWith('Permission.java')) {
    const stringConstants = new Map();
    for (const match of text.matchAll(/String\s+(\w+)\s*=\s*"([^"]+)"\s*;/g)) {
      stringConstants.set(match[1], match[2]);
    }
    for (const match of text.matchAll(/String\s+\w+\s*=\s*(\w+)\s*\+\s*"(:[^"]+)"\s*;/g)) {
      const prefix = stringConstants.get(match[1]);
      if (prefix) used.add(`${prefix}${match[2]}`);
    }
  }
}

const missing = [...used].filter((permission) => !catalog.has(permission)).sort();
if (missing.length > 0) {
  console.error(`以下代码权限未在 Flyway 权威目录中注册：\n${missing.join('\n')}`);
  process.exit(1);
}
const unused = catalogFileArgument
  ? [...catalog]
      .filter((permission) => !used.has(permission) && !menuCatalog.has(permission))
      .sort()
  : [];
if (unused.length > 0) {
  console.warn(
    `以下目录权限当前没有被前后端代码引用，请确认是否为预留或待清理项：\n${unused.join('\n')}`,
  );
}
console.log(
  `权限目录校验通过：${used.size} 个代码权限、${menuCatalog.size} 个菜单入口权限均已注册，${unused.length} 个目录权限待复核。`,
);
