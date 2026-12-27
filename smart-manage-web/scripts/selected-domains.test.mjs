// @vitest-environment node
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mkdtemp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { selectedDomains } from './selected-domains.mjs';
import { generateRegistry } from './gen-registry.mjs';

const directories = [];
afterEach(async () => {
  vi.unstubAllEnvs();
  for (const directory of directories.splice(0))
    await rm(directory, { recursive: true, force: true });
});
async function fixture(domains = ['sys', 'demo']) {
  const root = await mkdtemp(join(tmpdir(), 'smart-manage-registry-'));
  directories.push(root);
  await mkdir(join(root, 'src/domain/common/registry'), { recursive: true });
  for (const domain of domains) {
    const directory = join(root, 'src/domain', domain);
    await mkdir(join(directory, 'application'), { recursive: true });
    await writeFile(join(directory, 'application/pageRegistration.ts'), 'export default [];');
    await writeFile(join(directory, 'applicationHomes.ts'), 'export default [];');
  }
  return root;
}
async function generated(root) {
  return Promise.all(
    ['registry.gen.ts', 'applicationHomes.gen.ts'].map((file) =>
      readFile(join(root, 'src/domain/common/registry', file), 'utf8'),
    ),
  );
}

describe('领域构建选择', () => {
  it('默认发现当前领域目录，新增和移除领域无需修改 CI', async () => {
    const root = await fixture();
    const domainRoot = join(root, 'src/domain');
    // 显式裁剪的构建环境不能改变模拟目录的默认发现行为。
    vi.stubEnv('SMART_MANAGE_DOMAINS', undefined);
    expect(selectedDomains(undefined, domainRoot)).toEqual(['sys', 'demo']);
    expect(selectedDomains('all', domainRoot)).toEqual(['sys', 'demo']);
    await mkdir(join(domainRoot, 'orders'));
    expect(selectedDomains(undefined, domainRoot)).toEqual(['sys', 'demo', 'orders']);
    await rm(join(domainRoot, 'demo'), { recursive: true });
    expect(selectedDomains(undefined, domainRoot)).toEqual(['sys', 'orders']);
  });
  it('显式指定平台时只选择 sys，调用方仍可明确要求全部目录', async () => {
    const domainRoot = join(await fixture(), 'src/domain');
    vi.stubEnv('SMART_MANAGE_DOMAINS', 'sys');
    expect(selectedDomains(undefined, domainRoot)).toEqual(['sys']);
    expect(selectedDomains('all', domainRoot)).toEqual(['sys', 'demo']);
  });
  it('要求平台且拒绝空值、重复和路径穿越', () => {
    expect(selectedDomains('sys,demo')).toEqual(['sys', 'demo']);
    for (const value of ['', 'demo', 'sys,sys', 'sys,../demo'])
      expect(() => selectedDomains(value)).toThrow();
  });
  it.each([['sys'], ['sys,demo'], ['sys,workflow'], ['sys,demo,workflow']])(
    '构建 %s 时只装配所选领域的扩展、菜单和首页',
    async (selection) => {
      const root = await fixture(['sys', 'demo', 'workflow']);
      const domainRoot = join(root, 'src/domain');
      const optional = ['demo', 'workflow'];
      for (const domain of optional) {
        await writeFile(join(domainRoot, domain, 'extensions.ts'), 'export default {views:{}};');
      }
      const selected = selectedDomains(selection, domainRoot);
      await generateRegistry(root, selected);
      const [registry, homes] = await generated(root);
      for (const domain of optional) {
        const included = selected.includes(domain);
        expect(registry.includes(`../../${domain}/extensions`)).toBe(included);
        expect(registry.includes(`../../${domain}/application/pageRegistration`)).toBe(included);
        expect(homes.includes(`../../${domain}/applicationHomes`)).toBe(included);
      }
    },
  );
  it('仅生成选中领域，两次生成稳定，删除可选领域后默认自动收敛', async () => {
    const root = await fixture();
    await writeFile(join(root, 'src/domain/demo/extensions.ts'), 'export default {views:{}};');
    await generateRegistry(root, ['sys']);
    const [platform] = await generated(root);
    expect(platform).not.toContain('../../demo/');
    expect(platform).toContain('registerDomainExtensions([])');
    await generateRegistry(root, ['sys', 'demo']);
    const both = await generated(root);
    expect(both[0]).toContain("from '../../demo/extensions'");
    expect(both[0]).not.toContain("from '../../sys/extensions'");
    expect(both.every((content) => content.includes('../../demo/'))).toBe(true);
    await generateRegistry(root, ['sys', 'demo']);
    expect(await generated(root)).toEqual(both);
    await rm(join(root, 'src/domain/demo'), { recursive: true });
    await generateRegistry(root, selectedDomains(undefined, join(root, 'src/domain')));
    expect((await generated(root)).every((content) => !content.includes('demo'))).toBe(true);
    await expect(generateRegistry(root, ['sys', 'demo'])).rejects.toThrow();
  });
  it('从传入的源码树发现领域，首页缺失时保留上次成功生成的两份清单', async () => {
    vi.stubEnv('SMART_MANAGE_DOMAINS', undefined);
    const root = await fixture(['sys', 'orders']);
    await generateRegistry(root, ['sys']);
    const platform = await generated(root);
    const home = join(root, 'src/domain/orders/applicationHomes.ts');
    await rm(home);
    await expect(generateRegistry(root, ['sys', 'orders'])).rejects.toThrow(/applicationHomes/);
    expect(await generated(root)).toEqual(platform);
    await writeFile(home, 'export default [];');
    await generateRegistry(root);
    expect((await generated(root)).every((content) => content.includes('../../orders/'))).toBe(
      true,
    );
  });
});
