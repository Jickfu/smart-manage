import { Alert, Descriptions, Flex, Table, Tabs, Tag, Typography } from 'antd';
import type { DesignCatalog } from '../billDesign/types';
import { readableDefinition } from '../billDesign/transfer';
import { fieldTypes } from '../billRuntime/fieldTypes';
import { masterScopes, structures } from '../billRuntime/masterLabels';
import type { BillDefinition, BillField } from '../billRuntime/types';
import { Preparation } from '../delivery/Preparation';
import { ConflictDetails, type ConflictControls } from './ConflictDetails';
import { ResourceChanges } from '../delivery/ResourceChanges';
import { stepNames } from '../delivery/evolution';
import { DirectoryChanges } from './DirectoryDetails';
import { InstallationActions } from './InstallationActions';
import type { Installed, Plan, Run, Step } from './types';

const statuses = {
  SUCCESS: { label: '成功', color: 'success', alert: 'success' },
  UNCHANGED: { label: '无变化', color: 'default', alert: 'info' },
  FAILED: { label: '失败', color: 'error', alert: 'error' },
} as const;
const actions = {
  CREATE: { label: '新增', color: 'success' },
  UPDATE: { label: '升级', color: 'processing' },
  KEEP: { label: '沿用', color: 'default' },
  REVIEW: { label: '待核准', color: 'warning' },
};

export function RunStatus({ status }: { status: Run['status'] }) {
  return <Tag color={statuses[status].color}>{statuses[status].label}</Tag>;
}

function localVersion(item: Step) {
  const previous = item.previousVersion ? 'V' + item.previousVersion : '无';
  if (item.action === 'REVIEW') return previous + ' → 待核准';
  const target = 'V' + item.version;
  return item.action === 'UPDATE' ? previous + ' → ' + target : target;
}

function MemberChanges({ items, executed = false }: { items: Step[]; executed?: boolean }) {
  return (
    <ResourceChanges<Step>
      kept={(item) => item.action === 'KEEP'}
      items={items}
      executed={executed}
      columns={[
        {
          title: executed ? '执行操作' : '计划操作',
          dataIndex: 'action',
          width: 94,
          render: (_value, item) => (
            <Tag color={actions[item.action].color}>{actions[item.action].label}</Tag>
          ),
        },
        {
          title: '来源版本',
          dataIndex: 'sourceVersion',
          width: 98,
          render: (version) => '来源 V' + version,
        },
        {
          title: '本地版本',
          dataIndex: 'version',
          width: 144,
          render: (_value, item) => '本地 ' + localVersion(item),
        },
      ]}
    />
  );
}

function countLabels(labels: string[]) {
  const counts = new Map<string, number>();
  for (const label of labels) counts.set(label, (counts.get(label) ?? 0) + 1);
  return Array.from(counts, ([label, count]) => count + ' 项' + label).join('、');
}

function directorySummary({ directory, issues }: Plan) {
  if (!directory) return issues.length ? '未生成目录计划' : '不随包交付';
  if (!directory.create)
    return countLabels(directory.changes.map((change) => change.decision)) || '目录无变化';
  return directory.activate ? '新建并上线' : '新建，暂不上线';
}

function impactSummary(plan: Plan) {
  const resources = countLabels(plan.items.map((item) => actions[item.action].label));
  // 按变更步骤计数，避免多次回填同一条数据时重复统计业务记录。
  const database = countLabels(
    plan.items.flatMap((item) => (item.evolution?.steps ?? []).map((step) => stepNames[step.kind])),
  );
  const flows = plan.items.filter((item) => item.kind === 'FLOW');
  const approval = [];
  if (flows.length) {
    const action = plan.previous === plan.release ? '同版不切换审批' : '核准后在安装时切换审批';
    approval.push(flows.length + ' 个流程', action);
  }
  if (plan.impacts.length) approval.push(plan.impacts.length + ' 项影响说明');
  const method = flows.length || plan.readOnly ? '映射与核准后安装' : '直接安装';
  return [
    { key: 'changes', label: '资源计划', children: resources || '未生成计划' },
    {
      key: 'method',
      label: '安装方式',
      children: plan.previous === plan.release ? '同版核对' : method,
    },
    {
      key: 'directory',
      label: '应用目录',
      children: directorySummary(plan),
    },
    ...(database ? [{ key: 'database', label: '结构与数据', span: 3, children: database }] : []),
    ...(approval.length
      ? [{ key: 'flows', label: '审批影响', span: 3, children: approval.join('，') }]
      : []),
  ];
}

