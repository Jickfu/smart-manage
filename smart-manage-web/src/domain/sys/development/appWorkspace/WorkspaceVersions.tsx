import { useState } from 'react';
import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { HistoryList } from '../billDesign/versions/HistoryList';
import { VersionViewer } from '../billDesign/versions/HistoryDialog';
import { PhysicalStructure } from '../billDesign/versions/PhysicalStructure';
import { useQuery } from '@tanstack/react-query';
import { Button, Empty, Flex, Segmented, Select, Spin, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import ListPage from '@/domain/common/page/list/ListPage';
import { useLocalList } from '@/domain/common/page/list/useLocalList';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { appWorkspaceApi } from './api';
import type { WorkspaceKind, WorkspaceResource } from './types';
import { kindLabels } from './useWorkspaceAccess';
import type { Comparison, Impact, InsightScope, ResourceChange, Versions } from './insightTypes';
import { versionLabel } from './insightTypes';
import { BindingTable } from './WorkspacePlugins';
import { ComparisonTable } from './ComparisonTable';

const changeFeatures: ListColumnFeatures = {
  type: {
    label: '变更类型',
    filter: {
      type: 'enum',
      options: ['新增', '删除', '修改', '移动'].map((value) => ({ value, label: value })),
    },
  },
};

function comparisonValue(value?: string) {
  return <div className="sm-ws-wrap">{value ?? '—'}</div>;
}

const changeColumns: ColumnsType<ResourceChange> = [
  { title: '类型', dataIndex: 'type', width: 90, ellipsis: true },
  { title: '分区', dataIndex: 'section', ellipsis: true },
  {
    title: '属性路径',
    dataIndex: 'path',
    width: 276,
    // 同名字段需按完整属性路径确认所属实体。
    ellipsis: false,
    render: comparisonValue,
  },
  {
    title: '基线值',
    dataIndex: 'before',
    width: 210,
    // 并排核对前后值时需完整展示长表达式。
    ellipsis: false,
    render: comparisonValue,
  },
  {
    title: '目标值',
    dataIndex: 'after',
    width: 210,
    // 并排核对前后值时需完整展示长表达式。
    ellipsis: false,
    render: comparisonValue,
  },
];

function Differences({ changes }: { changes: ResourceChange[] }) {
  const [section, setSection] = useState('');
  const list = useLocalList();
  const groups = new Map<string, number>();
  for (const item of changes) groups.set(item.section, (groups.get(item.section) ?? 0) + 1);
  const active = groups.has(section) ? section : '';
  const filtered = changes.filter(
    (item) =>
      (!active || item.section === active) &&
      list.matchesEnum('type', item.type) &&
      [item.path, item.before ?? '', item.after ?? ''].some(list.matches),
  );
  return changes.length ? (
    <ListPage<ResourceChange>
      title="应用开发"
      treePanel={
        <ListTreePanel>
          <ListTree
            blockNode
            virtual={false}
            showLine={false}
            defaultExpandAll
            selectedKeys={[active]}
            onSelect={(keys) => {
              setSection(String(keys[0] ?? ''));
              list.resetPage();
            }}
            treeData={[
              {
                key: '',
                title: '全部变更 (' + changes.length + ')',
                children: Array.from(groups, ([key, count]) => ({
                  key,
                  title: key + ' (' + count + ')',
                })),
              },
            ]}
          />
        </ListTreePanel>
      }
      columns={changeColumns}
      columnFeatures={changeFeatures}
      {...list.listProps(filtered)}
      quickSearchPlaceholder="搜索属性路径或前后值"
      rowKey="path"
    />
  ) : (
    <Empty description="所选版本没有结构变化" />
  );
}

function Relations({
  items,
  locate,
  conflicts,
}: {
  items: Impact[];
  locate: InsightScope['locate'];
  conflicts: boolean;
}) {
  const columns: ColumnsType<Impact> = [
    conflicts
      ? {
          title: '方向',
          width: 96,
          ellipsis: true,
          render: (_value, row) => (row.reverse ? '反向影响' : '直接依赖'),
        }
      : {
          title: '结论',
          width: 78,
          dataIndex: 'severity',
          ellipsis: true,
          render: (severity: Impact['severity']) => (
            <Tag
              color={severity === '阻断' ? 'error' : severity === '复核' ? 'warning' : 'default'}
            >
              {severity}
            </Tag>
          ),
        },
    {
      title: '资源名称',
      ellipsis: true,
      render: (_value, row) => row.resource?.name ?? '当前不可用',
    },
    {
      title: '编码',
      width: 196,
      ellipsis: true,
      render: (_value, row) => {
        const resource = row.resource;
        return resource ? (
          <Button
            type="link"
            size="small"
            title={resource.number + ' · 定位到' + resource.name}
            onClick={() => locate(resource)}
          >
            {resource.number}
          </Button>
        ) : (
          '—'
        );
      },
    },
    { title: '发布版本', dataIndex: 'version', width: 106, ellipsis: true, render: versionLabel },
    {
      title: '绑定版本',
      dataIndex: 'requiredVersion',
      width: 106,
      ellipsis: true,
      render: versionLabel,
    },
    {
      title: '使用位置',
      dataIndex: 'location',
      width: 254,
      // 同一字段的默认值与属性引用须逐项核对。
      ellipsis: false,
      render: (value: string) => <div className="sm-ws-wrap">{value}</div>,
    },
    {
      title: '判断依据',
      dataIndex: 'reason',
      width: 231,
      // 需完整列出引发阻断的属性。
      ellipsis: false,
      render: (value: string) => <div className="sm-ws-wrap">{value}</div>,
    },
    {
      title: '关联路径',
      dataIndex: 'path',
      width: 315,
      // 路径需保留跨应用的全部中间节点。
      ellipsis: false,
      render: (value: string[]) => <div className="sm-ws-wrap">{value.join(' → ')}</div>,
    },
  ];
  return (
    <ComparisonTable
      columns={columns}
      rowKey={(row) =>
        JSON.stringify([row.reverse, row.path, row.location, row.resource?.kind, row.version])
      }
      rows={items}
      filter={
        conflicts
          ? undefined
          : {
              placeholder: '全部结论',
              options: ['阻断', '复核', '提示'],
              value: (row) => row.severity,
            }
      }
      caption="路径从目标版本出发，仅分析有详情权限的显式配置。绑定版本与目前发布版本分列，最终以发布预检为准。"
    />
  );
}

function ComparisonBody({
  result,
  scope,
  objectKey,
}: {
  result: Comparison;
  scope: InsightScope;
  objectKey: string;
}) {
  const [selectedTab, setTab] = useState('changes');
  const [source, setSource] = useState<number>();
  const dependencies = result.relations.filter((item) => !item.reverse);
  const impacts = result.relations.filter((item) => item.reverse);
  // 冲突单独汇总两个方向的阻断项，避免依赖页原有的筛选和分页遮住结果。
  const blocked = result.relations.filter((item) => item.severity === '阻断');
  // 切换资源或刷新后，旧页签可能已不适用，不能把其他资源的依赖误显示为历史或冲突。
  const unavailable =
    (selectedTab === 'conflicts' && !blocked.length) ||
    (['history', 'physical'].includes(selectedTab) && !result.history);
  const tab = unavailable ? 'changes' : selectedTab;
  function content() {
    switch (tab) {
      case 'history':
        return result.history && <HistoryList history={result.history} preview={setSource} />;
      case 'physical':
        return <PhysicalStructure items={result.physical ?? []} />;
      case 'changes':
        return <Differences changes={result.changes} />;
      case 'plugins':
        return <BindingTable bindings={result.plugins.bindings} access={scope.access} />;
      default:
        return (
          <Relations
            key={tab}
            conflicts={tab === 'conflicts'}
            items={tab === 'conflicts' ? blocked : tab === 'impacts' ? impacts : dependencies}
            locate={scope.locate}
          />
        );
    }
  }
  return (
    <>
      <Flex align="center" gap={8} wrap>
        <Segmented
          value={tab}
          onChange={setTab}
          options={[
            { value: 'changes', label: '结构差异 (' + result.changes.length + ')' },
            ...(result.history
              ? [
                  { value: 'history', label: '版本历史' },
                  { value: 'physical', label: '物理结构' },
                ]
              : []),
            { value: 'dependencies', label: '直接依赖 (' + dependencies.length + ')' },
            { value: 'impacts', label: '反向影响 (' + impacts.length + ')' },
            { value: 'plugins', label: '扩展绑定 (' + result.plugins.bindings.length + ')' },
            ...(blocked.length
              ? [{ value: 'conflicts', label: blocked.length + ' 项声明冲突' }]
              : []),
          ]}
        />
      </Flex>
      {source != null && result.history && (
        <VersionViewer
          objectKey={objectKey}
          sourceVersion={source}
          version={result.history.version}
          close={() => setSource(undefined)}
        />
      )}
      {content()}
    </>
  );
}

function Compare({
  row,
  scope,
  back,
}: {
  row: WorkspaceResource;
  scope: InsightScope;
  back: () => void;
}) {
  const [pair, setPair] = useState<Versions>({});
  const { application, kind, resourceId } = row;
  const ref = { application, kind, resourceId };
  const query = useQuery({
    queryKey: [...scope.scope, 'compare', ref, pair],
    queryFn: ({ signal }) => appWorkspaceApi.compare(ref, pair, signal),
    enabled: scope.active,
    refetchOnMount: 'always',
    meta: { errorPresentation: 'local-initial' },
  });
  const { data } = query;
  const error = getBlockingQueryError(query);
  const options = data?.versions.map((value) => ({
    value,
    label:
      value === 'DRAFT' && data.history
        ? '已保存草稿 ' + data.history.version
        : versionLabel(value),
  }));
  // 流程只允许重绑最新正式版。版本列表按发布版本倒序，刷新后选中行可能已过时。
  const publishableVersion =
    kind === 'FLOW' ? data?.versions.find((version) => version !== 'DRAFT') : 'DRAFT';
  const canPublish = data && !error && data.candidate === publishableVersion;
  return (
    <>
      <Flex gap={8} align="center" wrap className="sm-ws-comparison-actions">
        <Flex align="center" gap={8} wrap>
          <span>{row.name}</span>
          <span className="sm-ws-caption">{row.number}</span>
        </Flex>
        {data && !error && (
          <>
            <Flex gap={8} align="center">
              <span>基线</span>
              <Select
                aria-label="基线版本"
                disabled={!data.baseline || options?.length === 1}
                className="sm-ws-version"
                placeholder="无发布版本"
                options={options}
                value={data.baseline}
                onChange={(baseline) => setPair({ baseline, candidate: data.candidate })}
              />
            </Flex>
            <Flex gap={8} align="center">
              <span>目标</span>
              <Select
                aria-label="目标版本"
                disabled={options?.length === 1}
                className="sm-ws-version"
                options={options}
                value={data.candidate}
                onChange={(candidate) => setPair({ baseline: data.baseline, candidate })}
              />
            </Flex>
          </>
        )}
        <Flex gap={8} align="center" wrap>
          {scope.publish && canPublish && row.kind !== 'SOLUTION' && row.status !== 'CODE' && (
            <Button type="primary" onClick={() => scope.publish?.(row)}>
              协同发布
            </Button>
          )}
          <Button type="primary" onClick={back}>
            选择资源
          </Button>
          {scope.access.detail(row) && row.status !== 'CODE' && (
            <Button type="primary" onClick={() => scope.access.navigation.open(row)}>
              打开当前设计
            </Button>
          )}
          <Button
            type="text"
            title="刷新"
            aria-label="刷新"
            icon={<ReloadOutlined />}
            loading={query.isFetching}
            onClick={() => void query.refetch()}
          />
        </Flex>
      </Flex>
      {kind === 'FLOW' && (
        <div className="sm-ws-caption">
          比较流程适用对象、节点、显式服务及绑定版本，不展示人员、入参值或脚本正文。
        </div>
      )}
      {kind === 'SOLUTION' && (
        <div className="sm-ws-caption">
          草稿只选择成员。比较两次发布可核对版本、摘要和目录声明。实际落地更改在安装预检中查看。
        </div>
      )}
      {row.status === 'CODE' && (
        <div className="sm-ws-caption">代码对象只有当前部署版本，可查看它的依赖与影响。</div>
      )}
      {error ? (
        <RequestErrorState error={error} onRetry={() => void query.refetch()} />
      ) : data ? (
        <ComparisonBody result={data} scope={scope} objectKey={row.number} />
      ) : (
        <Spin />
      )}
    </>
  );
}

function ResourcePicker({
  scope,
  onPick,
}: {
  scope: InsightScope;
  onPick: (row: WorkspaceResource) => void;
}) {
  const feedback = useOperationFeedback();
  const [selected, setSelected] = useState<WorkspaceKind | undefined>(scope.selected?.kind);
  const kind = selected && scope.access.kinds.includes(selected) ? selected : scope.access.kinds[0];
  const page = useListPageQuery({
    queryKey: [...scope.scope, 'comparePicker', scope.application, kind],
    queryFn: ({ pageNum, pageSize, keyword }) =>
      appWorkspaceApi.listPage({
        application: scope.application,
        kind: kind!,
        keyword,
        pageNum,
        pageSize,
      }),
    enabled: scope.active && !!kind,
  });
  if (!kind) return <Empty description="没有可查看的开发资源" />;
  const columns: ColumnsType<WorkspaceResource> = [
    {
      title: '编码',
      dataIndex: 'number',
      width: 230,
      ellipsis: true,
      render: (value: string, row) =>
        scope.access.inspect(row) ? (
          <Button type="link" size="small" title={value} onClick={() => onPick(row)}>
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { title: '名称', dataIndex: 'name', ellipsis: true },
    {
      title: '最新发布版本',
      dataIndex: 'publishedVersion',
      width: 156,
      ellipsis: true,
      render: versionLabel,
    },
    { title: '修改时间', dataIndex: 'updateTime', width: 185, ellipsis: true },
  ];
  return (
    <ListPage<WorkspaceResource>
      title="应用开发"
      toolbarContext={
        <Segmented<WorkspaceKind>
          value={kind}
          options={scope.access.kinds.map((value) => ({ label: kindLabels[value], value }))}
          onChange={(value) => {
            setSelected(value);
            page.resetPage();
          }}
        />
      }
      toolbarActions={[
        ...(scope.publish
          ? [{ key: 'publish', label: '协同发布', onClick: () => scope.publish?.() }]
          : []),
        { builtin: 'refresh' },
      ]}
      quickSearchPlaceholder="搜索编码或名称"
      quickSearchKeyword={page.keyword}
      onQuickSearch={(value) => {
        const keyword = value.trim();
        if (keyword.length > 160) feedback.warning('搜索关键词不能超过 160 个字符');
        else page.onSearch(keyword);
      }}
      onRefresh={page.onRefresh}
      onRetry={page.onRefresh}
      error={getBlockingQueryError(page.query)}
      loading={page.query.isFetching}
      columns={columns}
      rowKey="resourceId"
      dataSource={page.records}
      pageNum={page.pageNum}
      pageSize={page.pageSize}
      total={page.total}
      onPageChange={page.onPageChange}
    />
  );
}

export default function WorkspaceVersions(props: InsightScope) {
  const [row, setRow] = useState(props.selected);
  if (!row || !props.access.inspect(row) || row.application !== props.application) {
    return <ResourcePicker scope={props} onPick={setRow} />;
  }
  return (
    <section className="sm-ws-comparison">
      <Compare row={row} scope={props} back={() => setRow(undefined)} />
    </section>
  );
}
