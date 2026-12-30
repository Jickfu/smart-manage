import type { EditField } from '@/domain/common/page/edit/EditPage';
import { directory, scopeKeys } from '../billObject/directory';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectSummary } from '../billObject/types';
import { eligible } from './routes';

function objectField(
  role: 'source' | 'target',
  objects: BillObjectSummary[],
  disabled: boolean,
): EditField {
  const label = role === 'source' ? '源单据' : '目标单据';
  const records = objects.filter((item) => eligible(item, role));
  return {
    label,
    dataIndex: role,
    type: 'ref-selector',
    disabled,
    tooltip: role === 'source' ? '需要查询和读取能力' : '需要创建草稿和准备草稿能力',
    rules: [{ required: true, message: '请选择' + label }],
    placeholder: '选择' + label,
    refSelector: {
      selectorKey: [
        ...billObjectKeys.lists(),
        'conversion',
        role,
        records.map((item) => [item.objectKey, item.version]),
      ],
      mode: 'tree-table',
      modalTitle: '选择' + label,
      treeData: directory(records).treeData,
      defaultTreeKey: 'all',
      fieldNames: { key: 'objectKey', label: 'name' },
      displayRender: (item) => String(item.name),
      columns: [
        { title: '对象名称', dataIndex: 'name', width: 145 },
        { title: '对象键', dataIndex: 'objectKey' },
        { title: '领域', dataIndex: 'domainName', width: 100 },
        { title: '应用', dataIndex: 'appName', width: 110 },
        { title: '版本', dataIndex: 'version', width: 64 },
      ],
      fetchFn: async ({ pageNum, pageSize, keyword, parentId }) => {
        const search = keyword?.trim().toLowerCase() ?? '';
        const rows = records.filter(
          (item) =>
            (!parentId || parentId === 'all' || scopeKeys(item).includes(parentId)) &&
            (item.name.toLowerCase().includes(search) ||
              item.objectKey.toLowerCase().includes(search)),
        );
        return {
          records: rows
            .slice((pageNum - 1) * pageSize, pageNum * pageSize)
            .map((item) => ({ ...item })),
          total: rows.length,
        };
      },
    },
  };
}

export function ruleFields(
  objects: BillObjectSummary[],
  saved: boolean,
  locked: boolean,
  application?: string,
): EditField[] {
  return [
    {
      label: '规则编码',
      type: 'text',
      dataIndex: 'number',
      disabled: saved,
      rules: [
        { required: true, message: '请填写规则编码' },
        {
          pattern: /^[a-z][A-Za-z0-9_]{0,63}$/,
          message: '编码须以小写字母开头，只能包含英文字母、数字和下划线，最长 64 位',
        },
      ],
    },
    {
      label: '规则名称',
      type: 'text',
      dataIndex: 'name',
      rules: [
        { required: true, whitespace: true, message: '请填写规则名称' },
        { max: 100, transform: (value?: string) => value?.trim(), message: '名称最长 100 个字符' },
      ],
    },
    objectField(
      'source',
      application
        ? objects.filter((item) => item.objectKey.startsWith(application + '.'))
        : objects,
      locked,
    ),
    objectField('target', objects, locked),
  ];
}
