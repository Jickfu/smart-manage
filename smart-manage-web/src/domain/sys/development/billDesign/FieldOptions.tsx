import type { ReactNode } from 'react';
import { Button, Input, InputNumber, Select, Switch } from 'antd';
import { isCalculatedField, isEnum, isMultiple, isReference } from '../billRuntime/billValues';
import type { BillDefinition, BillField } from '../billRuntime/types';
import type { BillFieldRules } from '../billRuntime/fieldTypes';
import ObjectReferenceSettings from './ObjectReferenceSettings';
import ReferenceFilter from './ReferenceFilter';
import CarrySettings from './CarrySettings';
import { isPropertyAssignment } from './carryModel';
import { canReceiveProperty, compatibleProperties, dependentFields } from './referenceModel';
import PanelGroups from './PanelGroups';
import Property from './Property';
import FieldSelector from './FieldSelector';
import { RuleValue } from './RuleValue';
import { canDefaultFrom, fieldOptions, sameKind } from './designOptions';
import FieldConditions from './FieldConditions';
import { ruleColumns } from './ruleOptions';
import type { BillObjectDetail } from '../billObject/types';

interface Props {
  field: BillField;
  definition: BillDefinition;
  installed?: boolean;
  change?: (mutate: (draft: BillDefinition) => void) => void;
  onChange: (patch: Partial<BillField>) => void;
}
const references = [
  { value: 'USER', label: '用户' },
  { value: 'ORG', label: '组织' },
  { value: 'BASIC', label: '通用基础资料' },
  { value: 'APP', label: '应用' },
  { value: 'BILL', label: '业务对象' },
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
  const remaining = new Set(original?.options?.map((option) => option.value));
  function update(index: number, patch: Partial<(typeof items)[number]>) {
    onChange({
      options: items.map((item, position) => (position === index ? { ...item, ...patch } : item)),
    });
  }
  return (
    <>
      {items.map((item, index) => {
        // 一个已发布编码只锁定首次匹配的行，输入同前缀新编码及修复重复草稿时仍可编辑其余行。
        const locked = remaining.delete(item.value);
        return (
          <div key={index}>
            <Property title={'编码 ' + (index + 1)}>
              <Input
                aria-label={'枚举编码 ' + (index + 1)}
                maxLength={80}
                value={item.value}
                disabled={locked}
                onChange={(event) => update(index, { value: event.target.value })}
              />
            </Property>
            <Property title="显示名">
              <Input
                aria-label={'枚举显示名 ' + (index + 1)}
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

export default function FieldOptions({
  definition,
  field,
  installed,
  change,
  onChange,
  original,
}: Props & { original?: BillField }) {
  const owner = definition.entities.find((entity) =>
    entity.fields.some((item) => item.id === field.id),
  )!;
  const others = owner.fields.filter((item) => item.id !== field.id);
  const allFields = definition.entities.flatMap((entity) => entity.fields);
  const excluded = dependentFields(allFields, field.id);
  const dependencies = others.filter((item) => !excluded.has(item.id));
  const compatible = others.filter((item) => sameKind(field, item));
  const rules = field.rules ?? {};
  const fromReference = rules.defaultSource === 'REFERENCE';
  const referenceSources = ruleColumns(
    owner.key === 'head' ? [owner] : [definition.entities[0]!, owner],
  ).filter(
    (item) => compatibleProperties(field, item.field).length > 0 && !excluded.has(item.field.id),
  );
  const calculated = isCalculatedField(definition, field.id);
  const assignment =
    calculated &&
    definition.rules?.find((rule) => rule.targetId === field.id && isPropertyAssignment(rule));
  const sourceId = fromReference
    ? rules.defaultFieldId
    : assignment
      ? assignment.whenTrue?.fieldId
      : undefined;
  const referenceSource = allFields.find((item) => item.id === sourceId);
  const grouping = definition.masterData?.groupFieldId === field.id;
  const identity = grouping || (!!definition.masterData && field.key === 'name');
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
  if (canReceiveProperty(field) || fromReference)
    sources.push({ value: 'REFERENCE', label: '引用属性' });
  if (!isMultiple(field) && ['ORG', 'USER'].includes(ref))
    sources.push({ value: ref, label: ref === 'ORG' ? '当前组织' : '当前用户' });
  if (!definition.masterData && field.type === 'DATE')
    sources.push({ value: 'BIZ_DATE', label: '业务日期' });
  if (isEnum(field))
    groups.push({
      key: 'options',
      label: '枚举项',
      children: <Choices field={field} original={original} onChange={onChange} />,
    });
  if (isReference(field)) {
    function referenceSettings(detail?: BillObjectDetail) {
      return (
        <>
          {!grouping && (
            <ReferenceFilter
              definition={definition}
              field={field}
              fields={dependencies}
              detail={detail}
              filter={rules.filter}
              update={(filter) => patch({ filter })}
              saveSelection={(selection) => patch({ filter: undefined, selection })}
            />
          )}
          {change && !isMultiple(field) && (
            <CarrySettings source={field} definition={definition} change={change} detail={detail} />
          )}
        </>
      );
    }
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
                disabled={installed || grouping}
                onChange={(target: BillField['target']) => onChange({ target })}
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
          {field.target === 'BILL' ? (
            <ObjectReferenceSettings
              ownerKey={definition.objectKey}
              treeOnly={grouping}
              globalOnly={grouping && definition.masterData?.scope === 'GLOBAL'}
              installed={installed}
              value={field.objectRef}
              onChange={(objectRef) => onChange({ objectRef })}
            >
              {(detail) =>
                (field.objectRef || rules.filter || rules.selection) && referenceSettings(detail)
              }
            </ObjectReferenceSettings>
          ) : (
            referenceSettings()
          )}
        </>
      ),
    });
  }
  groups.push({
    key: 'value',
    label: '取值与校验',
    children: (
      <>
        {calculated && <Property title="取值来源">业务规则计算</Property>}
        {!calculated && !definition.masterData && numeric && owner.key === 'head' && (
          <Property title="分录合计">
            <FieldSelector
              aria-label="分录合计"
              allowClear
              placeholder="不汇总"
              value={rules.sumFieldId}
              options={ruleColumns(definition.entities.slice(1)).filter(
                (item) => item.field.type === field.type,
              )}
              onChange={(sumFieldId) =>
                patch({
                  sumFieldId,
                  defaultSource: null,
                  defaultValue: null,
                  defaultFieldId: null,
                  referenceProperty: null,
                  onlyEmpty: undefined,
                })
              }
            />
          </Property>
        )}
        {!calculated && !rules.sumFieldId && (
          <>
            <Property title="默认来源">
              <Select
                aria-label="默认来源"
                value={rules.defaultSource ?? 'FIXED'}
                options={sources}
                onChange={(defaultSource: BillFieldRules['defaultSource']) =>
                  patch({
                    defaultSource,
                    defaultValue: null,
                    defaultFieldId: null,
                    referenceProperty: null,
                    onlyEmpty: undefined,
                  })
                }
              />
            </Property>
            {fromReference ? (
              <>
                <Property title="引用字段">
                  <FieldSelector
                    aria-label="引用字段"
                    placeholder="选择单选引用"
                    notFoundContent="没有类型匹配的单头或同行单选引用"
                    value={rules.defaultFieldId}
                    options={
                      owner.key === 'head'
                        ? fieldOptions(referenceSources.map((item) => item.field))
                        : referenceSources
                    }
                    onChange={(defaultFieldId) =>
                      patch({ defaultFieldId, referenceProperty: null })
                    }
                  />
                </Property>
                <Property title="取值属性">
                  <FieldSelector
                    aria-label="取值属性"
                    placeholder="选择引用属性"
                    disabled={!rules.defaultFieldId}
                    value={rules.referenceProperty}
                    options={compatibleProperties(field, referenceSource).map((item) => ({
                      value: item.id,
                      label: item.name,
                    }))}
                    onChange={(referenceProperty) => patch({ referenceProperty })}
                  />
                </Property>
                <Property title="仅补空值">
                  <Switch
                    size="small"
                    aria-label="仅补空值"
                    checked={!!rules.onlyEmpty}
                    onChange={(onlyEmpty) => patch({ onlyEmpty: onlyEmpty || undefined })}
                  />
                </Property>
              </>
            ) : rules.defaultSource === 'FIELD' ? (
              <Property title="来源字段">
                <FieldSelector
                  aria-label="来源字段"
                  placeholder="选择同行字段"
                  notFoundContent="没有可用的同类型同行字段"
                  value={rules.defaultFieldId}
                  options={fieldOptions(dependencies.filter((item) => canDefaultFrom(field, item)))}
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
        {referenceSource && change && (
          <CarrySettings
            definition={definition}
            source={referenceSource}
            receiver={field}
            change={change}
          />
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
        {(numeric || field.type === 'DATE' || field.type === 'DATETIME') &&
          (['min', 'max'] as const).map((key) => {
            const id = key === 'min' ? 'minFieldId' : 'maxFieldId';
            const label = key === 'min' ? '下限' : '上限';
            return (
              <div key={key}>
                <Property title={label + '来源'}>
                  <FieldSelector
                    aria-label={label + '来源'}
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
        {!definition.masterData && (
          <Property title="提交必填">
            <Switch
              size="small"
              checked={!!rules.submitRequired || !!field.required}
              disabled={!!field.required}
              onChange={(submitRequired) => patch({ submitRequired })}
            />
          </Property>
        )}
      </>
    ),
  });
  groups.push({
    key: 'conditions',
    label: '状态与联动',
    children: (
      <>
        <Property title="隐藏">
          <Switch
            size="small"
            checked={!!rules.hidden}
            disabled={fromReference || identity}
            onChange={(hidden) => patch({ hidden })}
          />
        </Property>
        <Property title="只读">
          <Switch
            size="small"
            checked={!!rules.readOnly || !!rules.sumFieldId}
            disabled={!!rules.sumFieldId || fromReference || identity}
            onChange={(readOnly) => patch({ readOnly })}
          />
        </Property>
        {(Object.keys(conditions) as (keyof typeof conditions)[])
          .filter((key) => !identity && (!fromReference || key !== 'readOnlyWhen'))
          .map((key) => (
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
