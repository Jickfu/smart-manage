import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Flex, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useUserStore } from '@/stores/user';
import AppModal from '@/domain/common/component/AppModal';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import BillImportDialog from '../billExchange/BillImportDialog';
import { masterDataRefreshKeys } from '../billRuntime/queryKeys';
import { appWorkspaceApi } from './api';
import type { Dataset } from './initialization';
import { workspaceRoot } from './queryKeys';

interface Props {
  application: string;
  scope: readonly unknown[];
  orgId: string;
  onClose: () => void;
}

export default function WorkspaceInitialization({ application, scope, orgId, onClose }: Props) {
  const orgName = useUserStore((state) => state.userInfo?.currentOrgName);
  const client = useQueryClient();
  const [selected, setSelected] = useState<Dataset>();
  const queryKey = [...workspaceRoot, 'initialization', scope, application, orgId];
  const plan = useQuery({
    queryKey,
    queryFn: ({ signal }) => appWorkspaceApi.initialization(application, signal),
    retry: false,
    gcTime: 0,
    meta: { errorPresentation: 'local' },
  });
  const data = plan.data;
  const error =
    plan.error ??
    (data && data.orgId !== orgId
      ? createAccessDeniedError('组织已变化，请切回原组织后重试')
      : null);
  const names = new Map(data?.datasets.map((item) => [item.objectKey, item.name]));
  const columns: ColumnsType<Dataset> = [
    { title: '顺序', width: 60, render: (_value, _row, index) => index + 1 },
    { title: '名称', dataIndex: 'name', width: 136, ellipsis: true },
    { title: '编码', dataIndex: 'objectKey', width: 190, ellipsis: true },
    {
      title: '使用范围',
      width: 100,
      render: (_value, row) => (row.global ? '全局共享' : '本组织'),
    },
    {
      title: '依赖资料',
      width: 180,
      ellipsis: true,
      render: (_value, row) =>
        row.dependencies.map((key) => names.get(key) ?? key).join('、') || '—',
    },
    {
      title: '可用资料',
      width: 110,
      render: (_value, row) => (
        <Tag color={row.populated ? 'green' : 'orange'}>
          {row.populated ? '已有记录' : '暂无记录'}
        </Tag>
      ),
    },
    {
      title: '操作',
      width: 112,
      fixed: 'end',
      render: (_value, row) =>
        row.automatic ? (
          '自动编号'
        ) : (
          <Button
            type="link"
            size="small"
            disabled={!data?.enabled || plan.isFetching || data.orgId !== orgId}
            onClick={() => setSelected(row)}
          >
            初始化
          </Button>
        ),
    },
  ];
  // 打开文件后保持该版本和组织。校验与写入均由服务端重新核对，刷新清单不应悄悄切换模板。
  if (selected && !error && data?.enabled)
    return (
      <BillImportDialog
        key={selected.objectKey}
        name={selected.name}
        revision={{
          objectKey: selected.objectKey,
          publishedVersion: selected.publishedVersion,
          expectedOrgId: orgId,
        }}
        initialization={{
          check: (form) => appWorkspaceApi.checkInitialization(application, form),
          import: (form) => appWorkspaceApi.initialize(application, form),
        }}
        onImported={() =>
          refreshEditQueries(client, [
            queryKey,
            [...workspaceRoot, 'readiness'],
            ...masterDataRefreshKeys(),
          ])
        }
        onCancel={() => setSelected(undefined)}
      />
    );
  return (
    <AppModal
      title={'资料初始化 · ' + (orgName ?? orgId)}
      width={960}
      open
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>关闭</Button>
          <Button type="primary" loading={plan.isFetching} onClick={() => void plan.refetch()}>
            刷新
          </Button>
        </>
      }
    >
      <div className="sm-app-modal-content">
        {error ? (
          <RequestErrorState error={error} onRetry={() => void plan.refetch()} />
        ) : (
          <Flex vertical gap={12}>
            {data && (
              <Alert
                showIcon
                type={data.enabled ? 'info' : 'warning'}
                title={
                  !data.enabled
                    ? '应用上线后可写入资料，当前仅供核对依赖。'
                    : '按顺序准备资料，每份文件单独提交。自动编号资料请从业务列表新增或导入。'
                }
              />
            )}
            <Table<Dataset>
              size="small"
              rowKey="objectKey"
              pagination={false}
              columns={columns}
              scroll={{ x: 888 }}
              dataSource={data?.datasets}
              loading={plan.isFetching}
              locale={{ emptyText: '当前应用没有已发布的基础资料' }}
            />
          </Flex>
        )}
      </div>
    </AppModal>
  );
}
