import { createContext, useContext, useState } from 'react';
import type { ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { Collapse } from 'antd';
import { PageNotice, type PageNoticeConfig } from '@/domain/common/component/PageNotice';

export interface EditSectionCollapseItem {
  key: string;
  label: ReactNode;
  collapsible?: boolean;
  notice?: PageNoticeConfig;
  /** 标题右侧的只读摘要，不应放置按钮、链接等交互控件。 */
  summary?: ReactNode;
  /** 摘要默认始终显示，也可配置为仅在面板折叠时显示。 */
  summaryVisibility?: 'always' | 'collapsed';
  children: ReactNode;
  extra?: ReactNode | ((expanded: boolean) => ReactNode);
  /** 由内容区的表单行上下文提供标题栏操作。 */
  contentActions?: boolean;
  forceRender?: boolean;
}

interface EditSectionCollapseProps {
  items: EditSectionCollapseItem[];
  defaultActiveKeys?: string[];
  activeKeys?: string[];
  onActiveKeysChange?: (activeKeys: string[]) => void;
}

/** 编辑类页面的正文分区，统一标题与图标的折叠交互，并隔离标题栏操作区。 */
export function EditSectionCollapse({
  items,
  defaultActiveKeys = [],
  activeKeys,
  onActiveKeysChange,
}: EditSectionCollapseProps) {
  const [innerActiveKeys, setInnerActiveKeys] = useState(defaultActiveKeys);
  const currentActiveKeys = activeKeys ?? innerActiveKeys;

  const updateActiveKeys = (nextActiveKeys: string[]) => {
    if (activeKeys === undefined) setInnerActiveKeys(nextActiveKeys);
    onActiveKeysChange?.(nextActiveKeys);
  };

  const toggleItem = (key: string) => {
    updateActiveKeys(
      currentActiveKeys.includes(key)
        ? currentActiveKeys.filter((activeKey) => activeKey !== key)
        : [...currentActiveKeys, key],
    );
  };

  return (
    <div className="sm-edit-sections">
      {items.map((item) => (
        <SectionPanel
          key={item.key}
          item={item}
          active={currentActiveKeys.includes(item.key)}
          toggle={() => toggleItem(item.key)}
        />
      ))}
    </div>
  );
}

// Form.List 的行键、选择状态和增删命令只存在于表格内部。把按钮送入本分区的公开 extra 插槽，保留原有表单上下文。
const HeaderTarget = createContext<HTMLDivElement | null | undefined>(undefined);

export function EditSectionActions({ children }: { children: ReactNode }) {
  const target = useContext(HeaderTarget);
  // 未指定标题栏承载时，多个独立表格各自保留就近的操作区。已指定但收起时不显示按钮。
  if (target === undefined) return children;
  return target && createPortal(children, target);
}

function SectionPanel({
  item,
  active,
  toggle,
}: {
  item: EditSectionCollapseItem;
  active: boolean;
  toggle: () => void;
}) {
  const [target, setTarget] = useState<HTMLDivElement | null>(null);
  const fixed = item.collapsible === false;
  const expanded = fixed || active;
  const hasSummary = item.summary !== undefined && item.summary !== null;
  const summaryVisible = hasSummary && (item.summaryVisibility !== 'collapsed' || !expanded);
  return (
    <div className="sm-edit-section" data-edit-section={item.key}>
      <PageNotice notice={item.notice} />
      <Collapse
        className="sm-edit-collapse"
        collapsible={fixed ? 'disabled' : 'icon'}
        activeKey={expanded ? [item.key] : []}
        onChange={toggle}
        items={[
          {
            key: item.key,
            showArrow: !fixed,
            label: fixed ? (
              <span className="sm-edit-collapse-title">
                <span className="sm-edit-collapse-title__label">{item.label}</span>
              </span>
            ) : (
              <button type="button" className="sm-edit-collapse-title" onClick={toggle}>
                <span className="sm-edit-collapse-title__label">{item.label}</span>
                {summaryVisible && (
                  <span className="sm-edit-collapse-title__summary">{item.summary}</span>
                )}
              </button>
            ),
            children: (
              <HeaderTarget value={item.contentActions ? target : undefined}>
                {item.children}
              </HeaderTarget>
            ),
            extra: item.contentActions
              ? expanded && <div ref={setTarget} />
              : typeof item.extra === 'function'
                ? item.extra(expanded)
                : item.extra,
            forceRender: item.forceRender,
          },
        ]}
      />
    </div>
  );
}
