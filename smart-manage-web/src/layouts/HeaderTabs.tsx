import { useHorizontalTabScroll } from './useHorizontalTabScroll';
import type { HeaderTabItem } from '@/stores/headerTabs';
import LockOutlined from '@ant-design/icons/LockOutlined';
import UnlockOutlined from '@ant-design/icons/UnlockOutlined';

interface Props {
  tabs: HeaderTabItem[];
  activeKey: string;
  onActivate: (key: string) => void;
  onRemove: (event: React.MouseEvent, key: string) => void;
  onPinToggle: (event: React.MouseEvent, tab: HeaderTabItem) => void;
  pinBusyKeys: ReadonlySet<string>;
}

const HeaderTabs = ({ tabs, activeKey, onActivate, onRemove, onPinToggle, pinBusyKeys }: Props) => {
  const fixedTabs = tabs.filter((tab) => tab.type === 'system');
  const appTabs = tabs.filter((tab) => tab.type !== 'system');
  const { viewportRef, activeTabRef, overflowing, canScrollLeft, canScrollRight, scroll } =
    useHorizontalTabScroll(activeKey, appTabs.length);

  const renderTab = (tab: HeaderTabItem, activeTab: boolean) => (
    <div
      key={tab.key}
      ref={activeTab && tab.type !== 'system' ? activeTabRef : undefined}
      role="tab"
      tabIndex={0}
      aria-selected={activeTab}
      className={`sm-header-tab ${activeTab ? 'sm-header-tab--active' : ''}`}
      onClick={() => onActivate(tab.key)}
      onKeyDown={(event) => {
        // 关闭和固定按钮使用原生键盘行为，不能被外层页签拦截。
        if (event.target !== event.currentTarget) return;
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          onActivate(tab.key);
        }
      }}
    >
      <span>{tab.label}</span>
      {tab.type !== 'system' && (
        <div className="sm-header-tab-operate">
          {!tab.pinned && (
            <button
              type="button"
              className="sm-header-tab-operate-close"
              disabled={pinBusyKeys.has(tab.key)}
              onClick={(event) => onRemove(event, tab.key)}
              aria-label={`关闭 ${tab.label}`}
            >
              ×
            </button>
          )}
          <button
            type="button"
            className="sm-header-tab-operate-pin"
            disabled={pinBusyKeys.has(tab.key)}
            onClick={(event) => onPinToggle(event, tab)}
            aria-label={`${tab.pinned ? '取消固定' : '固定'} ${tab.label}`}
            aria-pressed={tab.pinned}
          >
            {tab.pinned ? <LockOutlined /> : <UnlockOutlined />}
          </button>
        </div>
      )}
    </div>
  );

  return (
    <nav className="sm-header-tabs" role="tablist" aria-label="应用切换">
      <div className="sm-header-fixed-tabs">
        {fixedTabs.map((tab) => renderTab(tab, activeKey === tab.key))}
      </div>
      {overflowing && (
        <button
          type="button"
          className="sm-header-tabs-scroll-btn"
          aria-label="向左移动应用页签"
          disabled={!canScrollLeft}
          onClick={() => scroll(-1)}
        >
          &lt;
        </button>
      )}
      <div ref={viewportRef} className="sm-header-tabs-viewport">
        <div className="sm-header-scrollable-tabs">
          {appTabs.map((tab) => renderTab(tab, activeKey === tab.key))}
        </div>
      </div>
      {overflowing && (
        <button
          type="button"
          className="sm-header-tabs-scroll-btn"
          aria-label="向右移动应用页签"
          disabled={!canScrollRight}
          onClick={() => scroll(1)}
        >
          &gt;
        </button>
      )}
    </nav>
  );
};

export default HeaderTabs;
