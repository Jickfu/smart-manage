import { Alert, Descriptions, Flex, Table, Tabs, Tag, Typography } from 'antd';
import type { DesignCatalog } from '../billDesign/types';
import { readableDefinition } from '../billDesign/transfer';
import { fieldTypes } from '../billRuntime/fieldTypes';
import type { BillDefinition, BillField } from '../billRuntime/types';
import { resourceName } from './members';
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
};

export function RunStatus({ status }: { status: Run['status'] }) {
  return <Tag color={statuses[status].color}>{statuses[status].label}</Tag>;
}

function MemberChanges({ items }: { items: Step[] }) {
  const summarySize = 2;
  return (
    <Table<Step>
      size="small"
      pagination={false}
      rowKey={(item) => item.kind + ':' + item.key}
      dataSource={items}
      scroll={{ x: 790 }}
      expandable={{
        rowExpandable: (item) => item.changes.length > summarySize,
        expandRowByClick: true,
        expandedRowRender: (item) => (
          <ul>
            {item.changes.slice(summarySize).map((value, index) => (
              <li key={index}>{value}</li>
            ))}
          </ul>
        ),
      }}
      columns={[
        {
          title: '类型',
          dataIndex: 'kind',
          width: 94,
          render: (_value, item) => resourceName(item.kind),
        },
        {
          title: '名称与编码',
          dataIndex: 'name',
          width: 224,
          render: (_value, item) => (
            <div>
              {item.name}
              <div>
                <Typography.Text type="secondary">{item.key}</Typography.Text>
              </div>
            </div>
          ),
        },
        {
          title: '计划操作',
          dataIndex: 'action',
          width: 94,
          render: (_value, item) => (
            <Tag color={actions[item.action].color}>{actions[item.action].label}</Tag>
          ),
        },
        {
          title: '来源与本地版本',
          dataIndex: 'version',
          width: 156,
          render: (_value, item) => (
            <>
              <div>来源 V{item.sourceVersion}</div>
              <div>
                本地{' '}
                {item.previousVersion && item.previousVersion !== item.version
                  ? 'V' + item.previousVersion + ' → '
                  : ''}
                V{item.version}
              </div>
            </>
          ),
        },
        {
          title: '变更摘要',
          dataIndex: 'changes',
          render: (changes: string[]) =>
            changes.length
              ? changes.slice(0, summarySize).map((value, index) => <div key={index}>{value}</div>)
              : '—',
        },
      ]}
    />
  );
}

function PackageDescription({ data }: { data: Plan | Installed | Run }) {
  const previous = 'planId' in data ? (data.previous ?? '未安装') + ' → ' : '';
  return (
    <Descriptions
      size="small"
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

export function ResultDetails({ data }: { data: Run | Installed }) {
  return (
    <Flex vertical gap="small">
      {'status' in data && (
        <Alert
          type={statuses[data.status].alert}
          showIcon
          title={data.message || statuses[data.status].label}
        />
      )}
      <PackageDescription data={data} />
      {data.items.length > 0 && <MemberChanges items={data.items} />}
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
        { title: '单据名称', dataIndex: 'bill', width: 180 },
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

export function PlanDetails({
  plan,
  issues,
  catalog,
}: {
  plan: Plan;
  issues: string[];
  catalog: DesignCatalog;
}) {
  const definitions = plan.definitions.filter(readableDefinition);
  const dependencies = definitions.map((definition) => {
    const targets = new Set<string>();
    for (const entity of definition.entities) {
      for (const field of entity.fields) {
        if (field.category) targets.add(field.category);
        if (field.objectRef) targets.add(field.objectRef.objectKey);
      }
    }
    const plugins = [
      ...new Set(
        definition.plugins.filter((binding) => binding.enabled).map((binding) => binding.key),
      ),
    ];
    return { key: definition.objectKey, name: definition.name, targets: [...targets], plugins };
  });
  const same = plan.previous === plan.release;
  const resultTitle = plan.previous ? '升级预检通过' : '首次安装预检通过';
  const notice = same ? '相同版本已安装，确认后核对并记录结果' : resultTitle;
  const noticeType = same ? 'info' : 'success';
  return (
    <Flex vertical gap="small">
      {issues.length ? (
        <Alert
          type="error"
          showIcon
          title="存在冲突，暂时无法安装"
          description={issues.map((value) => (
            <div key={value}>{value}</div>
          ))}
        />
      ) : (
        <Alert
          type={noticeType}
          showIcon
          title={notice}
          description="预检未写入业务数据。角色权限须在本环境单独分配，审批流程需另行审核启用。"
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
                  { title: '单据名称', dataIndex: 'name', width: 180 },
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
