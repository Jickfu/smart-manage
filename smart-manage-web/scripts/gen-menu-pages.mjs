import { mkdir, writeFile } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { createServer } from 'vite';
import { selectedDomains } from './selected-domains.mjs';
import { discoverRegistrations } from './gen-registry.mjs';
import { describePages, manifestPath, verifyMenuTargets } from './menu-pages.mjs';

const root = resolve(import.meta.dirname, '..');
const source = join(root, 'src');
// 通过构建工具加载真实注册项，支持共享常量，不解析业务源码或执行懒加载的页面组件。
const server = await createServer({
  root,
  configFile: false,
  appType: 'custom',
  server: { middlewareMode: true, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true },
  resolve: { alias: { '@': source } },
});
try {
  const { isMenuEntry } = await server.ssrLoadModule('/src/domain/common/registry/menuEntries.ts');
  const manifests = new Map();
  for (const domain of selectedDomains()) {
    const registrations = [];
    for (const file of await discoverRegistrations(join(source, 'domain', domain))) {
      const module = await server.ssrLoadModule('/@fs/' + file.replaceAll('\\', '/'));
      registrations.push(...module.default);
    }
    manifests.set(domain, describePages(registrations, isMenuEntry));
  }
  verifyMenuTargets([...manifests.values()].flat(), []);
  for (const [domain, pages] of manifests) {
    const file = manifestPath(resolve(root, '../smart-manage-server'), domain);
    await mkdir(dirname(file), { recursive: true });
    const rows = pages.map((page) => '  ' + JSON.stringify(page));
    await writeFile(file, '[\n' + rows.join(',\n') + '\n]\n');
    console.log(
      domain,
      pages.length,
      '个注册页面，',
      pages.filter((page) => page.menuEntry).length,
      '个独立入口',
    );
  }
} finally {
  await server.close();
}
