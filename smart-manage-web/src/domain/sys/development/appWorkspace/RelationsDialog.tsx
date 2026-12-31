import { useQuery } from '@tanstack/react-query';
import { Button, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { appWorkspaceApi } from './api';
import { displayVersion } from './resourceDisplay';
import type { WorkspaceRelation, WorkspaceResource } from './types';
import { kindLabels, type WorkspaceAccess } from './useWorkspaceAccess';

interface RelationsDialogProps {
  resource: WorkspaceResource;
  scope: readonly unknown[];
  applications: Map<string, string>;
  access: WorkspaceAccess;
  locate: (target: WorkspaceRelation) => void;
  close: () => void;
}

export default function RelationsDialog({
  resource,
  scope,
  applications,
  access,
  locate,
  close,
}: RelationsDialogProps) {
  const { application, kind, resourceId } = resource;
  const target = { application, kind, resourceId };
  const query = useQuery({
    queryKey: [...scope, 'relations', target],
    queryFn: ({ signal }) => appWorkspaceApi.relations(target, signal),
    meta: { errorPresentation: 'local-initial' },
    refetchOnMount: 'always',
  });
  const error = getBlockingQueryError(query);
  const rows = query.data?.filter(
    (row) => applications.has(row.application) && access.inspect(row),
  );
  const columns: ColumnsType<WorkspaceRelation> = [
    { title: '关联关系', dataIndex: 'relation', width: 278, ellipsis: true },
    {
      title: '所属应用',
      dataIndex: 'application',
      width: 158,
      ellipsis: true,
      render: (key: string) => applications.get(key),
    },
    {
      title: '类别',
      dataIndex: 'kind',
      width: 96,
      ellipsis: true,
      render: (value: WorkspaceRelation['kind']) => kindLabels[value],
    },
    {
      title: '编码',
      dataIndex: 'number',
      width: 210,
      ellipsis: true,
      render: (number: string, row) => (
        <Button type="link" size="small" title={'定位到' + row.name} onClick={() => locate(row)}>
          {number}
        </Button>
      ),
    },
    { title: '名称', dataIndex: 'name', ellipsis: true },
    {
      title: '发布版本',
      dataIndex: 'publishedVersion',
      width: 100,
      ellipsis: true,
      render: (_version, row) => displayVersion(row),
    },
  ];
  return (
    <AppModal
      title={'直接关联 · ' + resource.name}
      open
      bodyMode="fixed"
      width={1100}
      onCancel={close}
    >
      <div className="sm-app-modal-content">
        {error ? (
          <RequestErrorState error={error} onRetry={() => void query.refetch()} />
        ) : (
          <Table<WorkspaceRelation>
            size="small"
            rowKey={(row) => [row.relation, row.kind, row.resourceId].join(':')}
            columns={columns}
            dataSource={query.isFetchedAfterMount ? rows : []}
            loading={query.isFetching}
            pagination={false}
            scroll={{ x: 1060 }}
            locale={{ emptyText: '暂无可查看的直接关联' }}
          />
        )}
      </div>
    </AppModal>
  );
}
