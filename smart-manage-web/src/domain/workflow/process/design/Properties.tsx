import type { ReactNode } from 'react';
import {
  Button,
  Checkbox,
  Collapse,
  Form,
  Input,
  InputNumber,
  Select,
  Tabs,
  type CollapseProps,
  type TabsProps,
} from 'antd';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import RefSelector from '@/domain/common/component/RefSelector';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import type { EditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { useRoleRefSelector } from '@/domain/sys/base/role/refSelector/useRoleRefSelector';
import BusinessServiceSelector from './BusinessServiceSelector';
import BusinessSelector from './BusinessSelector';
import ConditionEditor from './ConditionEditor';
import { MessageField, NodeMessages } from './NodeMessages';
import { VariableTable } from './VariableTable';
import { ScriptContent } from './ScriptContent';
import {
  serviceInputFields,
  serviceOutputs,
  assignedParticipantKeys,
  availableFields,
  availableDetails,
  edgeText,
  nodeNames,
  outputVariables,
  participantVariables,
  previewCondition,
  selectedService,
} from './model';
import type {
  ServiceInput,
  ServiceParameter,
  Business,
  BusinessService,
  Draft,
  FlowNode,
  FlowEdge,
  FlowModel,
} from './types';
import './properties.css';

interface Props {
  draft: Draft;
  snapshot?: EditSnapshot;
  businesses: Business[];
  selected?: string;
  lockedBusiness: boolean;
  disabled: boolean;
  onSelect: (id?: string) => void;
  onChange: (next: Draft) => void;
}

type Groups = NonNullable<CollapseProps['items']>;
type Sections = NonNullable<TabsProps['items']>;

function SectionsTabs({ items }: { items: Sections }) {
  return (
    <Tabs
      className="sm-wf-property-tabs"
      classNames={{ header: 'sm-wf-property-nav', body: 'sm-wf-property-scroll' }}
      tabBarGutter={14}
      items={items}
    />
  );
}

function PropertyGroups({ items }: { items: Groups }) {
  return (
    <Collapse
      ghost
      className="sm-wf-property-groups"
      classNames={{ header: 'sm-wf-property-header', body: 'sm-wf-property-body' }}
      defaultActiveKey={items.map((item) => String(item.key))}
      items={items}
    />
  );
}

function Fields({ children, disabled }: { children: ReactNode; disabled: boolean }) {
  return (
    <Form
      component="div"
      layout="vertical"
      variant="underlined"
      className={disabled ? 'sm-edit-form sm-edit-form--view' : 'sm-edit-form'}
      disabled={disabled}
    >
      <FormFieldGrid>{children}</FormFieldGrid>
    </Form>
  );
}

function Field({
  label,
  children,
  required,
  tooltip,
}: {
  label?: string;
  children: ReactNode;
  required?: boolean;
  tooltip?: string;
}) {
  return (
    <FormFieldCell>
      <Form.Item
        className="sm-edit-field-content"
        label={label}
        required={required}
        tooltip={tooltip}
      >
        {children}
      </Form.Item>
    </FormFieldCell>
  );
}

const approvalModes = [
  { label: '首人决定', value: 'FIRST', description: '首先提交的意见决定通过或驳回。' },
  { label: '任一同意', value: 'ANY', description: '任一人同意即通过，全部驳回才失败。' },
  { label: '全员同意', value: 'ALL', description: '全员同意才通过，任一人驳回即结束。' },
  { label: '按比例通过', value: 'RATIO', description: '按比例计算所需同意人数，向上取整。' },
];

const none: string[] = [];
function Participants({
  node,
  update,
  model,
  disabled,
}: {
  node: FlowNode;
  update: (next: Partial<FlowNode>) => void;
  model: FlowModel;
  disabled: boolean;
}) {
  const users = useUserRefSelector({ multiple: true, title: '选择人员' });
  const roles = useRoleRefSelector({ excludedIds: none });
  function options(ids: string[] | undefined) {
    return (ids ?? []).map((id) => ({ id, name: node.displayNames?.[id] ?? id, number: '' }));
  }
  function savePeople(
    field: 'userIds' | 'roleIds',
    records: Record<string, unknown>[] | Record<string, unknown> | null,
  ) {
    const entries = Array.isArray(records) ? records : [];
    const names = Object.fromEntries(
      entries.map((person) => [String(person.id), String(person.name)]),
    );
    const allIds = [
      ...entries.map((person) => String(person.id)),
      ...((field === 'userIds' ? node.roleIds : node.userIds) ?? []),
    ];
    const merged = { ...node.displayNames, ...names };
    update({
      [field]: entries.map((person) => String(person.id)),
      displayNames: Object.fromEntries(allIds.map((id) => [id, merged[id] ?? id])),
    });
  }

  return (
    <Fields disabled={disabled}>
      <Field>
        <Checkbox
          checked={Boolean(node.leaders)}
          onChange={(event) => update({ leaders: event.target.checked })}
        >
          单据组织负责人
        </Checkbox>
      </Field>
      <Field label="指定人员">
        <RefSelector
          {...users}
          disabled={disabled}
          value={options(node.userIds)}
          placeholder="选择一名或多名人员"
          onChange={(records) => savePeople('userIds', records)}
        />
      </Field>
      <Field label="角色成员">
        <RefSelector
          {...roles}
          disabled={disabled}
          value={options(node.roleIds)}
          placeholder="按角色选择"
          onChange={(records) => savePeople('roleIds', records)}
        />
      </Field>
      <Field
        label="人员变量"
        tooltip="请选择无单据来源、无人工或业务服务写入的文本变量。可设默认值或由脚本写入，多名用户标识以英文逗号分隔。"
      >
        <Select
          aria-label="人员变量"
          allowClear
          placeholder="选择人员变量"
          value={node.participantVariable}
          options={participantVariables(model).map((item) => ({
            value: item.key,
            label: item.name || item.key,
          }))}
          onChange={(participantVariable) => update({ participantVariable })}
        />
      </Field>
      {node.type === 'message' && <p className="sm-wf-hint">不配置接收人时，通知申请人。</p>}
    </Fields>
  );
}

interface NodeProps {
  node: FlowNode;
  update: (next: Partial<FlowNode>) => void;
  model: FlowModel;
  business?: Business;
  disabled: boolean;
  onSelect: Props['onSelect'];
}

function VotePolicy({ node, disabled, update }: Pick<NodeProps, 'node' | 'disabled' | 'update'>) {
  const current = node.mode ?? 'FIRST';
  return (
    <Fields disabled={disabled}>
      <Field
        label="审批方式"
        tooltip={approvalModes.find((mode) => mode.value === current)?.description}
      >
        <Select
          aria-label="审批方式"
          value={current}
          options={approvalModes}
          onChange={(mode) =>
            update({
              mode,
              numerator: mode === 'RATIO' ? 2 : undefined,
              denominator: mode === 'RATIO' ? 3 : undefined,
            })
          }
        />
      </Field>
      {current === 'RATIO' && (
        <>
          <Field label="通过比例分子" required>
            <InputNumber
              aria-label="通过比例分子"
              className="sm-edit-control-full"
              value={node.numerator}
              min={1}
              precision={0}
              onChange={(value) => update({ numerator: value ?? undefined })}
            />
          </Field>
          <Field label="通过比例分母" required>
            <InputNumber
              aria-label="通过比例分母"
              className="sm-edit-control-full"
              value={node.denominator}
              min={1}
              precision={0}
              onChange={(value) => update({ denominator: value ?? undefined })}
            />
          </Field>
        </>
      )}
    </Fields>
  );
}

function Branches({
  node,
  model,
  business,
  onSelect,
}: Pick<NodeProps, 'node' | 'model' | 'business' | 'onSelect'>) {
  const outgoing = model.edges
    .filter((edge) => edge.source === node.id)
    .sort(
      (first, second) =>
        Number(first.isDefault) - Number(second.isDefault) || second.priority - first.priority,
    );
  if (!outgoing.length) return <p className="sm-wf-hint">尚未连接后续节点</p>;
  const fields = availableFields(business, model);
  const details = availableDetails(business);
  return (
    <div className="sm-wf-branches">
      {outgoing.map((edge) => {
        const target = model.nodes.find((item) => item.id === edge.target);
        return (
          <Button
            key={edge.id}
            type="link"
            disabled={false}
            onClick={() => onSelect(edge.id)}
            title={previewCondition(edge.condition, fields, details)}
          >
            {edge.isDefault ? '缺省' : '优先级 ' + edge.priority} · {edgeText(edge) || '未命名'} →{' '}
            {target?.name ?? edge.target}
          </Button>
        );
      })}
    </div>
  );
}

function ServiceParameters({
  node,
  model,
  business,
  service,
  disabled,
  update,
}: Pick<NodeProps, 'node' | 'model' | 'business' | 'disabled' | 'update'> & {
  service: BusinessService;
}) {
  const groups: Groups = [];
  const inputOptions = (parameter: ServiceParameter) =>
    serviceInputFields(model, node, parameter.type, business).map(({ value, label }) => ({
      value,
      label: label.endsWith(' · ' + value) ? label : label + ' · ' + value,
    }));
  const label = (parameter: ServiceParameter) =>
    parameter.name + (parameter.type === 'NUMBER' ? '（数值）' : '（文本）');
  function bind(key: string, input: ServiceInput) {
    update({ service: service.key, serviceInputs: { ...node.serviceInputs, [key]: input } });
  }
  if (service.inputs.length) {
    groups.push({
      key: 'inputs',
      label: '输入参数',
      children: (
        <Fields disabled={disabled}>
          {service.inputs.map((parameter) => {
            const binding = node.serviceInputs?.[parameter.key] ?? { value: '' };
            const variable = 'variable' in binding;
            return (
              <Field
                key={parameter.key}
                label={label(parameter)}
                required={parameter.required}
                tooltip={parameter.key}
              >
                <div className="sm-wf-service-input">
                  <Select
                    aria-label={parameter.name + '取值方式'}
                    value={variable ? 'variable' : 'value'}
                    options={[
                      { value: 'value', label: '固定值' },
                      { value: 'variable', label: '字段/变量' },
                    ]}
                    onChange={(kind) =>
                      bind(parameter.key, kind === 'variable' ? { variable: '' } : { value: '' })
                    }
                  />
                  {variable ? (
                    <Select
                      aria-label={parameter.name + '绑定变量'}
                      allowClear
                      showSearch={{ optionFilterProp: 'label' }}
                      placeholder="选择单据字段或流程变量"
                      value={binding.variable || undefined}
                      options={inputOptions(parameter)}
                      onChange={(key) => bind(parameter.key, { variable: key ?? '' })}
                    />
                  ) : (
                    <Input
                      aria-label={parameter.name + '固定值'}
                      placeholder={parameter.type === 'NUMBER' ? '输入数值' : '输入文本'}
                      value={binding.value}
                      onChange={(event) => bind(parameter.key, { value: event.target.value })}
                    />
                  )}
                </div>
              </Field>
            );
          })}
        </Fields>
      ),
    });
  }
  if (service.output) {
    const parameter = service.output;
    groups.push({
      key: 'output',
      label: '输出参数',
      children: (
        <Fields disabled={disabled}>
          <Field label={label(parameter)} required tooltip={parameter.key}>
            <Select
              aria-label={parameter.name + '接收变量'}
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              placeholder="选择接收返回值的流程变量"
              value={node.serviceOutput}
              options={serviceOutputs(model, node, parameter.type).map((item) => ({
                value: item.key,
                label: item.name ? item.name + ' · ' + item.key : item.key,
              }))}
              onChange={(serviceOutput) => update({ service: service.key, serviceOutput })}
            />
          </Field>
        </Fields>
      ),
    });
  }
  return groups.length ? <PropertyGroups items={groups} /> : null;
}

function NodeProperties(props: NodeProps) {
  const { node, model, business, update, disabled } = props;
  const administrator = useUserStore(selectIsAdministrator);
  const service = selectedService(business, node.service);
  const waiting = node.type === 'approval' || node.type === 'manual';
  const information: Groups = [
    {
      key: 'identity',
      label: '基本信息',
      children: (
        <Fields disabled={disabled}>
          <Field label="节点名称" required>
            <Input
              aria-label="节点名称"
              value={node.name}
              maxLength={64}
              onChange={(event) => update({ name: event.target.value })}
            />
          </Field>
          <Field label="节点类型">
            <span className="sm-edit-readonly">{nodeNames[node.type]}</span>
          </Field>
        </Fields>
      ),
    },
  ];
  if (node.type === 'script') {
    information.push({ key: 'script', label: '脚本内容', children: <ScriptContent {...props} /> });
  }
  if (node.type === 'message') {
    information.push({
      key: 'message',
      label: '消息内容',
      children: (
        <Fields disabled={disabled}>
          <MessageField field="message" label="消息正文" {...props} />
        </Fields>
      ),
    });
  }
  if (node.type === 'script' || node.type === 'manual' || node.type === 'service') {
    information.push({
      key: 'result',
      label: '处理结果',
      children: (
        <Fields disabled={disabled}>
          {node.type !== 'service' && (
            <Field label={node.type === 'script' && node.service ? '脚本输出变量' : '输出变量'}>
              <Select
                aria-label="输出变量"
                allowClear
                placeholder="选择已声明的变量"
                value={node.output}
                options={outputVariables(model, node).map((item) => ({
                  value: item.key,
                  label: item.name || item.key,
                }))}
                onChange={(output) => update({ output })}
              />
            </Field>
          )}
          {node.type !== 'manual' && (
            <Field
              label={service?.revision ? '业务服务 · V' + service.revision : '业务服务'}
              required={node.type === 'service'}
            >
              <BusinessServiceSelector
                business={business}
                value={node.service}
                disabled={disabled || !administrator}
                onChange={(key) => {
                  if (key !== node.service)
                    update({ service: key, serviceInputs: undefined, serviceOutput: undefined });
                }}
              />
            </Field>
          )}
        </Fields>
      ),
    });
  }
  const sections: Sections = [
    {
      key: 'node',
      label: '节点信息',
      children: (
        <>
          <PropertyGroups items={information} />
          {service && (
            <ServiceParameters
              key={service.key}
              {...props}
              service={service}
              disabled={disabled || !administrator}
            />
          )}
        </>
      ),
    },
  ];
  if (waiting || node.type === 'message') {
    const title =
      node.type === 'message' ? '接收人' : node.type === 'approval' ? '审批人' : '办理人';
    sections.push({
      key: 'participants',
      label: '参与人',
      children: (
        <PropertyGroups
          items={[{ key: 'users', label: title, children: <Participants {...props} /> }]}
        />
      ),
    });
  }
  if (node.type !== 'end') {
    const controls: Groups = [];
    if (node.type === 'approval') {
      controls.push({ key: 'approval', label: '多人审批', children: <VotePolicy {...props} /> });
    }
    controls.push({ key: 'routes', label: '分支走向', children: <Branches {...props} /> });
    sections.push({
      key: 'control',
      label: '节点控制',
      children: <PropertyGroups items={controls} />,
    });
  }
  if (waiting) {
    sections.push({
      key: 'messages',
      label: '消息通知',
      children: (
        <PropertyGroups
          items={[{ key: 'notices', label: '通知申请人', children: <NodeMessages {...props} /> }]}
        />
      ),
    });
  }
  return <SectionsTabs items={sections} />;
}

function EdgeProperties({
  model,
  edge,
  snapshot,
  disabled,
  business,
  update,
}: {
  model: FlowModel;
  edge: FlowEdge;
  snapshot?: EditSnapshot;
  disabled: boolean;
  business?: Business;
  update: (patch: Partial<FlowEdge>) => void;
}) {
  const items: Groups = [
    {
      key: 'basic',
      label: '基本信息',
      children: (
        <Fields disabled={disabled}>
          <Field label="显示文字">
            <Input
              aria-label="显示文字"
              value={edge.label}
              placeholder="可选，显示在线上"
              onChange={(event) => update({ label: event.target.value })}
            />
          </Field>
          {!edge.isDefault && (
            <Field label="条件规则">
              <ConditionEditor
                snapshot={snapshot}
                fields={availableFields(business, model)}
                details={availableDetails(business)}
                disabled={disabled}
                value={edge.condition}
                label={edgeText(edge)}
                onBranchChange={(label, condition) => update({ label, condition })}
              />
            </Field>
          )}
          <Field>
            <Checkbox
              checked={edge.isDefault}
              onChange={(event) =>
                update({ isDefault: event.target.checked, condition: undefined })
              }
            >
              缺省线
            </Checkbox>
          </Field>
          {edge.isDefault ? (
            <p className="sm-wf-hint">仅在同一来源的其他条件均不成立时使用。</p>
          ) : (
            <Field label="优先级" tooltip="数值越大，判断顺序越靠前。">
              <InputNumber
                aria-label="优先级"
                className="sm-edit-control-full"
                precision={0}
                value={edge.priority}
                onChange={(value) => update({ priority: value ?? 0 })}
              />
            </Field>
          )}
        </Fields>
      ),
    },
    {
      key: 'connection',
      label: '连接节点',
      children: (
        <Fields disabled={disabled}>
          <Field label="来源节点">
            <Select
              aria-label="来源节点"
              value={edge.source}
              options={model.nodes
                .filter((item) => item.type !== 'end' && item.id !== edge.target)
                .map((item) => ({ value: item.id, label: item.name }))}
              onChange={(source) => update({ source, sourcePort: undefined, vertices: [] })}
            />
          </Field>
          <Field label="目标节点">
            <Select
              aria-label="目标节点"
              value={edge.target}
              options={model.nodes
                .filter((item) => item.type !== 'start' && item.id !== edge.source)
                .map((item) => ({ value: item.id, label: item.name }))}
              onChange={(target) => update({ target, targetPort: undefined, vertices: [] })}
            />
          </Field>
        </Fields>
      ),
    },
  ];
  return (
    <SectionsTabs
      items={[{ key: 'edge', label: '连线信息', children: <PropertyGroups items={items} /> }]}
    />
  );
}

export function Properties({
  draft,
  snapshot,
  businesses,
  selected,
  lockedBusiness,
  onSelect,
  onChange,
  disabled,
}: Props) {
  const model = draft.model;
  const node = model.nodes.find((item) => item.id === selected);
  const edge = model.edges.find((item) => item.id === selected);
  const business = businesses.find((item) => item.key === draft.businessType);
  if (node) {
    return (
      <NodeProperties
        node={node}
        business={business}
        model={model}
        onSelect={onSelect}
        disabled={disabled}
        update={(patch) =>
          onChange({
            ...draft,
            model: {
              ...model,
              nodes: model.nodes.map((item) => (item === node ? { ...item, ...patch } : item)),
              // 人员标识不能进入通知正文。保留原模板，校验时提示设计人员处理引用。
              variables: patch.participantVariable
                ? model.variables?.map((item) =>
                    item.key === patch.participantVariable && item.allowNotice
                      ? { ...item, allowNotice: undefined }
                      : item,
                  )
                : model.variables,
            },
          })
        }
      />
    );
  }
  if (edge) {
    return (
      <EdgeProperties
        edge={edge}
        snapshot={snapshot}
        business={business}
        model={model}
        disabled={disabled}
        update={(patch) =>
          onChange({
            ...draft,
            model: {
              ...model,
              edges: model.edges.map((item) => (item === edge ? { ...item, ...patch } : item)),
            },
          })
        }
      />
    );
  }
  const basic = (
    <Fields disabled={disabled}>
      <Field label="流程编码" required>
        <Input
          aria-label="流程编码"
          maxLength={80}
          disabled={lockedBusiness || disabled}
          value={draft.code}
          onChange={(event) => onChange({ ...draft, code: event.target.value })}
        />
      </Field>
      <Field label="流程名称" required>
        <Input
          aria-label="流程名称"
          maxLength={120}
          value={draft.name}
          onChange={(event) => onChange({ ...draft, name: event.target.value })}
        />
      </Field>
      <Field label={business?.revision ? '业务单据 · V' + business.revision : '业务单据'} required>
        <BusinessSelector
          businesses={businesses}
          value={draft.businessType}
          disabled={lockedBusiness || disabled}
          onChange={(businessType) => onChange({ ...draft, businessType })}
        />
      </Field>
    </Fields>
  );
  return (
    <SectionsTabs
      items={[
        {
          key: 'flow',
          label: '流程信息',
          children: (
            <PropertyGroups items={[{ key: 'basic', label: '基本信息', children: basic }]} />
          ),
        },
        {
          key: 'variables',
          label: '流程变量',
          children: (
            <VariableTable
              variables={model.variables ?? []}
              participantKeys={assignedParticipantKeys(model)}
              business={business}
              disabled={disabled}
              onChange={(variables) => onChange({ ...draft, model: { ...model, variables } })}
            />
          ),
        },
      ]}
    />
  );
}
