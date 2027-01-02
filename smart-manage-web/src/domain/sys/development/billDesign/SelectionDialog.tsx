import { useState } from 'react';
import { Alert, Button, Checkbox, Flex, Input, Select, Switch } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { BillObjectDetail } from '../billObject/types';
import { businessPlan } from '../billRuntime/businessRules';
import type {
  ReferenceBranch,
  ReferenceGroup,
  ReferenceSelection,
  ReferenceTerm,
} from '../billRuntime/fieldTypes';
import { billStatusOptions } from '../billRuntime/listModel';
import type { BillDefinition, BillField } from '../billRuntime/types';
import FieldSelector from './FieldSelector';
import { RuleValue } from './RuleValue';
import { emptyComparison } from './ruleOptions';
import {
  maxDepth,
  maxBranches,
  selectionIssue,
  selectionScope,
  listSelectionIssue,
  termOptions,
} from './selectionModel';
import './referenceSettings.css';

type Scope = ReturnType<typeof selectionScope> & { detail?: BillObjectDetail };
const blank = (): ReferenceGroup => ({ match: 'ALL', conditions: [] });
function choiceOptions({ detail, properties }: Scope) {
  return properties.map((item) => ({
    value: item.id,
    label: item.name,
    path: detail?.fields.find((source) => 'field:' + source.id === item.id)?.key ?? item.id,
  }));
}

function Condition({
  scope,
  prerequisite,
  term,
  update,
  remove,
}: {
  scope: Scope;
  prerequisite: boolean;
  term: ReferenceTerm;
  update: (term: ReferenceTerm) => void;
  remove: () => void;
}) {
  const { attribute, operator } = term;
  const { origin, reference, sources, comparisons } = termOptions(scope, prerequisite, term);
  const usingField = term.fieldId != null || !!reference;
  const status = attribute === 'billStatus' && scope.detail?.definitionSource === 'METADATA';
  const options = prerequisite
    ? (origin as BillField | undefined)?.options
    : status
      ? billStatusOptions(scope.detail!.operations.includes('WORKFLOW'))
      : scope.detail?.fields.find((source) => 'field:' + source.id === attribute)?.options;
  const literal: BillField = {
    id: attribute,
    key: attribute,
    name: origin?.name ?? '',
    type: options?.length
      ? 'ENUM'
      : origin?.type === 'ENUM'
        ? 'TEXT'
        : (origin?.type as BillField['type']),
    options,
  };
  return (
    <div className="sm-bd-condition-line">
      <FieldSelector
        aria-label={prerequisite ? '判断字段' : '目标属性'}
        placeholder={prerequisite ? '选择本单字段' : '选择属性'}
        value={attribute}
        options={prerequisite ? scope.columns : choiceOptions(scope)}
        onChange={(next) =>
          update({ attribute: next, operator: prerequisite ? 'NOT_EMPTY' : 'EQ' })
        }
      />
      <FieldSelector
        aria-label="比较方式"
        value={operator}
        options={comparisons}
        onChange={(next) => update({ attribute, operator: next as ReferenceTerm['operator'] })}
      />
      {emptyComparison(operator) || !origin ? (
        <>
          <span />
          <span />
        </>
      ) : (
        <>
          <Select
            aria-label="取值来源"
            value={usingField ? 'field' : 'value'}
            disabled={!!reference}
            options={[
              { value: 'value', label: '固定值' },
              { value: 'field', label: '字段或属性' },
            ]}
            onChange={(next) =>
              update({ attribute, operator, fieldId: next === 'field' ? '' : undefined })
            }
          />
          {usingField ? (
            <FieldSelector
              aria-label="取值字段"
              placeholder="选择单头或同行字段"
              notFoundContent="没有类型匹配的字段"
              value={term.property ? term.fieldId + '/' + term.property : term.fieldId}
              options={sources}
              onChange={(key) => {
                const source = sources.find((item) => item.value === key);
                if (source)
                  update({
                    attribute,
                    operator,
                    fieldId: source.fieldId,
                    property: source.property,
                  });
              }}
            />
          ) : (
            <RuleValue
              field={literal}
              value={term.value}
              onChange={(next) =>
                update({ attribute, operator, value: next == null ? null : String(next) })
              }
            />
          )}
        </>
      )}
      <Button type="link" danger onClick={remove}>
        移除
      </Button>
    </div>
  );
}

