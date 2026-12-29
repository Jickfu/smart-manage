import { Flex, Typography } from 'antd';
import RefSelector from '@/domain/common/component/RefSelector';
import { billConversionKeys } from './queryKeys';
import { compatible, selectedRow, typeNames, type SourceRow, type FieldSpec } from './mappingModel';
import type { Value } from './types';

interface Props {
  rows: SourceRow[];
  spec?: FieldSpec;
  value?: Value;
  onChange: (value: Value) => void;
  disabled?: boolean;
}
export default function SourcePicker({ rows, spec, value, onChange, disabled }: Props) {
  const options = spec ? rows.filter((item) => compatible(item.spec, spec)) : rows;
  const selected = selectedRow(options, value);
  const groups = new Map(options.map((item) => [item.scope, item.entity]));
  const invalid = !selected && !!(value?.fieldId || value?.key);
  return (
    <Flex vertical gap={2}>
      <RefSelector<SourceRow>
        mode="tree-table"
        value={selected ?? null}
        disabled={disabled}
        modalTitle="选择来源字段"
        placeholder="选择字段或引用属性"
        selectorKey={[
          ...billConversionKeys.all,
          'fields',
          options.map((item) => [item.key, item.path, item.type, item.code]),
        ]}
        treeData={[
          {
            key: 'all',
            title: '全部来源',
            children: Array.from(groups, ([key, title]) => ({ key, title })),
          },
        ]}
        defaultTreeKey="all"
        fieldNames={{ key: 'key', label: 'path' }}
        displayRender={(item) => item.path}
        columns={[
          { title: '来源字段', dataIndex: 'path', width: 320 },
          { title: '标识', dataIndex: 'code', width: 180 },
          {
            title: '类型',
            dataIndex: 'type',
            width: 105,
            render: (type: unknown) => typeNames[String(type)] ?? String(type),
          },
        ]}
        fetchFn={async ({ keyword, parentId, pageNum, pageSize }) => {
          const term = keyword?.trim().toLowerCase() ?? '';
          const matches = options.filter(
            (item) =>
              (!parentId || parentId === 'all' || item.scope === parentId) &&
              (item.path + ' ' + item.code).toLowerCase().includes(term),
          );
          return {
            records: matches.slice((pageNum - 1) * pageSize, pageNum * pageSize),
            total: matches.length,
          };
        }}
        onChange={(item) => {
          // 双击当前来源只是再次确认，不能因此重置比较方式、比较值或自动匹配记录。
          if (Array.isArray(item) || (item && item.key === selected?.key)) return;
          onChange(item?.value ?? { kind: 'FIELD' });
        }}
      />
      {invalid && (
        <Typography.Text type="danger">来源已移除、超出范围或类型不符，请重选</Typography.Text>
      )}
    </Flex>
  );
}
