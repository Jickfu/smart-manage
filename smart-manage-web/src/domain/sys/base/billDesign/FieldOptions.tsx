import type { ReactNode } from 'react';
import { Button, Input, InputNumber, Select, Switch } from 'antd';
import { isEnum, isMultiple, isReference } from '../billRuntime/billValues';
import type { BillDefinition, BillField } from '../billRuntime/types';
import type { BillFieldRules, Filter } from '../billRuntime/fieldTypes';
import PanelGroups from './PanelGroups';
import Property from './Property';
import { RuleValue } from './RuleValue';
import { fieldOptions, sameKind } from './designOptions';
import FieldConditions from './FieldConditions';

interface Props {
  field: BillField;
  definition: BillDefinition;
  installed?: boolean;
  onChange: (patch: Partial<BillField>) => void;
}
const references = [
  { value: 'USER', label: '用户' },
  { value: 'ORG', label: '组织' },
  { value: 'BASIC', label: '通用基础资料' },
  { value: 'APP', label: '应用' },
];
const conditions = {
  visibleWhen: '显示条件',
  requiredWhen: '必填条件',
  readOnlyWhen: '只读条件',
} as const;

function Choices({
  field,
  onChange,
  original,
}: Pick<Props, 'field' | 'onChange'> & { original?: BillField }) {
  const items = field.options ?? [];
  const installed = original?.options;
  function update(index: number, patch: Partial<(typeof items)[number]>) {
    onChange({
      options: items.map((item, position) => (position === index ? { ...item, ...patch } : item)),
    });
  }
  return (
    <>
      {items.map((item, index) => {
        const locked = installed?.some((option) => option.value === item.value);
        return (
          <div key={index}>
            <Property title={'编码 ' + (index + 1)}>
              <Input
                maxLength={80}
                value={item.value}
                disabled={locked}
                onChange={(event) => update(index, { value: event.target.value })}
              />
            </Property>
            <Property title="显示名">
              <Input
                maxLength={100}
                value={item.label}
                onChange={(event) => update(index, { label: event.target.value })}
              />
            </Property>
            <Property title="启用">
              <Switch
                size="small"
                checked={!item.disabled}
                onChange={(enabled) => update(index, { disabled: !enabled })}
              />
              <Button
                type="link"
                size="small"
                disabled={index === 0}
                onClick={() => {
                  const options = [...items];
                  options.splice(index, 1);
                  options.splice(index - 1, 0, item);
                  onChange({ options });
                }}
              >
                上移
              </Button>
              {!locked && (
                <Button
                  type="link"
                  danger
                  size="small"
                  onClick={() => onChange({ options: items.filter((option) => option !== item) })}
                >
                  移除
                </Button>
              )}
            </Property>
          </div>
        );
      })}
      <Button
        type="link"
        disabled={items.length >= 500}
        onClick={() => onChange({ options: [...items, { value: '', label: '' }] })}
      >
        添加枚举项
      </Button>
    </>
  );
}

