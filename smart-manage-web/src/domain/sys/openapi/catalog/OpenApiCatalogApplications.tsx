import { useQuery } from '@tanstack/react-query';
import { Button, Table, Tag } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { openApiPlatformApi } from '../api';
import { openApiQueryKeys } from '../queryKeys';
import type { OpenApiGrantedApplication, OpenApiReleaseSummary } from '../types';

export function OpenApiCatalogApplications({
  release,
  onClose,
}: {
  release: OpenApiReleaseSummary;
  onClose: () => void;
}) {
  const applications = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.catalogApplications(release.id),
    queryFn: ({ signal }) => openApiPlatformApi.catalogApplications(release.id, signal),
    staleTime: 0,
  });
  const error = getBlockingQueryError(applications);
  return (
    <AppModal
      open
      width={660}
      title={`已授权应用 · ${release.name} ${release.apiVersion}`}
      onCancel={onClose}
      footer={<Button onClick={onClose}>关闭</Button>}
    >
      {error ? (
        <RequestErrorState error={error} onRetry={() => void applications.refetch()} />
      ) : (
        <Table<OpenApiGrantedApplication>
          rowKey="id"
          size="small"
          loading={applications.isFetching}
          locale={{ emptyText: '暂无已授权的第三方应用' }}
          pagination={{ pageSize: 10, showSizeChanger: false, hideOnSinglePage: true }}
          dataSource={applications.data}
          columns={[
            { title: '系统编码', dataIndex: 'number', width: 180, ellipsis: true },
            { title: '系统名称', dataIndex: 'name', ellipsis: true },
            {
              title: '应用状态',
              dataIndex: 'enabled',
              width: 105,
              ellipsis: true,
              render: (enabled: boolean) => (
                <Tag color={enabled ? 'success' : 'default'}>{enabled ? '已启用' : '已停用'}</Tag>
              ),
            },
          ]}
        />
      )}
    </AppModal>
  );
}

/** 影响范围包含停用的应用，保留状态，避免把已授权数量误读为当前在线调用方数量。 */
export function OfflineImpact({
  release,
  applications,
}: {
  release: OpenApiReleaseSummary;
  applications: OpenApiGrantedApplication[];
}) {
  return (
    <>
      <div>
        {release.name} {release.apiVersion}
      </div>
      {applications.length === 0 ? (
        '当前版本暂无已授权的第三方应用。'
      ) : (
        <>
          已授权给 {applications.length} 个第三方应用，下线后这些应用将无法调用此版本。
          <details className="sm-openapi-offline-impact">
            <summary>查看已授权应用</summary>
            <ul>
              {applications.map((application) => (
                <li key={application.id}>
                  {application.name}（{application.number}）{application.enabled ? '' : ' · 已停用'}
                </li>
              ))}
            </ul>
          </details>
        </>
      )}
    </>
  );
}
