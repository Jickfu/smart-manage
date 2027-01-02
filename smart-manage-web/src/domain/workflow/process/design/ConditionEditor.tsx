import { useState } from 'react';
import { Alert, Button, Form, Input, Select } from 'antd';
import SearchOutlined from '@ant-design/icons/SearchOutlined';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import type { EditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { ConditionValueInput } from './ConditionValueInput';
import {
  conditionError,
  operators,
  previewCondition,
  detailAggregates,
  isExtreme,
  isEmptyComparison,
  needsRowFilter,
  type DetailChoice,
  type FieldChoice,
} from './model';
import type { Condition, DetailRule, DetailAggregate, Rule } from './types';

interface Props {
  id?: string;
  snapshot?: EditSnapshot;
  value?: Condition;
  label?: string;
  /** 显示文字和条件是同一次编辑，撤销时也必须一起恢复。 */
  onBranchChange?: (label: string, condition?: Condition) => void;
  fields: FieldChoice[];
  details?: DetailChoice[];
  onChange?: (condition?: Condition) => void;
  disabled?: boolean;
}
const operatorChoices = Object.entries(operators).map(([value, label]) => ({ label, value }));
const emptyFilter = (): Condition => ({ logic: 'AND', rules: [{ field: '', operator: 'EQ' }] });
function emptyPlaceholder(group?: Condition) {
  const first = group?.rules[0];
  return (
    group?.rules.length === 1 &&
    first &&
    'operator' in first &&
    !('collection' in first) &&
    !first.field
  );
}

function DetailRuleEditor({
  rule,
  details,
  depth,
  onChange,
}: {
  rule: DetailRule;
  details: DetailChoice[];
  depth: number;
  onChange: (rule: DetailRule) => void;
}) {
  const selected = details.find((detail) => detail.value === rule.collection);
  const numeric = selected?.fields.filter((field) => field.type === 'NUMBER') ?? [];
  const required = needsRowFilter(rule.aggregate);
  function chooseAggregate(aggregate: DetailAggregate) {
    const { collection, filter } = rule;
    // 更换统计方式时移除旧方式独有的属性，保留已填写的行筛选。
    if (needsRowFilter(aggregate)) {
      onChange({ collection, aggregate, filter: filter ?? emptyFilter() });
      return;
    }
    onChange({
      collection,
      aggregate,
      filter: emptyPlaceholder(filter) ? undefined : filter,
      field: aggregate === 'COUNT' ? undefined : (rule.field ?? numeric[0]?.value),
      operator:
        !isExtreme(aggregate) && isEmptyComparison(rule.operator) ? 'GE' : (rule.operator ?? 'GE'),
      value: rule.value,
    });
  }
  return (
    <section className="sm-wf-group sm-wf-detail-rule">
      <div className="sm-wf-detail-grid">
        <Select
          aria-label="明细集合"
          value={rule.collection}
          options={details.map(({ value, label }) => ({ value, label }))}
          onChange={(collection) =>
            onChange({ collection, aggregate: 'ANY', filter: emptyFilter() })
          }
        />
        <Select
          aria-label="明细判断方式"
          value={rule.aggregate}
          options={Object.entries(detailAggregates).map(([value, label]) => ({
            value,
            label,
            disabled: !numeric.length && ['SUM', 'MIN', 'MAX'].includes(value),
          }))}
          onChange={chooseAggregate}
        />
        {!required && rule.aggregate !== 'COUNT' && (
          <Select
            aria-label="统计字段"
            placeholder="选择数值字段"
            value={rule.field}
            options={numeric}
            onChange={(field) => onChange({ ...rule, field })}
          />
        )}
        {!required && (
          <>
            <Select
              aria-label="统计比较方式"
              value={rule.operator}
              options={operatorChoices.filter(
                (item) => isExtreme(rule.aggregate) || !isEmptyComparison(item.value),
              )}
              onChange={(operator) =>
                onChange({
                  ...rule,
                  operator,
                  value: isEmptyComparison(operator) ? undefined : rule.value,
                })
              }
            />
            {!isEmptyComparison(rule.operator) && (
              <Input
                aria-label="统计比较值"
                value={rule.value}
                placeholder="输入数值"
                onChange={(event) => onChange({ ...rule, value: event.target.value })}
              />
            )}
          </>
        )}
      </div>
      <div className="sm-wf-section">
        <p className="sm-wf-hint">
          {rule.filter ? '以下条件在同一条明细内判断' : '统计全部明细行'}
        </p>
        {!required && (
          <Button
            type="link"
            onClick={() => onChange({ ...rule, filter: rule.filter ? undefined : emptyFilter() })}
          >
            {rule.filter ? '取消行筛选' : '添加行筛选'}
          </Button>
        )}
      </div>
      {rule.filter && (
        <Group
          value={rule.filter}
          fields={selected?.fields ?? []}
          depth={depth + 1}
          onChange={(filter) => onChange({ ...rule, filter })}
        />
      )}
    </section>
  );
}
function RuleEditor({
  rule,
  fields,
  onChange,
}: {
  rule: Rule;
  fields: FieldChoice[];
  onChange: (rule: Rule) => void;
}) {
  const selected = fields.find((field) => field.value === rule.field);
  const type = selected?.type;
  const needsValue = rule.operator !== 'EMPTY' && rule.operator !== 'NOT_EMPTY';
  return (
    <div className="sm-wf-rule">
      <Select
        aria-label="左值字段"
        value={rule.field || undefined}
        placeholder="选择字段"
        showSearch={{ optionFilterProp: 'label' }}
        options={fields}
        onChange={(field) => onChange({ field, operator: 'EQ', value: '' })}
      />
      <Select
        aria-label="条件运算符"
        value={rule.operator}
        options={operatorChoices.filter(
          (item) => type === 'NUMBER' || !['GT', 'GE', 'LT', 'LE'].includes(item.value),
        )}
        onChange={(operator) => onChange({ field: rule.field, operator })}
      />
      {needsValue && (
        <>
          <Select
            aria-label="右值类型"
            value={rule.valueField !== undefined ? 'field' : 'value'}
            options={[
              { value: 'value', label: '常量' },
              { value: 'field', label: '字段' },
            ]}
            onChange={(kind) =>
              onChange({
                field: rule.field,
                operator: rule.operator,
                ...(kind === 'field' ? { valueField: '' } : { value: '' }),
              })
            }
          />
          {rule.valueField !== undefined ? (
            <Select
              aria-label="右值字段"
              value={rule.valueField || undefined}
              placeholder="选择字段"
              options={fields.filter((item) => item.type === type)}
              onChange={(valueField) => onChange({ ...rule, valueField })}
            />
          ) : (
            <ConditionValueInput
              usage="condition"
              field={selected}
              label="条件常量"
              value={rule.value}
              onChange={(value) => onChange({ ...rule, value })}
            />
          )}
        </>
      )}
    </div>
  );
}
function Group({
  value,
  fields,
  details = [],
  onChange,
  depth = 0,
}: {
  value: Condition;
  fields: FieldChoice[];
  details?: DetailChoice[];
  onChange: (group: Condition) => void;
  depth?: number;
}) {
  const replace = (index: number, next: Rule | Condition | DetailRule) =>
    onChange({
      ...value,
      rules: value.rules.map((rule, position) => (position === index ? next : rule)),
    });
  return (
    <section className="sm-wf-group">
      <div className="sm-wf-section">
        <Select
          aria-label="条件关系"
          value={value.logic}
          options={[
            { label: '满足全部条件（且）', value: 'AND' },
            { label: '满足任一条件（或）', value: 'OR' },
          ]}
          onChange={(logic) => onChange({ ...value, logic })}
        />
        <Button
          type="link"
          onClick={() =>
            onChange({ ...value, rules: [...value.rules, { field: '', operator: 'EQ' }] })
          }
        >
          增加条件
        </Button>
        <Button
          type="link"
          disabled={depth >= 3}
          onClick={() =>
            onChange({ ...value, rules: [...value.rules, { logic: 'AND', rules: [] }] })
          }
        >
          增加分组
        </Button>
        {details.length > 0 && (
          <Button
            type="link"
            onClick={() => {
              onChange({
                ...value,
                rules: [
                  ...(emptyPlaceholder(value) ? [] : value.rules),
                  { collection: details[0]!.value, aggregate: 'ANY', filter: emptyFilter() },
                ],
              });
            }}
          >
            增加明细条件
          </Button>
        )}
      </div>
      {value.rules.map((item, index) => (
        <div key={index} className="sm-wf-condition-row">
          {'rules' in item ? (
            <Group
              value={item}
              fields={fields}
              details={details}
              depth={depth + 1}
              onChange={(next) => replace(index, next)}
            />
          ) : 'collection' in item ? (
            <DetailRuleEditor
              rule={item}
              details={details}
              depth={depth}
              onChange={(next) => replace(index, next)}
            />
          ) : (
            <RuleEditor rule={item} fields={fields} onChange={(next) => replace(index, next)} />
          )}
          <Button
            danger
            type="link"
            onClick={() =>
              onChange({ ...value, rules: value.rules.filter((_, position) => position !== index) })
            }
          >
            移除
          </Button>
        </div>
      ))}
    </section>
  );
}
export default function ConditionEditor({
  id,
  snapshot,
  value,
  fields,
  details = [],
  onChange,
  disabled,
  label,
  onBranchChange,
}: Props) {
  const feedback = useOperationFeedback();
  const [draft, setDraft] = useState<{ condition: Condition; releaseOnCancel?: () => void }>();
  const [name, setName] = useState('');
  const preview = previewCondition(value, fields, details);
  const branch = Boolean(onBranchChange);
  function open() {
    if (disabled || draft) return;
    // 弹窗先于父表单产生输入。打开时就固定详情版本，取消只能释放本次临时捕获的快照。
    snapshot?.capture();
    setName(label ?? '');
    setDraft({
      condition: value ?? emptyFilter(),
      releaseOnCancel: snapshot?.editing ? undefined : snapshot?.release,
    });
  }
  function cancel() {
    draft?.releaseOnCancel?.();
    setDraft(undefined);
  }
  function commit() {
    if (!draft || disabled || snapshot?.changed) return;
    const condition = draft.condition.rules.length ? draft.condition : undefined;
    const error = conditionError(condition, fields, details);
    if (error) {
      feedback.warning(error);
      return;
    }
    if (condition === value && (!onBranchChange || name.trim() === (label ?? ''))) {
      cancel();
      return;
    }
    if (onBranchChange) {
      if (condition && !name.trim()) {
        feedback.warning('请填写显示在线上的文字');
        return;
      }
      onBranchChange(name.trim(), condition);
    } else {
      onChange?.(condition);
    }
    setDraft(undefined);
  }

  return (
    <>
      <Input
        id={id}
        aria-label={branch ? '条件规则' : '启动条件'}
        aria-haspopup="dialog"
        aria-expanded={Boolean(draft)}
        variant="underlined"
        className="sm-wf-condition-ref"
        readOnly
        disabled={disabled}
        value={value ? (branch && label?.trim() ? label : preview) : ''}
        title={preview}
        placeholder={branch && !disabled ? '请选择条件规则' : '无附加限制'}
        // 权限或详情刷新时保持输入框结构稳定，避免切换后缀导致焦点丢失。
        suffix={disabled ? <span hidden /> : <SearchOutlined onClick={open} />}
        onClick={open}
        onKeyDown={(event) => {
          if (event.key !== 'Enter' && event.key !== ' ') return;
          event.preventDefault();
          open();
        }}
      />
      {draft && !disabled && (
        <AppModal
          title={branch ? '连线流转条件' : '启动条件'}
          open
          bodyMode="fixed"
          width={details.length ? 980 : 860}
          onCancel={cancel}
          footer={
            <>
              <Button onClick={cancel}>取消</Button>
              <Button type="primary" onClick={commit} disabled={snapshot?.changed}>
                确定
              </Button>
            </>
          }
        >
          <Form
            variant="underlined"
            layout="vertical"
            className="sm-edit-form sm-wf-dialog sm-wf-condition-body"
            component="div"
          >
            {snapshot?.changed && (
              <Alert
                type="warning"
                showIcon
                title="原记录已发生变化，请保留当前输入，取消后重新核对条件。"
              />
            )}
            {branch && (
              <FormFieldGrid maxColumns={2}>
                <FormFieldCell>
                  <Form.Item
                    label="显示文字"
                    required={draft.condition.rules.length > 0}
                    className="sm-edit-field-content"
                  >
                    <Input
                      aria-label="显示文字"
                      value={name}
                      placeholder="输入连线上显示的名称"
                      onChange={(event) => setName(event.target.value)}
                    />
                  </Form.Item>
                </FormFieldCell>
              </FormFieldGrid>
            )}
            <div className="sm-wf-condition-scroll">
              <Group
                value={draft.condition}
                fields={fields}
                details={details}
                onChange={(condition) => setDraft({ ...draft, condition })}
              />
            </div>
            <div className="sm-wf-preview">
              <strong>条件预览</strong>
              <p>{previewCondition(draft.condition, fields, details)}</p>
            </div>
          </Form>
        </AppModal>
      )}
    </>
  );
}