function ReferenceFilter({
  field,
  fields,
  filter,
  update,
}: {
  field: BillField;
  fields: BillField[];
  filter?: Filter | null;
  update: (next: Filter | null) => void;
}) {
  const target = field.target ?? field.type;
  const attributes = [
    { value: 'name', label: '名称' },
    { value: 'number', label: '编码' },
    { value: 'id', label: '标识' },
  ];
  if (target === 'ORG') attributes.push({ value: 'member', label: '用户有效任职' });
  const member = filter?.attribute === 'member';
  const sources = fields.filter(
    (other) =>
      !isMultiple(other) &&
      (member ? (other.target ?? other.type) === 'USER' : other.type !== 'BOOLEAN'),
  );
  return (
    <>
      <Property title="候选过滤">
        <Select
          aria-label="候选过滤"
          placeholder="不限"
          allowClear
          value={filter?.attribute}
          options={attributes}
          onChange={(attribute: Filter['attribute']) =>
            update(attribute ? { attribute, operator: 'EQ' } : null)
          }
        />
      </Property>
      {filter && (
        <>
          {!member && (
            <Property title="匹配方式">
              <Select
                value={filter.operator}
                options={[
                  { value: 'EQ', label: '等于' },
                  { value: 'CONTAINS', label: '包含' },
                  { value: 'PREFIX', label: '开头为' },
                ]}
                onChange={(operator: Filter['operator']) => update({ ...filter, operator })}
              />
            </Property>
          )}
          <Property title={member ? '任职用户' : '筛选来源'}>
            <Select
              allowClear={!member}
              placeholder={member ? '选择用户字段' : '使用固定值'}
              options={fieldOptions(sources)}
              value={filter.fieldId}
              onChange={(fieldId) => update({ ...filter, fieldId, value: null })}
            />
          </Property>
          {!member && !filter.fieldId && (
            <Property title="筛选值">
              <Input
                value={filter.value ?? ''}
                maxLength={255}
                onChange={(event) => update({ ...filter, value: event.target.value })}
              />
            </Property>
          )}
        </>
      )}
    </>
  );
}

