import { useState } from 'react';
import { Button, Flex, Input, Select, Switch, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import {
  businessPlan,
  ruleInputs,
  type BillRule,
  type RuleTest,
} from '../billRuntime/businessRules';
import { isReference, isMultiple } from '../billRuntime/billValues';
import type { BillDefinition, BillControl } from '../billRuntime/types';
import { useFunctions } from '../formula/useFunctions';
import { designId } from './model';
import { acceptsDraftValue, sameKind, fieldDependencies } from './designOptions';
import PanelGroups from './PanelGroups';
import Property from './Property';
import FieldSelector from './FieldSelector';
import { rulePropertyIssue } from './referenceModel';
import RuleExpression from './RuleExpression';
import { ruleColumns, sourceFields, ruleValueIssue, type RuleColumn } from './ruleOptions';
import { RuleValue } from './RuleValue';
import './ruleSettings.css';

const actions = {
  CHECK: '条件成立时阻止操作',
  REQUIRED: '条件必填',
  HIDE: '条件隐藏',
  LOCK: '条件只读',
  ASSIGN: '计算取值',
};
const operators = {
  EQ: '等于',
  NE: '不等于',
  GT: '大于',
  GE: '大于等于',
  LT: '小于',
  LE: '小于等于',
  EMPTY: '为空',
  NOT_EMPTY: '不为空',
};
const operation = (action: BillRule['action']) => action === 'CHECK' || action === 'REQUIRED';
const emptyTest = (test: RuleTest) => test.operator === 'EMPTY' || test.operator === 'NOT_EMPTY';

interface Props {
  definition: BillDefinition;
  node: BillControl;
  onChange: (rules: BillRule[]) => void;
  onOpenProperties: () => void;
}
function condition(fieldId = ''): RuleTest {
  return { fieldId, operator: 'EMPTY' };
}
function ConditionRow({
  test,
  columns,
  onChange,
  onRemove,
}: {
  test: RuleTest;
  columns: RuleColumn[];
  onChange: (test: RuleTest) => void;
  onRemove: () => void;
}) {
  const sources = sourceFields(columns);
  const selected = sources.find(
    (item) => item.fieldId === test.fieldId && item.property === (test.property ?? undefined),
  );
  const source = selected?.field;
  const literal = source && !isReference(source) && !isMultiple(source);
  const comparable = source && ['DATE', 'INTEGER', 'DECIMAL'].includes(source.type);
  const available = (Object.keys(operators) as RuleTest['operator'][]).filter(
    (key) => comparable || !['GT', 'GE', 'LT', 'LE'].includes(key),
  );
  const targets = columns.filter(
    (item) => source && source.id !== item.field.id && sameKind(source, item.field),
  );
  return (
    <div className="sm-bd-rule-condition">
      <FieldSelector
        aria-label="判断字段"
        placeholder="判断字段"
        value={test.property ? test.fieldId + '/' + test.property : test.fieldId}
        options={sources}
        onChange={(key) => {
          const chosen = sources.find((item) => item.value === key);
          if (chosen) onChange({ ...condition(chosen.fieldId), property: chosen.property });
        }}
      />
      <Select
        aria-label="比较方式"
        value={test.operator}
        options={available.map((key) => ({ value: key, label: operators[key] }))}
        onChange={(operator) =>
          onChange({ fieldId: test.fieldId, property: test.property, operator })
        }
      />
      {emptyTest(test) || !source ? (
        <>
          <span />
          <span />
        </>
      ) : (
        <>
          <Select
            aria-label="比较来源"
            value={test.otherId == null && literal ? 'literal' : 'field'}
            disabled={!literal}
            options={[
              { value: 'literal', label: '固定值' },
              { value: 'field', label: '字段' },
            ]}
            onChange={(type) =>
              onChange({
                operator: test.operator,
                fieldId: test.fieldId,
                property: test.property,
                otherId: type === 'field' ? '' : undefined,
              })
            }
          />
          {test.otherId == null && literal ? (
            <RuleValue
              field={source}
              value={test.literal}
              onChange={(value) =>
                onChange({ ...test, literal: Array.isArray(value) ? null : value })
              }
            />
          ) : (
            <FieldSelector
              aria-label="比较字段"
              placeholder="同类型字段"
              value={test.otherId || undefined}
              options={targets}
              onChange={(otherId) => onChange({ ...test, otherId })}
            />
          )}
        </>
      )}
      <Button type="link" danger onClick={onRemove}>
        移除
      </Button>
    </div>
  );
}

function RuleDialog({
  definition,
  initial,
  onClose,
  onSave,
}: {
  definition: BillDefinition;
  initial: BillRule;
  onClose: () => void;
  onSave: (rule: BillRule) => void;
}) {
  const [rule, setRule] = useState(initial);
  const [warning, setWarning] = useState<string>();
  const [typing, setTyping] = useState<Record<string, boolean>>({});
  const columns = ruleColumns(definition.entities);
  const target = columns.find((item) => item.value === rule.targetId);
  const assign = rule.action === 'ASSIGN';
  const check = operation(rule.action);
  const functions = useFunctions(assign);
  const scoped = columns.filter(
    (item) => item.entity.key === 'head' || item.entity === target?.entity,
  );
  function update(patch: Partial<BillRule>) {
    setWarning(undefined);
    if (patch.action || patch.targetId) setTyping({});
    if (patch.conditions?.length === 0) setTyping((current) => ({ ...current, whenFalse: false }));
    setRule({ ...rule, ...patch });
  }
  function validate() {
    if (assign && (typing.whenTrue || (rule.conditions.length && typing.whenFalse)))
      return '请先转换表达式或取消录入';
    if (!rule.name.trim() || !target) return '请输入规则名称并选择目标字段';
    const propertyIssue = rulePropertyIssue(
      [rule],
      new Map(scoped.map(({ field }) => [field.id, field])),
    );
    if (propertyIssue) return propertyIssue;
    if (!check && target.field.id === definition.dataPolicy?.selfField)
      return '不能用业务规则锁定或修改归属字段';
    if (
      (rule.action === 'HIDE' || rule.action === 'LOCK') &&
      target.field.rules?.defaultSource === 'REFERENCE'
    )
      return '引用带出字段不可设置条件隐藏或只读';
    if (!check && !acceptsDraftValue(target.field)) return '请选择可写入的普通字段';
    if (
      assign &&
      (!['INTEGER', 'DECIMAL', 'BOOLEAN', 'DATE', 'TEXT'].includes(target.field.type) ||
        target.field.rules?.visibleWhen ||
        target.field.rules?.readOnlyWhen ||
        definition.sourceLockedFields?.includes(rule.targetId))
    )
      return '请使用未冻结的普通文本、数值、日期或布尔字段作为计算目标';
    if (rule.action === 'CHECK' && (!rule.conditions.length || !rule.message?.trim()))
      return '请设置阻止操作的条件和提示信息';
    if (
      rule.conditions.some(
        (test) => !test.fieldId || (!emptyTest(test) && !test.otherId && test.literal == null),
      )
    )
      return '请补全判断字段和比较值';
    if (assign) {
      const issue =
        ruleValueIssue(rule.whenTrue) || (rule.conditions.length && ruleValueIssue(rule.whenFalse));
      if (issue) return issue;
    }
    return businessPlan({
      ...definition,
      rules: [...(definition.rules ?? []).filter((item) => item.id !== rule.id), rule],
    }).error;
  }
  function configure(action: BillRule['action']) {
    update({
      action,
      stage: operation(action) ? 'SAVE' : undefined,
      whenTrue: action === 'ASSIGN' ? { kind: 'FIELD' } : undefined,
      whenFalse: action === 'ASSIGN' && rule.conditions.length ? { kind: 'LITERAL' } : undefined,
      message: undefined,
    });
  }
  return (
    <AppModal
      open
      title="业务规则"
      width={860}
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>取消</Button>
          <Button
            type="primary"
            onClick={() => {
              const error = validate();
              if (error) setWarning(error);
              else onSave({ ...rule, name: rule.name.trim() });
            }}
          >
            确定
          </Button>
        </>
      }
    >
      <div className="sm-bd-dialog-content sm-bd-rule-dialog">
        <Property title="规则名称">
          <Input
            aria-label="规则名称"
            maxLength={100}
            value={rule.name}
            onChange={(event) => update({ name: event.target.value })}
          />
        </Property>
        <Property title="目标字段">
          <FieldSelector
            aria-label="目标字段"
            placeholder="选择字段，明细字段按行执行"
            options={columns}
            value={rule.targetId || undefined}
            onChange={(targetId) =>
              update({
                targetId,
                conditions: [],
                whenTrue: assign ? { kind: 'FIELD' } : undefined,
                whenFalse: undefined,
              })
            }
          />
        </Property>
        <Property title="执行动作">
          <Select
            aria-label="执行动作"
            options={Object.entries(actions).map(([value, label]) => ({ value, label }))}
            value={rule.action}
            onChange={configure}
          />
        </Property>
        {check && (
          <Property title="校验时机">
            <Select
              aria-label="校验时机"
              value={rule.stage ?? 'SAVE'}
              options={[
                { label: '保存和提交', value: 'SAVE' },
                ...(definition.operations.includes('submit')
                  ? [{ label: '仅提交时', value: 'SUBMIT' }]
                  : []),
              ]}
              onChange={(stage) => update({ stage })}
            />
          </Property>
        )}
        <Flex justify="space-between" align="center">
          <Select
            aria-label="条件组合"
            value={rule.match}
            options={[
              { value: 'ALL', label: '满足全部条件' },
              { value: 'ANY', label: '满足任一条件' },
            ]}
            onChange={(match) => update({ match })}
          />
          <Button
            type="link"
            disabled={!target || rule.conditions.length >= 20}
            onClick={() =>
              update({
                conditions: [
                  ...rule.conditions,
                  condition(
                    rule.action === 'CHECK' || rule.action === 'REQUIRED' ? rule.targetId : '',
                  ),
                ],
                whenFalse: assign ? (rule.whenFalse ?? { kind: 'LITERAL' }) : undefined,
              })
            }
          >
            新增条件
          </Button>
        </Flex>
        {rule.conditions.length === 0 && (
          <Typography.Text type="secondary">未设置条件时始终执行</Typography.Text>
        )}
        {rule.conditions.map((test, index) => (
          <ConditionRow
            key={index}
            test={test}
            columns={scoped}
            onChange={(value) =>
              update({
                conditions: rule.conditions.map((item, position) =>
                  position === index ? value : item,
                ),
              })
            }
            onRemove={() =>
              update({
                conditions: rule.conditions.filter((_, position) => position !== index),
                whenFalse: rule.conditions.length === 1 ? undefined : rule.whenFalse,
              })
            }
          />
        ))}
        {assign &&
          target &&
          (['whenTrue', 'whenFalse'] as const).map((key) =>
            key === 'whenFalse' && !rule.conditions.length ? null : (
              <Property
                key={target.value + key}
                title={key === 'whenTrue' ? '成立时取值' : '否则取值'}
              >
                <RuleExpression
                  columns={columns}
                  target={target}
                  onTyping={(active) => setTyping((current) => ({ ...current, [key]: active }))}
                  type={target.field.type}
                  functions={functions.data ?? []}
                  value={rule[key] ?? { kind: 'LITERAL' }}
                  onChange={(value) => update({ [key]: value })}
                />
              </Property>
            ),
          )}
        {check && (
          <Property title="提示信息">
            <Input
              aria-label="提示信息"
              placeholder={rule.action === 'REQUIRED' ? '必填' : '请输入阻止操作的原因'}
              maxLength={300}
              value={rule.message ?? ''}
              onChange={(event) => update({ message: event.target.value })}
            />
          </Property>
        )}
        <Property title="启用">
          <Switch checked={rule.enabled} onChange={(enabled) => update({ enabled })} />
        </Property>
        {warning && (
          <Typography.Text type="danger" role="alert">
            {warning}
          </Typography.Text>
        )}
      </div>
    </AppModal>
  );
}