function PackageDescription({ data }: { data: Plan | Installed | Run }) {
  const previous = 'planId' in data ? (data.previous ?? '未安装') + ' → ' : '';
  return (
    <Descriptions
      size="small"
      column={3}
      items={[
        { key: 'name', label: '方案名称', children: data.name },
        { key: 'number', label: '方案编码', children: data.number },
        { key: 'application', label: '所属应用', children: data.application },
        { key: 'release', label: '方案版本', children: previous + data.release },
        {
          key: 'digest',
          label: '内容摘要',
          span: 2,
          children: <Typography.Text copyable>{data.digest}</Typography.Text>,
        },
        ...('planId' in data
          ? [
              ...impactSummary(data),
              {
                key: 'lineage',
                label: '来源标识',
                span: 3,
                children: <Typography.Text copyable>{data.lineage}</Typography.Text>,
              },
              {
                key: 'description',
                label: '发布说明',
                span: 3,
                children: data.description || '—',
              },
            ]
          : []),
        ...('requestId' in data
          ? [
              {
                key: 'requestId',
                label: '请求号',
                span: 3,
                children: <Typography.Text copyable>{data.requestId}</Typography.Text>,
              },
            ]
          : []),
      ]}
    />
  );
}

export function ResultDetails({
  data,
  appNumber,
}: {
  data: Run | Installed;
  /** 列表展开行内提供操作。弹框统一在底部提供操作。 */
  appNumber?: string;
}) {
  const run = 'status' in data ? data : undefined;
  let outcome = '';
  if (run?.status === 'UNCHANGED') outcome = '无需变更。';
  if (run?.status === 'SUCCESS') outcome = '变更已提交。';
  return (
    <Flex vertical gap="small">
      <Alert
        type={run ? statuses[run.status].alert : 'info'}
        showIcon
        title={run ? run.message || statuses[run.status].label : '当前安装版本'}
        description={
          run?.status === 'FAILED'
            ? (data.items.length ? '以下为原计划，未提交。' : '') +
              '处理失败原因后重新预检，以新请求执行。含流程的方案请重新核对审批设置。'
            : outcome +
              '请在目标环境核对应用状态、岗位授权和基础资料。需要修正时请由来源发布更高版本，业务数据恢复另按一致性备份方案处理。'
        }
        action={
          appNumber && (
            <Flex gap="small">
              <InstallationActions appNumber={appNumber} data={data} />
            </Flex>
          )
        }
      />
      <PackageDescription data={data} />
      {data.items.length > 0 && (
        <MemberChanges items={data.items} executed={run?.status !== 'FAILED'} />
      )}
    </Flex>
  );
}

/** 预检没有单据行值，条件必填只提示规则，提交时才要求的字段不计入保存必填。 */
function saveRequirement(field: BillField) {
  if (field.required || (field.rules?.minCount ?? 0) > 0) return '是';
  return field.rules?.requiredWhen ? '条件必填' : '否';
}

