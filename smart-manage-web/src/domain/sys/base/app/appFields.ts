import type { EditField } from '@/domain/common/page/edit/EditPage';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { domainApi } from '@/domain/sys/base/domain/api';
import { domainQueryKeys } from '../domain/queryKeys';
import type { DomainSelectVO } from '@/domain/sys/base/domain/types';
import type { AppSaveForm } from './types';
/** 发布计划持久化可移植的领域编码，应用维护则按主键编辑归属。 */
export const applicationIdentityFields = ({
  isAddNew,
  workspace,
  byCode = false,
}: {
  isAddNew: boolean;
  workspace: boolean;
  byCode?: boolean;
}): EditField[] => [
  {
    label: '编码',
    dataIndex: 'number',
    disabled: !isAddNew,
    type: 'text',
    rules: [
      { required: true, message: '编码不能为空' },
      ...(workspace
        ? [
            {
              pattern: /^[a-z][a-z0-9_]{0,39}$/,
              message: '编码最多40位，由小写字母、数字和下划线组成，以字母开头',
            },
          ]
        : []),
    ],
  },
  {
    label: '名称',
    dataIndex: 'name',
    type: 'text',
    rules: [{ required: true, whitespace: true, max: 255, message: '请填写不超过255个字符的名称' }],
  },
  {
    label: '所属领域',
    dataIndex: 'domain',
    disabled: workspace && !isAddNew,
    type: 'ref-selector',
    rules: [{ required: true, message: '所属领域不能为空' }],
    refSelector: defineRefSelector<DomainSelectVO>({
      selectorKey: byCode ? domainQueryKeys.enabledSelector : 'sys-domain',
      modalTitle: '选择所属领域',
      // 使用专用的 select 接口（区别于列表页的 listPage）
      fetchFn: (params) =>
        domainApi.select({
          pageNum: params.pageNum,
          pageSize: params.pageSize,
          keyword: params.keyword,
          ...(byCode ? { enabled: true } : {}),
        }),
      displayRender: (record) => (byCode ? record.number : record.name),
      fieldNames: byCode ? { key: 'number', label: 'number' } : { key: 'id', label: 'name' },
      columns: [
        { title: '编码', dataIndex: 'number', width: 160 },
        { title: '名称', dataIndex: 'name' },
      ],
    }),
  },
];

/** 应用编辑字段定义 */
export const appFields = (isAddNew: boolean, workspace = false): EditField[] => [
  ...applicationIdentityFields({ isAddNew, workspace }),
  { label: '图标', dataIndex: 'icon', type: 'icon-selector' },
  { label: '图标颜色', dataIndex: 'iconColor', type: 'color' },
  { label: '排序', dataIndex: 'seq', type: 'number' },
  {
    label: '描述',
    dataIndex: 'description',
    type: 'textarea',
    fullWidth: true,
    rules: [{ max: 255, message: '描述不能超过255个字符' }],
  },
];

export function appValues(values: Record<string, unknown>): AppSaveForm {
  const name = (values.name as string).trim();
  const number = (values.number as string).trim();
  // RefSelector 传整个对象，从中提取 domain
  const domain = values.domain as { id: string } | null;
  if (!domain?.id) throw new Error('所属领域不能为空');

  return {
    name,
    number,
    icon: (values.icon as string) ?? '',
    iconColor: (values.iconColor as string) ?? '',
    seq: (values.seq as number) ?? 0,
    description: (values.description as string) ?? '',
    // 雪花 ID 保持字符串，前端不转 Number
    domainId: domain.id,
  };
}
