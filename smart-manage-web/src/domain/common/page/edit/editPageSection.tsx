import type { ReactNode } from 'react';
import { EditFormFields } from './EditFormFields';
import type { EditField } from './EditPage';
import type { EditSectionCollapseItem } from './EditSectionCollapse';

export interface EditPageSection {
  key: string;
  notice?: import('@/domain/common/component/PageNotice').PageNoticeConfig;
  label: ReactNode;
  collapsible?: boolean;
  defaultCollapsed?: boolean;
  content: (editable: boolean) => ReactNode;
  extra?: (editable: boolean) => ReactNode;
  contentActions?: boolean;
}

/** 编辑页、设计预览与画布共用分区结构，收起时隐藏操作，仍注册默认收起分区的字段。 */
export function editSectionItem(
  section: EditPageSection,
  editable: boolean,
): EditSectionCollapseItem {
  return {
    key: section.key,
    label: section.label,
    collapsible: section.collapsible,
    forceRender: section.defaultCollapsed,
    notice: section.notice,
    children: section.content(editable),
    contentActions: editable && section.contentActions,
    extra: (expanded) => (expanded ? section.extra?.(editable) : undefined),
  };
}

/** 标准字段卡片构造器；卡片身份和顺序仍由领域页面显式决定。 */
export const editFormSection = (
  key: string,
  label: ReactNode,
  fields: EditField[],
): EditPageSection => ({
  key,
  label,
  content: (editable) => <EditFormFields fields={fields} editable={editable} />,
});
