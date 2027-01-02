import type { HTMLAttributes } from 'react';
import type { FormListOperation } from 'antd/es/form';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import type { EditPageSection } from '@/domain/common/page/edit/editPageSection';
import { BillLayout, type BillDecoration } from './BillLayout';
import { controlTitle } from './controlAppearance';
import type { BillControl, BillDefinition, BillVersion, BillRecord, MasterDataNode } from './types';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { masterTree } from './masterTree';
import type { useEditAttachments } from '@/domain/common/page/edit/useEditAttachments';
import { BillAttachmentPanel } from './BillAttachmentPanel';

function masterFields(
  tree: boolean,
  automatic: boolean,
  record?: BillRecord,
  nodes: MasterDataNode[] = [],
): EditField[] {
  const fields: EditField[] = [
    {
      type: 'text',
      label: '编码',
      dataIndex: 'number',
      disabled: !!record || automatic,
      placeholder: automatic ? '保存时自动生成' : '请输入编码',
      rules: automatic
        ? []
        : [
            { required: true, whitespace: true, message: '请输入编码' },
            { max: 64, message: '编码最多 64 个字符' },
          ],
    },
  ];
  if (tree)
    fields.push({
      type: 'tree-select',
      label: '上级',
      dataIndex: 'parentId',
      placeholder: '不选则为顶级',
      treeData: masterTree(nodes, '', record?.id ?? ':new'),
    });
  fields.push({
    type: 'custom',
    label: '使用状态',
    dataIndex: 'enabled',
    content: record?.enabled === false ? '停用' : '启用',
  });
  return fields;
}

// 分区只承载一张分录表时，将增删和排序操作放入标题栏。混排时保留各表自己的操作区，避免误操作相邻表格。
function standaloneEntry(control: BillControl): boolean {
  if (control.type === 'EntryTable') return true;
  return (
    (control.type === 'Flex' || control.type === 'Card') &&
    control.children?.length === 1 &&
    standaloneEntry(control.children[0]!)
  );
}

/** 预览与真实编辑复用相同的表单项、明细集合和控件布局，设计器只提供定义及示例值。 */
export function billSections(
  definition: BillDefinition,
  status?: string,
  published?: BillVersion,
  decorate?: BillDecoration,
  decorateSystem?: (key: string) => HTMLAttributes<HTMLDivElement>,
  master?: { record?: BillRecord; nodes?: MasterDataNode[] },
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
          fields={
            definition.masterData
              ? masterFields(
                  definition.masterData.structure === 'TREE',
                  Boolean(definition.automaticNumber || definition.numbering),
                  master?.record,
                  master?.nodes,
                )
              : [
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
                ]
          }
        />
      ),
    },
  ];
  const { layout } = definition;
  // 父子表可分属不同卡片。每个表单独立登记子表操作，复制时保留原有 Form.List 行键与校验信息。
  const entryLists = new Map<string, FormListOperation>();
  function addSection(control: BillControl, key: string) {
    const card = control.type === 'Card';
    const label =
      control.title || (card ? '卡片' : definition.masterData ? '资料内容' : '单据内容');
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
      contentActions: standaloneEntry(control),
      defaultCollapsed:
        !decorate && card && control.collapsible !== false && Boolean(control.defaultCollapsed),
      content: (editable) => (
        <BillLayout
          entryLists={entryLists}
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

export function billAttachmentSections(
  { objectKey, attachments }: BillDefinition,
  options: {
    record?: BillRecord;
    editor?: ReturnType<typeof useEditAttachments>;
    preview?: boolean;
  },
): EditPageSection[] {
  if (!attachments) return [];
  return [
    {
      key: 'attachments',
      label: attachments.title,
      defaultCollapsed: attachments.collapsed,
      content: (editable) => (
        <BillAttachmentPanel
          objectKey={objectKey}
          spec={attachments}
          {...options}
          editable={editable}
        />
      ),
    },
  ];
}
