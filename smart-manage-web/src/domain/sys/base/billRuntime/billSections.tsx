import type { HTMLAttributes } from 'react';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import type { EditPageSection } from '@/domain/common/page/edit/editPageSection';
import { BillLayout, type BillDecoration } from './BillLayout';
import { controlTitle } from './controlAppearance';
import type { BillControl, BillDefinition, BillVersion } from './types';

/** 预览与真实编辑复用相同的表单项、明细集合和控件布局，设计器只提供定义及示例值。 */
export function billSections(
  definition: BillDefinition,
  status?: string,
  published?: BillVersion,
  decorate?: BillDecoration,
  decorateSystem?: (key: string) => HTMLAttributes<HTMLDivElement>,
): EditPageSection[] {
  const sections: EditPageSection[] = [
    {
      key: 'header',
      label: (
        <span className="sm-bill-control-title" {...controlTitle(definition.layout)}>
          {definition.name}
        </span>
      ),
      content: (editable) => (
        <EditFormFields
          editable={editable}
          cellProps={decorateSystem}
          fields={[
            {
              type: 'text',
              label: '编码',
              dataIndex: 'number',
              disabled: true,
              placeholder: '保存时自动生成',
            },
            {
              type: 'date',
              label: '业务日期',
              dataIndex: 'bizDate',
              rules: [{ required: true, message: '业务日期不能为空' }],
            },
            ...(status
              ? [
                  {
                    type: 'custom' as const,
                    label: '单据状态',
                    dataIndex: 'billStatus',
                    content: standardBillStatusCatalog.get(status)?.label ?? status,
                  },
                ]
              : []),
          ]}
        />
      ),
    },
  ];
  const { layout } = definition;
  function addSection(control: BillControl, key: string) {
    const card = control.type === 'Card';
    const label = control.title || (card ? '卡片' : '单据内容');
    sections.push({
      key,
      label: card ? (
        <span className="sm-bill-control-title" {...controlTitle(control)}>
          {label}
        </span>
      ) : (
        label
      ),
      collapsible: !card || control.collapsible !== false,
      defaultCollapsed:
        !decorate && card && control.collapsible !== false && Boolean(control.defaultCollapsed),
      content: (editable) => (
        <BillLayout
          definition={definition}
          control={control}
          editable={editable}
          published={published}
          decorate={decorate}
        />
      ),
    });
  }
  // 根层卡片映射为真正的编辑分区，连续的非卡片控件保留原 Flex 语义与顺序。
  const children = layout.children ?? [];
  let start = 0;
  for (const [index, child] of children.entries()) {
    if (child.type !== 'Card') continue;
    if (index > start)
      addSection({ ...layout, children: children.slice(start, index) }, 'body-' + start);
    addSection(child, 'card-' + child.id);
    start = index + 1;
  }
  if (start < children.length || !children.length)
    addSection(
      start === 0 ? layout : { ...layout, children: children.slice(start) },
      'body-' + start,
    );
  return sections;
}
