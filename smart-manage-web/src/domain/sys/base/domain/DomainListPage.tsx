import { appQueryKeys } from '../app/queryKeys';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useQueryClient } from '@tanstack/react-query';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useState, useCallback } from 'react';
import { Tag, Button } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useEnabledMutation } from '@/domain/common/page/command/useEnabledMutation';
import { domainApi } from './api';
import { domainQueryKeys } from './queryKeys';
import type { DomainListVO } from './types';
import type { PageComponentProps } from '@/domain/common/page/types';
import DomainEditPage from './DomainEditPage';
import { domainAccess } from './permissions';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  seq: { label: '排序', filter: { type: 'number' }, sorter: true },
  enabled: {
    label: '状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '启用', value: true },
        { label: '停用', value: false },
      ],
    },
  },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
  updateTime: { label: '更新时间', filter: { type: 'date' }, sorter: true },
};

/** 领域管理列表页 */
const DomainListPage = (props: PageComponentProps) => {
  const client = useQueryClient();
  const canView = usePermissionAccess(domainAccess.prefix).can(domainAccess.permissions.detail);
  const {
    records,
    total,
    pageNum,
    pageSize,
    keyword,
    query,
    onSearch,
    onPageChange,
    onRefresh,
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    queryKey: domainQueryKeys.lists(),
    queryFn: (params) => domainApi.listPage(params),
  });
  const { selectedRowKeys, setSelectedRowKeys } = useListSelection(records, selectionScope);

  const [editId, setEditId] = useState<string | null>(null); // null = 新增
  const [modalOpen, setModalOpen] = useState(false);
  const enabledMutation = useEnabledMutation(domainApi.setEnabled, async () => {
    setSelectedRowKeys([]);
    await Promise.all([
      query.refetch(),
      client.invalidateQueries({ queryKey: appQueryKeys.domainApps() }),
    ]);
  });

  const handleOpenEdit = useCallback((id: string) => {
    setEditId(id);
    setModalOpen(true);
  }, []);

  const handleOpenAdd = useCallback(() => {
    setEditId(null);
    setModalOpen(true);
  }, []);

  const handleModalClose = useCallback(() => {
    setModalOpen(false);
  }, []);

  const columns: ColumnsType<DomainListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 180,
      render: (text, record) =>
        canView ? (
          <Button type="link" size="small" onClick={() => handleOpenEdit(record.id)}>
            {text}
          </Button>
        ) : (
          text
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name' },
    { ellipsis: true, title: '排序', dataIndex: 'seq', width: 80 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 80,
      render: (value) => (value ? <Tag color="green">启用</Tag> : <Tag color="default">停用</Tag>),
    },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 180 },
    { ellipsis: true, title: '更新时间', dataIndex: 'updateTime', width: 180 },
  ];

  return (
    <>
      <ListPage<DomainListVO>
        {...props}
        title="领域"
        access={domainAccess}
        loading={query.isLoading}
        error={getBlockingQueryError(query) as Error | null}
        onRetry={() => query.refetch()}
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        quickSearchPlaceholder="搜索编码/名称"
        filterSummary={keyword ? `关键字：${keyword}` : undefined}
        onAddNew={handleOpenAdd}
        onEnable={() => enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: true })}
        onDisable={() =>
          enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: false })
        }
        enabledCommandLoading={enabledMutation.isPending}
        onRefresh={onRefresh}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['enabled']}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        dataSource={records}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={(keys) => setSelectedRowKeys(keys)}
      />
      <DomainEditPage open={modalOpen} domainId={editId} onClose={handleModalClose} />
    </>
  );
};

export default DomainListPage;