/** 首装时服务端只列建表步骤，展开候选实体可在落库前核对业务字段与存储位置。 */
function EntityDetails({ definitions }: { definitions: BillDefinition[] }) {
  const entities = definitions.flatMap((definition) =>
    definition.entities.map((entity) => ({
      ...entity,
      bill: definition.name,
      identity: definition.objectKey + ':' + entity.id,
    })),
  );
  return (
    <Table
      size="small"
      pagination={false}
      rowKey="identity"
      dataSource={entities}
      columns={[
        { title: '对象名称', dataIndex: 'bill', width: 180 },
        { title: '实体名称', dataIndex: 'name', width: 180 },
        { title: '主表或明细表', dataIndex: 'tableName' },
        { title: '业务字段数', width: 108, render: (_value, entity) => entity.fields.length },
      ]}
      expandable={{
        expandedRowRender: (entity) => (
          <Table<BillField>
            size="small"
            pagination={false}
            rowKey="id"
            dataSource={entity.fields}
            columns={[
              { title: '字段名称', dataIndex: 'name' },
              { title: '业务键', dataIndex: 'key' },
              {
                title: '数据类型',
                dataIndex: 'type',
                render: (type: BillField['type']) => fieldTypes[type],
              },
              {
                title: '存储列或关系',
                render: (_value, field) =>
                  field.type === 'MULTI_REFERENCE' ? '多选引用关系表' : field.column,
              },
              {
                title: '保存必填',
                width: 94,
                render: (_value, field) => saveRequirement(field),
              },
            ]}
          />
        ),
      }}
    />
  );
}

function FlowDetails({ flows, impacts }: { flows: Step[]; impacts: string[] }) {
  return (
    <Flex vertical gap="small">
      {impacts.length > 0 && (
        <Alert
          type="warning"
          showIcon
          title="目标环境受影响的审批方案"
          description={impacts.map((value, index) => (
            <div key={index}>{value}</div>
          ))}
        />
      )}
      {flows.length > 0 && (
        <Table<Step>
          size="small"
          pagination={false}
          rowKey="key"
          dataSource={flows}
          columns={[
            { title: '流程名称', dataIndex: 'name', width: 154, ellipsis: true },
            { title: '流程编码', dataIndex: 'key', width: 168, ellipsis: true },
            {
              title: '来源版本',
              dataIndex: 'sourceVersion',
              width: 90,
              render: (version) => 'V' + version,
            },
            {
              title: '依赖与引用位置',
              render: (_value, item) =>
                item.changes.map((value, index) => <div key={index}>{value}</div>),
            },
          ]}
        />
      )}
    </Flex>
  );
}

type PlanReview = {
  plan: Plan;
  mode: 'install' | 'preview' | 'review' | 'candidate';
  issues: string[];
};

function PlanNotice({ plan, mode, issues, listed }: PlanReview & { listed?: boolean }) {
  const reasons = listed ? new Set(plan.conflicts?.map((item) => item.reason)) : undefined;
  if (issues.length) {
    const hint =
      mode === 'candidate'
        ? '请在对应页签调整设置，再核对并试算。'
        : '请核对下方资源变更和依赖，处理目标环境冲突后重新预检。来源定义有误时请重新选包。';
    return (
      <Alert
        type="error"
        showIcon
        title={'预检发现 ' + issues.length + ' 项问题，暂时无法安装'}
        description={
          <>
            {issues
              .filter((issue) => !reasons?.has(issue))
              .map((value, index) => (
                <div key={index}>{value}</div>
              ))}
            <Typography.Text type="secondary">
              {hint}
              {mode === 'review' && '流程依赖可在“环境映射与审核”中核对。'}
            </Typography.Text>
          </>
        }
      />
    );
  }
  if (mode === 'candidate') return null;
  const same = plan.previous === plan.release;
  if (plan.readOnly) {
    if (same) return <Alert type="info" showIcon title="相同版本已安装，无需重复安装" />;
    return (
      <Alert
        type="info"
        showIcon
        title={
          mode === 'review'
            ? '含流程的方案包可继续映射与审核'
            : '当前环境或权限仅允许预检，无法进行映射与审核'
        }
        description="预检不会发布流程、授予执行权限或切换审批方案。含流程的方案包须先完成映射与核准。"
      />
    );
  }
  const result = plan.previous ? '升级预检通过' : '首次安装预检通过';
  const notice = same ? '相同版本已安装，确认后核对并记录结果' : result;
  return (
    <Alert
      type={mode === 'preview' || same ? 'info' : 'success'}
      showIcon
      title={mode === 'preview' ? '当前权限仅允许预检，无法执行安装或升级' : notice}
      description="预检未写入业务数据。角色权限须在本环境单独分配。"
    />
  );
}