export default function FieldOptions({
  definition,
  field,
  installed,
  onChange,
  original,
}: Props & { original?: BillField }) {
  const owner = definition.entities.find((entity) =>
    entity.fields.some((item) => item.id === field.id),
  )!;
  const others = owner.fields.filter((item) => item.id !== field.id);
  const compatible = others.filter((item) => sameKind(field, item));
  const rules = field.rules ?? {};
  function patch(changes: Partial<BillFieldRules>) {
    onChange({ rules: { ...rules, ...changes } });
  }
  const groups: { key: string; label: string; children: ReactNode }[] = [];
  const ref = field.target ?? field.type;
  const numeric = field.type === 'DECIMAL' || field.type === 'INTEGER';
  const sources = [
    { value: 'FIXED', label: '固定值' },
    { value: 'FIELD', label: '同行字段' },
  ];
  if (!isMultiple(field) && ['ORG', 'USER'].includes(ref))
    sources.push({ value: ref, label: ref === 'ORG' ? '当前组织' : '当前用户' });
  if (field.type === 'DATE') sources.push({ value: 'BIZ_DATE', label: '业务日期' });
  if (isEnum(field))
    groups.push({
      key: 'options',
      label: '枚举项',
      children: <Choices field={field} original={original} onChange={onChange} />,
    });
  if (isReference(field))
    groups.push({
      key: 'reference',
      label: '引用设置',
      children: (
        <>
          {['REFERENCE', 'MULTI_REFERENCE'].includes(field.type) && (
            <Property title="引用对象">
              <Select
                aria-label="引用对象"
                options={references}
                value={field.target}
                disabled={installed}
                onChange={(target: BillField['target']) =>
                  onChange({
                    target,
                    category: null,
                    rules: {
                      ...rules,
                      filter: null,
                      defaultSource: null,
                      defaultFieldId: null,
                      defaultValue: null,
                    },
                  })
                }
              />
            </Property>
          )}
          <Property title="显示方式">
            <Select
              value={rules.display ?? 'name'}
              options={[
                { value: 'name', label: '名称' },
                { value: 'number', label: '编码' },
                { value: 'both', label: '编码和名称' },
              ]}
              onChange={(display: BillFieldRules['display']) => patch({ display })}
            />
          </Property>
          <ReferenceFilter
            field={field}
            fields={others}
            filter={rules.filter}
            update={(filter) => patch({ filter })}
          />
        </>
      ),
    });
  groups.push({
    key: 'value',
    label: '取值与校验',
    children: (
      <>
        {numeric && owner.key === 'head' && (
          <Property title="分录合计">
            <Select
              aria-label="分录合计"
              allowClear
              placeholder="不汇总"
              value={rules.sumFieldId}
              options={definition.entities
                .slice(1)
                .flatMap((entity) =>
                  entity.fields
                    .filter((item) => item.type === field.type)
                    .map((item) => ({ value: item.id, label: entity.name + ' / ' + item.name })),
                )}
              onChange={(sumFieldId) =>
                patch({ sumFieldId, defaultSource: null, defaultValue: null, defaultFieldId: null })
              }
            />
          </Property>
        )}
        {!rules.sumFieldId && (
          <>
            <Property title="默认来源">
              <Select
                value={rules.defaultSource ?? 'FIXED'}
                options={sources}
                onChange={(defaultSource: BillFieldRules['defaultSource']) =>
                  patch({ defaultSource, defaultValue: null, defaultFieldId: null })
                }
              />
            </Property>
            {rules.defaultSource === 'FIELD' ? (
              <Property title="来源字段">
                <Select
                  value={rules.defaultFieldId}
                  options={fieldOptions(compatible)}
                  onChange={(defaultFieldId) => patch({ defaultFieldId })}
                />
              </Property>
            ) : (
              (!rules.defaultSource || rules.defaultSource === 'FIXED') && (
                <Property title="默认值">
                  <RuleValue
                    field={field}
                    value={rules.defaultValue}
                    onChange={(defaultValue) => patch({ defaultValue })}
                  />
                </Property>
              )
            )}
          </>
        )}
        {field.type === 'TEXT' && (
          <Property title="最小长度">
            <InputNumber
              precision={0}
              min={0}
              max={field.maxLength ?? 255}
              value={rules.minLength}
              onChange={(minLength) => patch({ minLength })}
            />
          </Property>
        )}
        {isMultiple(field) && (
          <>
            <Property title="最少选择">
              <InputNumber
                precision={0}
                min={0}
                max={100}
                value={rules.minCount}
                onChange={(minCount) => patch({ minCount })}
              />
            </Property>
            <Property title="最多选择">
              <InputNumber
                precision={0}
                min={1}
                max={100}
                value={rules.maxCount}
                onChange={(maxCount) => patch({ maxCount })}
              />
            </Property>
          </>
        )}
        {(numeric || field.type === 'DATE') &&
          (['min', 'max'] as const).map((key) => {
            const id = key === 'min' ? 'minFieldId' : 'maxFieldId';
            const label = key === 'min' ? '下限' : '上限';
            return (
              <div key={key}>
                <Property title={label + '来源'}>
                  <Select
                    allowClear
                    placeholder="固定值"
                    value={rules[id]}
                    options={fieldOptions(compatible)}
                    onChange={(next) => patch({ [id]: next, [key]: null })}
                  />
                </Property>
                {!rules[id] && (
                  <Property title={label}>
                    <RuleValue
                      field={field}
                      value={rules[key]}
                      onChange={(next) => patch({ [key]: next })}
                    />
                  </Property>
                )}
              </div>
            );
          })}
        <Property title="提交必填">
          <Switch
            size="small"
            checked={!!rules.submitRequired || !!field.required}
            disabled={!!field.required}
            onChange={(submitRequired) => patch({ submitRequired })}
          />
        </Property>
      </>
    ),
  });
  groups.push({
    key: 'conditions',
    label: '状态与联动',
    children: (
      <>
        <Property title="隐藏">
          <Switch size="small" checked={!!rules.hidden} onChange={(hidden) => patch({ hidden })} />
        </Property>
        <Property title="只读">
          <Switch
            size="small"
            checked={!!rules.readOnly || !!rules.sumFieldId}
            disabled={!!rules.sumFieldId}
            onChange={(readOnly) => patch({ readOnly })}
          />
        </Property>
        {(Object.keys(conditions) as (keyof typeof conditions)[]).map((key) => (
          <FieldConditions
            key={key}
            fields={others}
            label={conditions[key]}
            value={rules[key]}
            onChange={(condition) => patch({ [key]: condition })}
          />
        ))}
      </>
    ),
  });
  return <PanelGroups scope="field-options" items={groups} />;
}
