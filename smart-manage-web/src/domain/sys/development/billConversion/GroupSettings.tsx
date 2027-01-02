import { Alert, Checkbox, Flex, Form, Select, Table } from 'antd';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import type { Grouping, SettingsProps } from './types';

const initial: Grouping = {
  headFields: [],
  lineFields: [],
  parameters: [],
  reductions: {},
  append: false,
};

export default function GroupSettings({ value, target, onChange, disabled }: SettingsProps) {
  const setting = value.grouping;
  const entry = value.entries.find((item) => item.targetQuantityFieldId);
  const detail = target.entries.find((item) => item.id === entry?.targetEntryId);
  const head = target.fields.filter((item) => item.writable);
  const lines =
    detail?.fields.filter((item) => item.writable && item.id !== entry?.targetQuantityFieldId) ??
    [];
  const fields = [
    ...head.map((item) => ({ ...item, scope: '单头' })),
    ...lines.map((item) => ({ ...item, scope: detail?.name ?? '明细' })),
  ];
  const mapped = new Set(value.mappings.map((item) => item.target.fieldId));
  const edit = (patch: Partial<Grouping>) =>
    onChange({ ...value, grouping: { ...initial, ...setting, ...patch } });
  const choose = (
    key: 'headFields' | 'lineFields' | 'parameters',
    label: string,
    placeholder: string,
  ) => {
    const choices = fields.filter((item) =>
      key === 'parameters'
        ? !mapped.has(item.id) &&
          !item.type.startsWith('MULTI') &&
          !['ENUM', 'BOOLEAN'].includes(item.type)
        : (key === 'headFields' ? head : lines).some((field) => field.id === item.id) &&
          (mapped.has(item.id) || setting?.parameters.includes(item.id)),
    );
    return (
      <FormFieldCell>
        <Form.Item label={label} className="sm-edit-field-content">
          <Select
            mode="multiple"
            allowClear
            disabled={disabled}
            placeholder={placeholder}
            value={setting?.[key]}
            options={choices.map((item) => ({
              label: item.scope + ' · ' + item.name,
              value: item.id,
            }))}
            onChange={(ids: string[]) => edit({ [key]: ids })}
          />
        </Form.Item>
      </FormFieldCell>
    );
  };
  return (
    <Flex vertical gap="middle">
      <Flex gap="middle">
        <Checkbox
          checked={!!setting}
          disabled={disabled || target.definitionSource !== 'METADATA'}
          onChange={(event) =>
            onChange({ ...value, grouping: event.target.checked ? initial : undefined })
          }
        >
          启用分组下推
        </Checkbox>
        {setting && (
          <Checkbox
            checked={setting.append}
            disabled={disabled || target.definitionSource !== 'METADATA'}
            onChange={(event) => edit({ append: event.target.checked })}
          >
            允许追加到暂存单
          </Checkbox>
        )}
      </Flex>
      <Alert
        type="info"
        showIcon
        title="先在实体关联中设置分次下推。分配参数由操作人逐行填写，同一字段无需再配置映射。"
      />
      {setting && (
        <>
          <Form layout="vertical" variant="underlined" className="sm-edit-form">
            <FormFieldGrid maxColumns={3}>
              {choose('parameters', '分配参数', '从未映射的字段选择')}
              {choose('headFields', '分单依据', '不设置时合为一单')}
              {choose('lineFields', '合行依据', '不设置时逐行保留')}
            </FormFieldGrid>
          </Form>
          <Table
            size="small"
            pagination={false}
            rowKey="id"
            dataSource={fields.filter(
              (item) =>
                (mapped.has(item.id) || setting.parameters.includes(item.id)) &&
                !setting.headFields.includes(item.id) &&
                !setting.lineFields.includes(item.id),
            )}
            columns={[
              { title: '目标实体', dataIndex: 'scope', ellipsis: true },
              { title: '字段名称', dataIndex: 'name', ellipsis: true },
              { title: '字段编码', dataIndex: 'key', ellipsis: true },
              {
                title: '字段归并',
                width: 220,
                render: (_, field) => (
                  <Select
                    className="sm-edit-control-full"
                    disabled={disabled}
                    value={setting.reductions[field.id] ?? 'SAME'}
                    options={[
                      { value: 'SAME', label: '要求一致' },
                      { value: 'FIRST', label: '首值' },
                      ...(['DECIMAL', 'INTEGER'].includes(field.type)
                        ? [
                            ...(head.some((item) => item.id === field.id)
                              ? []
                              : [{ value: 'SUM', label: '合计' }]),
                            { value: 'MAX', label: '最大值' },
                            { value: 'MIN', label: '最小值' },
                          ]
                        : []),
                      ...(field.type === 'TEXT' ? [{ value: 'JOIN', label: '去重拼接' }] : []),
                    ]}
                    onChange={(mode) => {
                      const reductions = { ...setting.reductions };
                      if (mode === 'SAME') delete reductions[field.id];
                      else reductions[field.id] = mode;
                      edit({ reductions });
                    }}
                  />
                ),
              },
            ]}
          />
        </>
      )}
    </Flex>
  );
}
