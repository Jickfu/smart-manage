import { useState } from 'react';
import type { MenuProps } from 'antd';
import { Button, Empty, Menu, Skeleton } from 'antd';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import MenuFoldOutlined from '@ant-design/icons/MenuFoldOutlined';
import MenuUnfoldOutlined from '@ant-design/icons/MenuUnfoldOutlined';
import type { MenuVO } from '@/types/api';
import { resolveIcon } from '@/domain/common/component/iconResolver';
import './AppSidebar.css';

interface Props {
  menuTree: MenuVO | null;
  loading: boolean;
  error?: Error | null;
  onRetry?: () => void;
  onItemClick: (item: MenuVO) => void;
}

/** 在菜单树中递归查找 */
function findMenuItem(items: MenuVO[], key: string): MenuVO | null {
  for (const item of items) {
    if (item.id === key) return item;
    if (item.routes?.length) {
      const found = findMenuItem(item.routes, key);
      if (found) return found;
    }
  }
  return null;
}

/** 递归渲染菜单项 */
function renderMenuTree(items: MenuVO[], limitLabel: boolean): Required<MenuProps>['items'] {
  return items.map((item) => {
    const key = item.id;
    // 仅展开的一级菜单限制名称宽度，收起时给 Menu 原始文本以支持无图标项的首字和提示。
    const label = limitLabel ? <span className="sm-sidebar-label">{item.name}</span> : item.name;
    if (item.routes?.length) {
      return {
        key,
        label,
        icon: resolveIcon(item.icon) ?? resolveIcon('FolderOutlined'),
        children: renderMenuTree(item.routes, false),
        popupClassName: 'sm-workspace-sidebar-popup',
      };
    }
    return {
      key,
      label,
      icon: resolveIcon(item.icon),
    };
  });
}

const AppSidebar = ({ menuTree, loading, error, onRetry, onItemClick }: Props) => {
  const [collapsed, setCollapsed] = useState(false);

  const hasMenu = !loading && !error && Boolean(menuTree?.routes?.length);
  // 展开时保留纵向悬停子菜单，收起时使用 Menu 原生的内嵌折叠模式。
  const menuMode: MenuProps = collapsed
    ? { mode: 'inline', inlineCollapsed: true }
    : { mode: 'vertical' };

  const handleClick: MenuProps['onClick'] = (info) => {
    if (error || !menuTree?.routes) return;
    const item = findMenuItem(menuTree.routes, info.key);
    // 页面节点统一交给导航解析器校验；配置错误需要明确提示，不能静默变成不可点击菜单。
    if (item?.level === 1) onItemClick(item);
  };

  return (
    <div className={`sm-workspace-sidebar ${collapsed ? 'sm-workspace-sidebar--collapsed' : ''}`}>
      <div className={hasMenu ? 'sm-workspace-sidebar-content' : 'sm-workspace-sidebar-status'}>
        <div className="sm-workspace-sidebar-menu">
          {error ? (
            <div className="sm-sidebar-error">
              <RequestErrorDescription error={error} fallbackMessage="菜单加载失败" />
              <Button type="primary" onClick={onRetry}>
                重试
              </Button>
            </div>
          ) : loading ? (
            <Skeleton className="sm-sidebar-skeleton" active paragraph={{ rows: 6 }} />
          ) : !menuTree?.routes?.length ? (
            <Empty description="暂无菜单" />
          ) : (
            // 两种模式独立挂载，避免 Menu 在不同宽度之间过渡时带动图标。
            <Menu
              key={menuMode.mode}
              {...menuMode}
              selectable={false}
              onClick={handleClick}
              items={renderMenuTree(menuTree.routes, !collapsed)}
              theme="dark"
              triggerSubMenuAction="hover"
            />
          )}
        </div>
        <div className="sm-workspace-sidebar-switch">
          <button
            className="sm-workspace-sidebar-switch-btn"
            type="button"
            aria-label={collapsed ? '展开菜单' : '收起菜单'}
            aria-expanded={!collapsed}
            onClick={() => setCollapsed((current) => !current)}
          >
            {collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />}
          </button>
        </div>
      </div>
    </div>
  );
};

export default AppSidebar;