function Group({
  scope,
  group,
  title,
  depth = 1,
  prerequisite = false,
  update,
  remove,
}: {
  scope: Scope;
  group: ReferenceGroup;
  title: string;
  depth?: number;
  prerequisite?: boolean;
  update: (group: ReferenceGroup) => void;
  remove?: () => void;
}) {
  const groups = group.groups ?? [];
  return (
    <section className="sm-bd-condition-group" aria-label={title}>
      <Flex align="center" gap={8}>
        <span className="sm-bd-group-title">{title}</span>
        <Select
          aria-label={title + '匹配方式'}
          value={group.match}
          options={[
            { value: 'ALL', label: '全部满足' },
            { value: 'ANY', label: '任一满足' },
          ]}
          onChange={(match) => update({ ...group, match })}
        />
        <Button
          type="link"
          onClick={() =>
            update({
              ...group,
              conditions: [
                ...group.conditions,
                { attribute: '', operator: prerequisite ? 'NOT_EMPTY' : 'EQ' },
              ],
            })
          }
        >
          添加条件
        </Button>
        <Button
          type="link"
          disabled={depth >= maxDepth}
          onClick={() => update({ ...group, groups: [...groups, blank()] })}
        >
          添加分组
        </Button>
        {remove && (
          <Button type="link" danger onClick={remove}>
            移除分组
          </Button>
        )}
      </Flex>
      {group.conditions.length > 0 && (
        <div className="sm-bd-condition-line sm-bd-condition-heading">
          <span>{prerequisite ? '判断字段' : '目标属性'}</span>
          <span>比较方式</span>
          <span>取值来源</span>
          <span>值</span>
        </div>
      )}
      {group.conditions.map((term, index) => (
        <Condition
          key={index}
          scope={scope}
          prerequisite={prerequisite}
          term={term}
          update={(next) =>
            update({
              ...group,
              conditions: group.conditions.map((item, position) =>
                position === index ? next : item,
              ),
            })
          }
          remove={() =>
            update({
              ...group,
              conditions: group.conditions.filter((_, position) => position !== index),
            })
          }
        />
      ))}
      {groups.map((child, index) => (
        <Group
          key={index}
          scope={scope}
          title={'分组 ' + (index + 1)}
          prerequisite={prerequisite}
          depth={depth + 1}
          group={child}
          update={(next) =>
            update({
              ...group,
              groups: groups.map((item, position) => (position === index ? next : item)),
            })
          }
          remove={() =>
            update({ ...group, groups: groups.filter((_, position) => position !== index) })
          }
        />
      ))}
    </section>
  );
}
function filled(group?: ReferenceGroup | null) {
  return group && (group.conditions.length || group.groups?.length) ? group : undefined;
}