export function PlanDetails({
  plan,
  mode,
  issues,
  catalog,
  controls,
}: PlanReview & { catalog: DesignCatalog; controls?: ConflictControls }) {
  const definitions = plan.definitions.filter(readableDefinition);
  const dependencies = definitions.map((definition) => {
    const targets = new Set<string>();
    for (const entity of definition.entities) {
      for (const field of entity.fields) {
        if (field.category) targets.add(field.category);
        if (field.objectRef) {
          const label = field.id === definition.masterData?.groupFieldId ? '分组资料 ' : '';
          const policy = field.objectRef.leafOnly ? '（仅末级）' : '';
          targets.add(label + field.objectRef.objectKey + policy);
        }
      }
    }
    const plugins = [
      ...new Set(
        definition.plugins.filter((binding) => binding.enabled).map((binding) => binding.key),
      ),
    ];
    const master = definition.masterData;
    const structure = structures.find((item) => item.value === master?.structure)?.label;
    const scope = masterScopes.find((item) => item.value === master?.scope)?.label;
    const kind = master ? structure + '资料 · ' + scope : '单据';
    const lookup = master?.lookupFields.map(
      (id) => definition.entities[0]!.fields.find((field) => field.id === id)?.name ?? id,
    );
    return {
      key: definition.objectKey,
      name: definition.name,
      kind,
      lookup: lookup ? ['编码', '名称', ...lookup].join('、') : '—',
      targets: [...targets],
      plugins,
    };
  });
  const flows = plan.items.filter((item) => item.kind === 'FLOW');
  return (
    <Flex vertical gap="small">
      <PlanNotice listed={!!controls} plan={plan} mode={mode} issues={issues} />
      {controls && !!plan.conflicts?.length && (
        <ConflictDetails
          controls={controls}
          application={plan.application}
          items={plan.conflicts}
        />
      )}
      <PackageDescription data={plan} />
      <Tabs
        items={[
          {
            key: 'resources',
            label: '资源与数据库变更（' + plan.items.length + '）',
            children: <MemberChanges items={plan.items} />,
          },
          {
            key: 'preparation',
            label: '现场准备',
            children: (
              <Preparation
                items={[...plan.items, ...(plan.conflicts ?? [])]}
                directory={!!plan.directory}
              />
            ),
          },
          ...(plan.directory
            ? [
                {
                  key: 'directory',
                  label: '应用与菜单（' + plan.directory.changes.length + '）',
                  children: <DirectoryChanges plan={plan.directory} />,
                },
              ]
            : []),
          ...(flows.length || plan.impacts.length
            ? [
                {
                  key: 'flows',
                  label: '流程依赖与影响',
                  children: <FlowDetails flows={flows} impacts={plan.impacts} />,
                },
              ]
            : []),
          {
            key: 'entities',
            label: '实体与字段',
            children: <EntityDetails definitions={definitions} />,
          },
          {
            key: 'dependencies',
            label: '引用与插件',
            children: (
              <Table
                size="small"
                pagination={false}
                dataSource={dependencies}
                columns={[
                  { title: '对象名称', dataIndex: 'name', width: 132, ellipsis: true },
                  { title: '对象编码', dataIndex: 'key', width: 168, ellipsis: true },
                  { title: '类型与范围', dataIndex: 'kind', width: 176 },
                  ...(definitions.some((definition) => definition.masterData)
                    ? [{ title: '资料选择列', dataIndex: 'lookup', width: 170 }]
                    : []),
                  {
                    title: '资料分类与引用对象',
                    dataIndex: 'targets',
                    render: (targets: string[]) => targets.join('、') || '—',
                  },
                  {
                    title: '启用的插件',
                    dataIndex: 'plugins',
                    render: (plugins: string[]) =>
                      plugins
                        .map((key) => catalog.plugins.find((item) => item.key === key)?.name ?? key)
                        .join('、') || '—',
                  },
                ]}
              />
            ),
          },
        ]}
      />
    </Flex>
  );
}
