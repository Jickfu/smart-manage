// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { expect, it, vi } from 'vitest';
import { initializeIconCatalog } from '@/domain/common/component/iconCatalog';
import generatedCatalog from '@/domain/common/component/iconCatalog.generated.json';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import type { MenuVO } from '@/types/api';
import AppSidebar from './AppSidebar';

it('收起和展开均以悬停打开分组，无图标页面收起后显示首字且仍能打开', async () => {
  await initializeIconCatalog(generatedCatalog);
  const user: MenuVO = { id: 'user', name: '用户管理', icon: 'UserOutlined', level: 1, routes: [] };
  const group: MenuVO = { id: 'group', name: '组织与用户', icon: '', level: 0, routes: [user] };
  const page: MenuVO = { id: 'page', name: '定时任务', icon: '', level: 1, routes: [] };
  const menuTree = { id: 'root', name: '系统管理', icon: '', level: 0, routes: [group, page] };
  const onItemClick = vi.fn();
  installJsdomBrowserStubs();
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const menuItems = () => container.querySelectorAll<HTMLElement>('[role="menuitem"]');
  const openUser = async () => {
    await act(async () => {
      menuItems()[0]!.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));
    });
    // 悬停打开有延迟，按实际弹出的菜单项等待，不依赖组件的动画时长。
    const entry = await vi.waitFor(async () => {
      await act(async () => {
        await new Promise(requestAnimationFrame);
      });
      const item = document.querySelector<HTMLElement>(
        '.sm-workspace-sidebar-popup [role="menuitem"]',
      );
      expect(item?.textContent).toBe(user.name);
      return item;
    });
    await act(async () => entry!.click());
    expect(onItemClick).toHaveBeenLastCalledWith(user);
  };
  try {
    await act(async () => {
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <AppSidebar menuTree={menuTree} loading={false} onItemClick={onItemClick} />
        </ConfigProvider>,
      );
    });
    const toggle = container.querySelector('button')!;
    expect(toggle.getAttribute('aria-label')).toBe('收起菜单');
    await openUser();

    await act(async () => toggle.click());
    expect(toggle.getAttribute('aria-label')).toBe('展开菜单');
    expect(container.querySelector('.sm-sidebar-label')).toBeNull();
    expect(menuItems()[0]!.querySelector('[data-icon="folder"]')).not.toBeNull();
    expect(menuItems()[1]!.textContent).toBe('定');
    await act(async () => menuItems()[1]!.click());
    expect(onItemClick).toHaveBeenLastCalledWith(page);
    await openUser();

    await act(async () => toggle.click());
    expect(menuItems()[1]!.textContent).toBe(page.name);
    expect(onItemClick).toHaveBeenCalledTimes(3);
  } finally {
    await act(async () => root.unmount());
    container.remove();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