export default function SelectionDialog({
  definition,
  field,
  detail,
  onCancel,
  onSave,
}: {
  definition: BillDefinition;
  field: BillField;
  detail?: BillObjectDetail;
  onCancel: () => void;
  onSave: (selection?: ReferenceSelection) => void;
}) {
  const old = field.rules?.filter;
  const [model, setModel] = useState<ReferenceSelection>(
    () => field.rules?.selection ?? (old ? { base: { match: 'ALL', conditions: [old] } } : {}),
  );
  const [index, setIndex] = useState(-1);
  const scope = { ...selectionScope(definition, field), detail };
  const branches = model.branches ?? [];
  const active = branches[index];
  const listIssue = listSelectionIssue(definition, field, model);
  const feedback = useOperationFeedback();
  function change(patch: Partial<ReferenceSelection>) {
    setModel({ ...model, ...patch });
  }
  function update(patch: Partial<ReferenceBranch>) {
    change({
      branches: branches.map((branch, position) =>
        position === index ? { ...branch, ...patch } : branch,
      ),
    });
  }
  function move(direction: number) {
    const next = branches.slice();
    const [removed] = next.splice(index, 1);
    next.splice(index + direction, 0, removed!);
    change({ branches: next });
    setIndex(index + direction);
  }
  function confirm() {
    const base = filled(model.base);
    if (!base && !branches.length) {
      onSave();
      return;
    }
    const selection: ReferenceSelection = {
      base,
      applyToList: model.applyToList || undefined,
      branches: branches.length
        ? branches.map((branch) => ({
            ...branch,
            name: branch.name.trim(),
            thenGroup: filled(branch.thenGroup),
            elseGroup: filled(branch.elseGroup),
          }))
        : undefined,
    };
    const issue = selectionIssue(definition, field, selection);
    if (issue) return feedback.warning(issue);
    const error = businessPlan({
      ...definition,
      entities: definition.entities.map((entity) => ({
        ...entity,
        fields: entity.fields.map((item) =>
          item.id === field.id
            ? { ...item, rules: { ...item.rules, selection, filter: undefined } }
            : item,
        ),
      })),
    }).error;
    if (error) return feedback.warning(error);
    onSave(selection);
  }
  return (
    <AppModal
      open
      bodyMode="fixed"
      title={'候选过滤 · ' + field.name}
      width={1060}
      onCancel={onCancel}
      footer={
        <>
          <Button onClick={onCancel}>取消</Button>
          <Button type="primary" onClick={confirm}>
            确定
          </Button>
        </>
      }
    >
      <div className="sm-app-modal-content sm-bd-reference-editor">
        <div className="sm-bd-reference-sidebar">
          <Flex vertical gap={6}>
            <Button
              type="link"
              disabled={branches.length >= maxBranches}
              onClick={() => {
                change({
                  branches: [
                    ...branches,
                    { name: '条件规则 ' + (branches.length + 1), enabled: true, when: blank() },
                  ],
                });
                setIndex(branches.length);
              }}
            >
              新增规则
            </Button>
            <Button type={index === -1 ? 'primary' : 'text'} onClick={() => setIndex(-1)}>
              基本条件
            </Button>
            {branches.map((branch, position) => (
              <Button
                key={position}
                type={index === position ? 'primary' : 'text'}
                onClick={() => setIndex(position)}
              >
                <span className="sm-bd-branch-name" title={branch.name}>
                  {position + 1}. {!branch.enabled && '（停用）'}
                  {branch.name || '未命名规则'}
                </span>
              </Button>
            ))}
          </Flex>
        </div>
        <div className="sm-bd-reference-main" key={index}>
          {old && (
            <Alert
              type="info"
              title="原条件按文本比较。确定后改为按属性类型比较，请核对比较方式和取值。"
            />
          )}
          {!active ? (
            <>
              <Group
                group={model.base ?? blank()}
                scope={scope}
                title="基本条件"
                update={(base) => change({ base })}
              />
              <Checkbox
                disabled={!model.applyToList && !!listIssue}
                checked={!!model.applyToList}
                onChange={(event) => change({ applyToList: event.target.checked })}
              >
                同步到列表选择框
              </Checkbox>
              <div className="sm-bd-note">
                {listIssue ??
                  '同步后，来源字段需在列表条件中有唯一确定的值。仅限制候选范围，不改变历史单据的查询结果。'}
              </div>
            </>
          ) : (
            <>
              <Flex align="center" gap={8} className="sm-bd-branch-actions">
                <Input
                  aria-label="规则说明"
                  maxLength={100}
                  placeholder="填写规则说明"
                  value={active.name}
                  onChange={(event) => update({ name: event.target.value })}
                />
                <span>启用</span>
                <Switch
                  aria-label="启用规则"
                  checked={active.enabled}
                  onChange={(enabled) => update({ enabled })}
                />
                <Button type="link" disabled={!index} onClick={() => move(-1)}>
                  上移
                </Button>
                <Button
                  type="link"
                  disabled={index === branches.length - 1}
                  onClick={() => move(1)}
                >
                  下移
                </Button>
                <Button
                  type="link"
                  danger
                  onClick={() => {
                    change({ branches: branches.filter((_, position) => position !== index) });
                    setIndex(index - 1);
                  }}
                >
                  移除规则
                </Button>
              </Flex>
              <Group
                title="前提条件"
                scope={scope}
                group={active.when}
                prerequisite
                update={(when) => update({ when })}
              />
              <Group
                title="成立时"
                scope={scope}
                group={active.thenGroup ?? blank()}
                update={(thenGroup) => update({ thenGroup })}
              />
              <Group
                title="不成立时"
                scope={scope}
                group={active.elseGroup ?? blank()}
                update={(elseGroup) => update({ elseGroup })}
              />
              <div className="sm-bd-note">
                每条启用规则独立判断。各规则选中的分支与基本条件同时生效，空分支不追加限制。
              </div>
            </>
          )}
        </div>
      </div>
    </AppModal>
  );
}