export default function RuleSettings({ definition, node, onChange, onOpenProperties }: Props) {
  const [scope, setScope] = useState('ALL');
  const [editing, setEditing] = useState<BillRule>();
  const rules = definition.rules ?? [];
  const columns = ruleColumns(definition.entities);
  const fields = columns.filter((item) =>
    node.fieldId ? item.value === node.fieldId : !node.entityId || node.entityId === item.entity.id,
  );
  const related = rules.filter((rule) => {
    if (node.id === definition.layout.id) return true;
    const ids = ruleInputs(rule);
    return fields.some((item) => item.value === rule.targetId || ids.has(item.value));
  });
  const visible = related.filter(
    (rule) =>
      scope === 'ALL' ||
      (scope === 'ENABLED' && rule.enabled) ||
      (scope === 'DISABLED' && !rule.enabled) ||
      rule.action === scope,
  );
  const current = fields.find((item) => item.value === node.fieldId)?.field;
  const settings = current ? fieldDependencies(current).filter((item) => item.id) : [];
  function fieldLabel(id?: string | null) {
    const column = columns.find((item) => item.value === id);
    return column ? column.label : '已失效 · ' + id;
  }
  function save(rule: BillRule) {
    onChange(
      rules.some((item) => item.id === rule.id)
        ? rules.map((item) => (item.id === rule.id ? rule : item))
        : [...rules, rule],
    );
    setEditing(undefined);
  }
  function move(rule: BillRule, direction: number) {
    const next = [...rules];
    const position = rules.indexOf(rule);
    const other = visible[visible.indexOf(rule) + direction];
    if (!other) return;
    next[position] = other;
    next[rules.indexOf(other)] = rule;
    onChange(next);
  }
  return (
    <PanelGroups
      scope="businessRules"
      items={[
        {
          key: 'rules',
          label: '业务规则',
          children: (
            <>
              {settings.length > 0 && (
                <div className="sm-bd-binding">
                  <Flex justify="space-between" align="center">
                    <Typography.Text>字段属性</Typography.Text>
                    <Button size="small" type="link" onClick={onOpenProperties}>
                      编辑属性
                    </Button>
                  </Flex>
                  {settings.map((item) => (
                    <div key={item.label}>
                      {item.label} · {fieldLabel(item.id)}
                    </div>
                  ))}
                </div>
              )}
              {(related.length > 1 || scope !== 'ALL') && (
                <Property title="筛选">
                  <Select
                    aria-label="筛选规则"
                    value={scope}
                    onChange={setScope}
                    options={[
                      { value: 'ALL', label: '全部规则' },
                      { value: 'ENABLED', label: '已启用' },
                      { value: 'DISABLED', label: '已停用' },
                      ...Object.entries(actions).map(([value, label]) => ({ value, label })),
                    ]}
                  />
                </Property>
              )}
              {visible.map((rule, index) => (
                <div className="sm-bd-binding" key={rule.id}>
                  <Flex justify="space-between" align="center">
                    <Typography.Link ellipsis onClick={() => setEditing(rule)}>
                      {rule.name}
                    </Typography.Link>
                    <Typography.Text type="secondary">
                      {rule.enabled ? '已启用' : '已停用'}
                    </Typography.Text>
                  </Flex>
                  <div>
                    {fieldLabel(rule.targetId)} · {actions[rule.action]}
                  </div>
                  <Typography.Text type="secondary">
                    {rule.stage === 'SUBMIT'
                      ? '仅提交'
                      : rule.stage === 'SAVE'
                        ? '保存和提交'
                        : '编辑联动'}
                    {rule.conditions.length
                      ? ' · ' +
                        (rule.match === 'ALL' ? '全部' : '任一') +
                        ' ' +
                        rule.conditions.length +
                        ' 项条件'
                      : ' · 无条件'}
                  </Typography.Text>
                  <Flex justify="end">
                    <Button
                      type="link"
                      size="small"
                      disabled={!index}
                      onClick={() => move(rule, -1)}
                    >
                      上移
                    </Button>
                    <Button
                      type="link"
                      size="small"
                      disabled={index === visible.length - 1}
                      onClick={() => move(rule, 1)}
                    >
                      下移
                    </Button>
                    <Button
                      type="link"
                      danger
                      size="small"
                      onClick={() => onChange(rules.filter((item) => item.id !== rule.id))}
                    >
                      移除
                    </Button>
                  </Flex>
                </div>
              ))}
              <Button
                type="link"
                disabled={!fields.length || rules.length >= 64}
                onClick={() =>
                  setEditing({
                    id: designId(),
                    name: '',
                    enabled: true,
                    action: 'CHECK',
                    stage: 'SAVE',
                    match: 'ALL',
                    targetId: node.fieldId ?? fields[0]?.value ?? '',
                    conditions: [],
                  })
                }
              >
                新增业务规则
              </Button>
              {editing && (
                <RuleDialog
                  definition={definition}
                  initial={editing}
                  onClose={() => setEditing(undefined)}
                  onSave={save}
                />
              )}
            </>
          ),
        },
      ]}
    />
  );
}
