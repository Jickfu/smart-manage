import { useQuery } from '@tanstack/react-query';
import { Button } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import ListPage from '@/domain/common/page/list/ListPage';
import { useLocalList } from '@/domain/common/page/list/useLocalList';
import { useUserStore } from '@/stores/user';
import type { WorkspaceAccess } from '../useWorkspaceAccess';
import { releaseApi, releaseKeys } from './api';
import { modeNames, statusNames } from './planning';
import { PlanStatusTag } from './ReleaseResult';
import type { PlanStatus, PlanSummary, ReleaseMode } from './types';

const filters = (labels: Record<string, string>) => ({
  type: 'enum' as const,
  options: Object.entries(labels).map(([value, label]) => ({ value, label })),
});

export default function ReleasePlanList({
  application,
  appName,
  access,
  active,
}: {
  application: string;
  appName: string;
  access: WorkspaceAccess;
  active: boolean;
}) {
  const user = useUserStore((state) => state.userInfo);
  const query = useQuery({
    queryKey: releaseKeys([user?.id, user?.currentOrgId]).list(application),
    queryFn: ({ signal }) => releaseApi.list(application, signal),
    enabled: active && access.plans,
    meta: { errorPresentation: 'local-initial' },
  });
  const list = useLocalList();
  const rows = (query.data ?? []).filter(
    (plan) =>
      list.matchesEnum('mode', plan.mode) &&
      list.matchesEnum('status', plan.status) &&
      [plan.name, plan.target].some(list.matches),
  );
  const columns: ColumnsType<PlanSummary> = [
    {
      title: '目标应用编码',
      dataIndex: 'target',
      width: 240,
      ellipsis: true,
      render: (target: string, plan) => (
        <Button
          type="link"
          size="small"
          title={target}
          onClick={() => access.navigation.openPlan(plan, access.savePlan)}
        >
          {target}
        </Button>
      ),
    },
    { title: '目标应用名称', dataIndex: 'name', ellipsis: true },
    {
      title: '类型',
      dataIndex: 'mode',
      width: 140,
      ellipsis: true,
      render: (mode: ReleaseMode) => modeNames[mode],
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 130,
      ellipsis: true,
      render: (status: PlanStatus) => <PlanStatusTag status={status} />,
    },
    { title: '资源数', dataIndex: 'count', width: 100, ellipsis: true },
    { title: '修改时间', dataIndex: 'updateTime', width: 185, ellipsis: true },
  ];
  const refresh = () => void query.refetch();
  return (
    <ListPage<PlanSummary>
      title="应用开发"
      rowKey="id"
      toolbarActions={[
        ...(access.savePlan
          ? [
              {
                key: 'publish',
                label: '协同发布',
                onClick: () => access.navigation.newPlan(application, 'PUBLISH', appName),
              },
            ]
          : []),
        { builtin: 'refresh' },
      ]}
      columns={columns}
      columnFeatures={{
        mode: { label: '类型', filter: filters(modeNames) },
        status: { label: '状态', filter: filters(statusNames) },
      }}
      {...list.listProps(rows)}
      quickSearchPlaceholder="搜索目标应用编码或名称"
      onRefresh={refresh}
      onRetry={refresh}
      loading={query.isFetching}
      error={getBlockingQueryError(query)}
    />
  );
}
