import { useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Segmented, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListPage from '@/domain/common/page/list/ListPage';
import { useLocalList } from '@/domain/common/page/list/useLocalList';
import { missingClientHandler } from '../billRuntime/clientHandler';
import { appWorkspaceApi } from './api';
import FormulaLibrary from '../formula/FormulaLibrary';
import { ComparisonTable } from './ComparisonTable';
import type {
  ExtensionBinding,
  InsightScope,
  WorkspaceExtension,
  WorkspaceExtensions,
  WorkspaceExecution,
} from './insightTypes';
import { versionLabel } from './insightTypes';
import { kindLabels } from './useWorkspaceAccess';

function provider(item: WorkspaceExtension) {
  if (item.provider === 'CLIENT') return '前端处理器';
  if (item.provider === 'JAVA') return 'Java';
  return item.provider === 'SCRIPT' ? '部署脚本' : item.provider;
}

function contract(item: WorkspaceExtension) {
  return (
    Object.entries(item.parameters)
      .map(([key, types]) => key + ' · ' + types.join(' / '))
      .join('，') || '无参数'
  );
}

function activity(binding: ExtensionBinding) {
  if (binding.event === '函数计算') return '纯计算';
  if (binding.version === 'DRAFT') return '草稿未执行';
  if (!binding.enabled) return '已停用';
  if (!binding.activity) return '暂无记录';
  const { success, time, micros } = binding.activity;
  return (
    <>
      <Tag color={success ? 'success' : 'error'}>{success ? '成功' : '失败'}</Tag>
      {time} · {micros} μs
    </>
  );
}

function bindingIssue(binding: ExtensionBinding) {
  return (
    binding.diagnostic || (missingClientHandler(binding.key, binding.event) && '当前前端缺少实现')
  );
}

function diagnosis(binding: ExtensionBinding) {
  if (binding.owner.kind === 'FLOW') return <Tag>{binding.diagnostic}</Tag>;
  const message = bindingIssue(binding);
  return message ? <Tag color="warning">{message}</Tag> : '已登记';
}

interface PluginListControls {
  toolbarContext: ReactNode;
  loading: boolean;
  error: Error | null;
  onRefresh: () => void;
  onRetry: () => void;
}

function enumFeature(label: string, values: string[]) {
  return {
    label,
    filter: { type: 'enum' as const, options: values.map((value) => ({ label: value, value })) },
  };
}

function bindingStatus(row: ExtensionBinding) {
  return row.owner.kind === 'FLOW' ? '流程节点' : bindingIssue(row) ? '需核对' : '已登记';
}

const statuses = ['已登记', '需核对', '流程节点'];
const bindingNotice =
  '点击宿主编码打开当前设计。最近回调只记录本服务节点一小时内的正式服务插件调用，不能据此确认事务提交。前端实现按当前客户端核对。';

export function BindingTable({
  bindings,
  access,
  controls,
  filterSummary,
}: {
  bindings: ExtensionBinding[];
  access: InsightScope['access'];
  controls?: PluginListControls;
  filterSummary?: ReactNode;
}) {
  const list = useLocalList();
  const columns: ColumnsType<ExtensionBinding> = [
    {
      title: '宿主编码',
      width: 206,
      ellipsis: true,
      render: (_value, row) =>
        access.detail(row.owner) ? (
          <Button
            size="small"
            type="link"
            title={
              row.owner.number +
              (row.event === '函数计算' ? ' · 打开当前设计' : ' · 在当前设计中定位 ' + row.id)
            }
            onClick={() =>
              access.navigation.open(
                row.owner,
                undefined,
                row.event === '函数计算' ? undefined : row.id,
              )
            }
          >
            {row.owner.number}
          </Button>
        ) : (
          row.owner.number
        ),
    },
    { title: '宿主名称', ellipsis: true, dataIndex: ['owner', 'name'] },
    { title: '版本', width: 105, dataIndex: 'version', ellipsis: true, render: versionLabel },
    { title: '注册键 / 节点', width: 153, ellipsis: true, dataIndex: 'key' },
    {
      title: '状态',
      width: 76,
      ellipsis: true,
      render: (_value, row) =>
        row.owner.kind === 'FLOW' ? (
          '节点'
        ) : (
          <Tag color={row.enabled ? 'success' : 'default'}>{row.enabled ? '启用' : '停用'}</Tag>
        ),
    },
    {
      title: '声明核对',
      key: 'diagnosis',
      width: 262,
      // 字段缺失或事件不匹配的诊断需完整显示。
      ellipsis: false,
      render: (_value, row) => diagnosis(row),
    },
    { title: '事件 / 阶段', width: 167, ellipsis: true, dataIndex: 'event' },
    { title: '顺序', width: 66, ellipsis: true, dataIndex: 'position' },
    { title: '绑定编码', width: 144, ellipsis: true, dataIndex: 'id' },
    {
      title: '参数绑定',
      width: 220,
      // 每个参数都要能核对对应字段和触发字段。
      ellipsis: false,
      render: (_value, row) => (
        <div className="sm-ws-wrap">
          {row.triggerId && <div>触发字段 · {row.triggerId}</div>}
          {Object.entries(row.fields).map(([key, value]) => (
            <div key={key}>
              {key} → {value}
            </div>
          ))}
        </div>
      ),
    },
    { title: '最近回调', width: 308, ellipsis: true, render: (_value, row) => activity(row) },
  ];
  const rowKey = (row: ExtensionBinding) =>
    JSON.stringify([row.owner.kind, row.owner.resourceId, row.position]);
  if (controls) {
    const rows = bindings.filter(
      (item) =>
        list.matchesEnum('diagnosis', bindingStatus(item)) &&
        [
          item.key,
          item.event,
          item.id,
          item.owner.number,
          item.owner.name,
          kindLabels[item.owner.kind],
          bindingStatus(item),
          bindingIssue(item) || '',
        ].some(list.matches),
    );
    return (
      <ListPage<ExtensionBinding>
        title="应用开发"
        {...controls}
        {...list.listProps(rows)}
        quickSearchPlaceholder="搜索宿主、事件、注册键或诊断"
        filterSummary={filterSummary}
        columnFeatures={{ diagnosis: enumFeature('声明核对', statuses) }}
        rowKey={rowKey}
        columns={columns}
        tableNotice={{ key: 'bindings', title: bindingNotice, closable: true }}
      />
    );
  }
  return (
    <ComparisonTable
      rowKey={rowKey}
      rows={bindings}
      columns={columns}
      caption={bindingNotice}
      filter={{ placeholder: '全部核对结果', options: statuses, value: bindingStatus }}
    />
  );
}

function deployment(row: WorkspaceExtension) {
  return row.events.some((event) => missingClientHandler(row.key, event))
    ? '当前前端缺少实现'
    : '已登记或可用';
}

function PluginCatalog({
  data,
  controls,
  onPick,
}: {
  data: WorkspaceExtensions;
  controls: PluginListControls;
  onPick: (item: WorkspaceExtension) => void;
}) {
  const list = useLocalList();
  const categories = [...new Set(data.extensions.map((item) => item.category))];
  const counts = new Map<string, number>();
  for (const item of data.bindings) {
    const id = item.owner.kind + ':' + item.key;
    counts.set(id, (counts.get(id) ?? 0) + 1);
  }
  const columns: ColumnsType<WorkspaceExtension> = [
    {
      title: '编码',
      dataIndex: 'key',
      width: 186,
      ellipsis: true,
      render: (value: string, row) => (
        <Button
          size="small"
          type="link"
          title={'查看 ' + value + ' 的绑定'}
          onClick={() => onPick(row)}
        >
          {value}
        </Button>
      ),
    },
    { title: '名称', dataIndex: 'name', ellipsis: true },
    { title: '类别', dataIndex: 'category', width: 96, ellipsis: true },
    { title: '来源', width: 111, ellipsis: true, render: (_value, row) => provider(row) },
    {
      title: '实现版本',
      width: 90,
      ellipsis: true,
      render: (_value, row) => row.version || '未声明',
    },
    {
      title: '应用内绑定',
      width: 105,
      ellipsis: true,
      render: (_value, row) => counts.get(row.kind + ':' + row.key) ?? 0,
    },
    {
      title: '部署核对',
      width: 154,
      key: 'deployment',
      ellipsis: true,
      render: (_value, row) =>
        deployment(row) === '当前前端缺少实现' ? (
          <Tag color="warning">当前前端缺少实现</Tag>
        ) : (
          <Tag color="success">{row.provider === 'CLIENT' ? '当前客户端可用' : '已登记'}</Tag>
        ),
    },
    {
      title: '事件 / 阶段',
      width: 230,
      // 同一扩展可声明多个事件，均需保留以便逐项核对。
      ellipsis: false,
      render: (_value, row) => <div className="sm-ws-wrap">{row.events.join('、')}</div>,
    },
    {
      title: '试算 / 写前准备',
      width: 145,
      ellipsis: true,
      render: (_value, row) => (row.preview == null ? '—' : row.preview ? '允许' : '不参与'),
    },
    {
      title: '参数契约',
      width: 320,
      // 参数契约需要逐项展示允许的字段类型。
      ellipsis: false,
      render: (_value, row) => <div className="sm-ws-wrap">{contract(row)}</div>,
    },
  ];
  const rows = data.extensions.filter(
    (item) =>
      list.matchesEnum('category', item.category) &&
      list.matchesEnum('deployment', deployment(item)) &&
      (list.matches(item.name) || list.matches(item.key)),
  );
  return (
    <ListPage<WorkspaceExtension>
      title="应用开发"
      {...controls}
      {...list.listProps(rows)}
      quickSearchPlaceholder="搜索名称或编码"
      columnFeatures={{
        category: enumFeature('类别', categories),
        deployment: enumFeature('部署核对', ['已登记或可用', '当前前端缺少实现']),
      }}
      expandedFilterFields={['category']}
      rowKey={(item) => item.kind + ':' + item.key}
      columns={columns}
      tableNotice={{
        key: 'catalog',
        title: '点击编码查看当前应用内的绑定。流程脚本仅在绑定与诊断中列出，不展示脚本正文。',
        closable: true,
      }}
    />
  );
}

const deliveryLabels = {
  NONE: '未配置或无变更',
  PENDING: '待投递',
  SENDING: '投递中',
  SENT: '已送达',
  FAILED: '失败',
};
function Executions({
  items,
  controls,
}: {
  items: WorkspaceExecution[];
  controls: PluginListControls;
}) {
  const list = useLocalList();
  const rows = items.filter((item) =>
    [
      item.executionId,
      item.objectKey,
      item.commandKey,
      item.handlerKey,
      item.reason ?? '',
      deliveryLabels[item.delivery],
      ...item.phases.map((phase) => phase.handler),
    ].some(list.matches),
  );
  const columns: ColumnsType<WorkspaceExecution> = [
    { title: '执行时间', width: 172, ellipsis: true, dataIndex: 'createTime' },
    { title: '执行标识', width: 305, ellipsis: true, dataIndex: 'executionId' },
    {
      title: '业务对象',
      width: 225,
      ellipsis: true,
      render: (_, row) => row.objectKey + ' · V' + row.publishedVersion,
    },
    { title: '操作', width: 150, ellipsis: true, dataIndex: 'commandKey' },
    { title: '处理器', width: 190, ellipsis: true, dataIndex: 'handlerKey' },
    {
      title: '事务结果',
      width: 115,
      ellipsis: true,
      render: (_, row) => (
        <Tag color={row.outcome === 'COMMITTED' ? 'success' : 'error'}>
          {row.outcome === 'COMMITTED' ? '已提交' : '已回滚'}
        </Tag>
      ),
    },
    { title: '耗时 (μs)', width: 116, ellipsis: true, dataIndex: 'elapsedMicros' },
    {
      title: '调用阶段与次数',
      width: 380,
      // 各阶段分别展示绑定、次数和回调结果，需完整保留同一操作的诊断链路。
      ellipsis: false,
      render: (_, row) => (
        <div className="sm-ws-wrap">
          {row.phases.map((phase, index) => (
            <div key={index}>
              {phase.event} · {phase.handler} · {phase.binding} · {phase.calls} 次 · {phase.micros}{' '}
              μs · {phase.success ? '返回成功' : '失败'}
            </div>
          ))}
        </div>
      ),
    },
    {
      title: '站内通知',
      width: 158,
      ellipsis: true,
      render: (_, row) =>
        deliveryLabels[row.delivery] + (row.attempts ? ' · ' + row.attempts + ' 次' : ''),
    },
    {
      title: '原因',
      width: 175,
      ellipsis: true,
      render: (_, row) => row.reason || row.deliveryReason || '—',
    },
  ];
  return (
    <ListPage<WorkspaceExecution>
      title="应用开发"
      {...controls}
      {...list.listProps(rows)}
      rowKey="executionId"
      columns={columns}
      quickSearchPlaceholder="搜索执行标识、业务对象、操作、处理器或原因"
      tableNotice={{
        key: 'executions',
        title:
          '展示当前组织、所选应用已发布版本最近 100 次执行。回调、事务提交和通知投递分别记录。',
        closable: true,
      }}
    />
  );
}
type PluginView = 'catalog' | 'bindings' | 'formulas' | 'executions';

export default function WorkspacePlugins({ scope, active, application, access }: InsightScope) {
  const [draft, setDraft] = useState(false);
  const [view, setView] = useState<PluginView>('catalog');
  const [selection, setSelection] = useState<WorkspaceExtension>();
  const formulas = view === 'formulas' && access.formulas.visible;
  const query = useQuery({
    queryKey: [...scope, 'extensions', application, draft],
    queryFn: ({ signal }) => appWorkspaceApi.extensions(application, draft, signal),
    enabled: active && !formulas,
    meta: { errorPresentation: 'local-initial' },
    refetchOnMount: 'always',
  });
  const refresh = () => {
    if (query.isEnabled) void query.refetch();
  };
  const controls = {
    loading: query.isFetching,
    error: getBlockingQueryError(query),
    onRefresh: refresh,
    onRetry: refresh,
    toolbarContext: (
      <>
        {!formulas && view !== 'executions' && (
          <Segmented
            options={[
              { label: '最新发布', value: 'release' },
              { label: '已保存草稿', value: 'draft' },
            ]}
            value={draft ? 'draft' : 'release'}
            onChange={(value) => setDraft(value === 'draft')}
          />
        )}
        <Segmented<PluginView>
          value={view}
          options={[
            { label: '资源清单', value: 'catalog' },
            { label: '绑定与诊断', value: 'bindings' },
            { label: '执行记录', value: 'executions' },
            ...(access.formulas.visible
              ? [{ label: '函数与公式', value: 'formulas' as const }]
              : []),
          ]}
          onChange={(value) => {
            setView(value);
            if (value === 'executions') setDraft(false);
            setSelection(undefined);
          }}
        />
      </>
    ),
  };
  if (formulas)
    return (
      <FormulaLibrary
        toolbarContext={controls.toolbarContext}
        active={active}
        access={access.formulas}
      />
    );
  const data = query.data ?? { extensions: [], bindings: [] };
  if (view === 'executions')
    return <Executions items={query.data?.executions ?? []} controls={controls} />;
  if (view === 'catalog') {
    return (
      <PluginCatalog
        data={data}
        controls={controls}
        onPick={(item) => {
          setSelection(item);
          setView('bindings');
        }}
      />
    );
  }
  const selected =
    selection &&
    data.extensions.find((item) => item.kind === selection.kind && item.key === selection.key);
  return (
    <BindingTable
      controls={controls}
      access={access}
      filterSummary={
        selected && (
          <ListFilterSummary
            items={[
              {
                key: 'plugin',
                label: '扩展：' + selected.name,
                onRemove: () => setSelection(undefined),
              },
            ]}
          />
        )
      }
      bindings={
        selected
          ? data.bindings.filter(
              (item) => item.owner.kind === selected.kind && item.key === selected.key,
            )
          : data.bindings
      }
    />
  );
}
