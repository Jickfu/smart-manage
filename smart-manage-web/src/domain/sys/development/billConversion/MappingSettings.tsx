import { useState } from 'react';
import { Button, Checkbox, Flex, Input, Select, Tree, Typography } from 'antd';
import SearchOutlined from '@ant-design/icons/SearchOutlined';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import type { BillObjectField } from '../billObject/types';
import AggregateSettings from './AggregateSettings';
import { sourceRows, typeNames } from './mappingModel';
import SuggestMappings from './SuggestMappings';
import type { Mapping, SettingsProps, Value } from './types';
import ValueEditor from './ValueEditor';

const policies = { ERROR: '报错', OMIT: '交由目标处理', NULL: '写入空值' };
const systemFields = [
  ['编号、标识', '创建时生成'],
  ['状态、版本', '由目标单据维护'],
  ['组织、创建人', '按当前身份核验'],
];

/** 必填目标拒绝空白文字和空数组。函数参数按自己的类型判断，false 和零都保留。 */
function incomplete(value?: Value, required = false): boolean {
  if (!value) return true;
  switch (value.kind) {
    case 'FIELD':
      return !value.fieldId;
    case 'LITERAL':
      return (
        value.literal == null ||
        (required &&
          ((typeof value.literal === 'string' && !value.literal.trim()) ||
            (Array.isArray(value.literal) && !value.literal.length)))
      );
    case 'FUNCTION':
      return (
        !value.key ||
        !value.arguments?.length ||
        (!!value.formula && value.arguments.length !== value.formula.parameters.length) ||
        value.arguments.some((item) => incomplete(item))
      );
    case 'CONDITION':
      return (
        !value.branches?.length ||
        value.branches.some(
          (branch) => !branch.condition?.conditions.length || incomplete(branch.value, required),
        ) ||
        incomplete(value.otherwise, required)
      );
    default:
      return false;
  }
}
interface Props extends SettingsProps {
  scope: string;
  onScope: (scope: string) => void;
  onAssociate: () => void;
}
export default function MappingSettings({
  value,
  source,
  target,
  scope,
  onScope,
  onAssociate,
  onChange,
  disabled,
  issues,
  focus,
  expectedOrgId,
}: Props) {
  const [keyword, setKeyword] = useState('');
  const [pendingFilter, setPendingFilter] = useState<{ editing?: string }>();
  // 切换到其他实体或系统维护项会卸载建议弹框，撤销记录应按实体留在映射面板中。
  const [lastMatches, setLastMatches] = useState<Partial<Record<string, Mapping[]>>>({});
  const [codes, setCodes] = useState(false);
  const [lastFocus, setLastFocus] = useState(focus);
  // 定位时解除可能遮住目标行的筛选。用户开始修复后只移除诊断，保留输入控件、焦点和弹框。
  if (lastFocus !== focus) {
    setLastFocus(focus);
    if (focus) {
      setKeyword('');
      setPendingFilter(undefined);
    }
  }
  const entry = target.entries.find((item) => item.id === scope);
  const relation = value.entries.find((item) => item.targetEntryId === scope);
  const head = scope === 'head';
  const rows = sourceRows(source, relation?.sourceEntryId);
  const fields = head ? target.fields : (entry?.fields ?? []);
  const mappings = value.mappings;
  const quantityField = relation?.targetQuantityFieldId;
  const find = (field: BillObjectField) =>
    mappings.find((item) => item.target.fieldId === field.id && item.target.scope === scope);
  function pending(field: BillObjectField) {
    if (issues.some((item) => item.scope === scope && item.fieldId === field.id)) return true;
    const mapping = find(field);
    if (!mapping) return field.required && field.writable && !field.defaulted;
    return (
      !field.writable ||
      (mapping.aggregate?.mode !== 'COUNT' && incomplete(mapping.value, field.required))
    );
  }
  const change = (field: BillObjectField, next?: Mapping) => {
    // 完成首个有效字符后仍保留本行，直到开始修改另一行或重新筛选。
    if (pendingFilter && pendingFilter.editing !== field.id)
      setPendingFilter({ editing: field.id });
    const current = find(field);
    const retained = mappings.filter((item) => item !== current);
    onChange({ ...value, mappings: next ? [...retained, next] : retained });
  };
  function assign(field: BillObjectField, next: Value) {
    const item = find(field);
    const policy = item?.onNull === 'NULL' && item.value?.kind === 'NULL' ? 'OMIT' : item?.onNull;
    change(field, {
      target: { scope, fieldId: field.id },
      value: next,
      aggregate: item?.aggregate,
      onNull:
        next.kind === 'NULL'
          ? 'NULL'
          : (policy ?? (field.required && !field.defaulted ? 'ERROR' : 'OMIT')),
    });
  }
  const visible = fields.filter(
    (field) =>
      (!pendingFilter || pendingFilter.editing === field.id || pending(field)) &&
      (field.name + ' ' + field.key).toLowerCase().includes(keyword.toLowerCase().trim()),
  );
  return (
    <div className="sm-conversion-mapping">
      <Tree
        blockNode
        defaultExpandAll
        selectedKeys={[scope]}
        onSelect={(keys) => {
          if (keys.length) {
            onScope(String(keys[0]));
            setKeyword('');
            setPendingFilter(undefined);
          }
        }}
        treeData={[
          {
            title: target.name,
            key: 'root',
            selectable: false,
            children: [
              { title: '单据头', key: 'head' },
              ...target.entries.map((item) => ({ title: item.name, key: item.id })),
              { title: '系统维护项', key: 'system' },
            ],
          },
        ]}
      />
      {scope === 'system' ? (
        <Flex vertical gap={10}>
          {systemFields.map(([name, reason]) => (
            <Typography.Text key={name}>
              {name}　{reason}
            </Typography.Text>
          ))}
        </Flex>
      ) : !head && (!relation?.sourceEntryId || relation.mode !== 'EACH') ? (
        <Flex align="center" gap={8}>
          <Typography.Text type="secondary">该分录不生成行</Typography.Text>
          <Button type="link" onClick={onAssociate}>
            设置实体关联
          </Button>
        </Flex>
      ) : (
        <Flex vertical gap={10} className="sm-conversion-panel">
          {head && (
            <Flex align="center" gap={16} data-conversion-field="bizDate" tabIndex={-1}>
              <Typography.Text>
                业务日期 <Typography.Text type="danger">*</Typography.Text>
              </Typography.Text>
              <ValueEditor
                rows={rows}
                spec={{ type: 'DATE', required: true, name: '业务日期' }}
                value={value.bizDate}
                onChange={(bizDate) => onChange({ ...value, bizDate })}
                disabled={disabled}
              />
            </Flex>
          )}
          <Flex wrap align="center" gap={12}>
            <Input
              className="sm-conversion-choice"
              allowClear
              prefix={<SearchOutlined />}
              placeholder="搜索目标名称或标识"
              value={keyword}
              onChange={(event) => setKeyword(event.target.value)}
            />
            <Checkbox checked={codes} onChange={(event) => setCodes(event.target.checked)}>
              显示标识
            </Checkbox>
            <Checkbox
              checked={!!pendingFilter}
              onChange={(event) => setPendingFilter(event.target.checked ? {} : undefined)}
            >
              只看待处理
            </Checkbox>
            <SuggestMappings
              key={scope}
              rows={rows}
              scope={scope}
              fields={fields}
              entryId={relation?.sourceEntryId}
              mappings={mappings}
              last={(lastMatches[scope] ?? []).filter(
                (item) => item.target.fieldId !== quantityField,
              )}
              onChange={(next, added) => {
                setLastMatches((current) => ({ ...current, [scope]: added }));
                onChange({ ...value, mappings: next });
              }}
              disabled={disabled}
            />
          </Flex>
          <EditableDetailTable<BillObjectField>
            editable={!disabled}
            rowKey="id"
            showIndexColumn={false}
            dataSource={visible}
            scroll={{ x: head ? 1030 : 925 }}
            rowClassName={(field) =>
              focus?.scope === scope && focus?.fieldId === field.id ? 'sm-conversion-focused' : ''
            }
            columns={[
              {
                title: '目标字段',
                width: 166,
                fixed: 'left',
                render: (_, field) => (
                  <Flex vertical data-conversion-field={field.id} tabIndex={-1}>
                    <Typography.Text>
                      {field.required && field.writable && (
                        <Typography.Text type="danger">* </Typography.Text>
                      )}
                      {field.name}
                    </Typography.Text>
                    {codes && <Typography.Text type="secondary">{field.key}</Typography.Text>}
                    <Typography.Text type={pending(field) ? 'danger' : 'secondary'}>
                      {field.id === quantityField
                        ? '分次下推数量'
                        : !field.writable
                          ? '目标维护'
                          : field.defaulted
                            ? '可用默认值'
                            : field.required
                              ? '必须映射'
                              : '可省略'}
                    </Typography.Text>
                  </Flex>
                ),
              },
              {
                title: '类型',
                width: 94,
                render: (_, field) => typeNames[field.type] ?? field.type,
              },
              {
                title: '取值方式与来源',
                width: 428,
                render: (_, field) => {
                  const mapping = find(field);
                  if (!field.writable)
                    return mapping ? (
                      <Typography.Text type="danger">字段已改为只读，请清除映射</Typography.Text>
                    ) : (
                      '目标单据计算或维护'
                    );
                  if (mapping?.aggregate?.mode === 'COUNT') return '按筛选后的源分录行数赋值';
                  const options = mapping?.aggregate
                    ? sourceRows(source, mapping.aggregate.sourceEntryId)
                    : rows;
                  return (
                    <ValueEditor
                      rows={options}
                      spec={field}
                      scope={
                        target.definitionSource === 'METADATA'
                          ? { ...value.target, scope, fieldId: field.id, expectedOrgId }
                          : undefined
                      }
                      value={mapping?.value}
                      disabled={disabled || field.id === quantityField}
                      onChange={(next) => assign(field, next)}
                    />
                  );
                },
              },
              {
                title: '合并方式',
                width: 110,
                hidden: !head,
                render: (_, field) =>
                  field.writable ? (
                    <AggregateSettings
                      field={field}
                      source={source}
                      mapping={find(field)}
                      onChange={(next) => change(field, next)}
                      disabled={disabled}
                    />
                  ) : (
                    '—'
                  ),
              },
              {
                title: '遇到空值',
                width: 148,
                render: (_, field) => {
                  const mapping = find(field);
                  if (!mapping || mapping.aggregate?.mode === 'COUNT') return '—';
                  return (
                    <Select
                      disabled={disabled || mapping.value?.kind === 'NULL'}
                      aria-label="空值处理"
                      value={mapping.onNull}
                      options={Object.entries(policies).map(([key, label]) => ({
                        value: key,
                        label,
                        disabled:
                          field.required &&
                          (key === 'NULL' || (key === 'OMIT' && !field.defaulted)),
                      }))}
                      onChange={(onNull: Mapping['onNull']) =>
                        change(field, { ...mapping, onNull })
                      }
                    />
                  );
                },
              },
              {
                title: '操作',
                width: 80,
                render: (_, field) =>
                  field.id === quantityField ? (
                    <Button type="link" onClick={onAssociate}>
                      关联
                    </Button>
                  ) : find(field) ? (
                    <Button type="link" disabled={disabled} onClick={() => change(field)}>
                      清除
                    </Button>
                  ) : (
                    '—'
                  ),
              },
            ]}
          />
        </Flex>
      )}
    </div>
  );
}
