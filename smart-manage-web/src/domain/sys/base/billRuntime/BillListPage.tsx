import { useCallback, useEffect, useEffectEvent, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Spin } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { isStandardBillEditable } from '@/domain/common/bill/billStatus';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { PageNotice } from '@/domain/common/component/PageNotice';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { billApi } from './api';
import BillTable from './BillTable';
import { billQueryKeys } from './queryKeys';
import type { BillRecord, PublishedBill } from './types';
import { usePublishedBill } from './usePublishedBill';
import { useBillListHandlers } from './useBillListHandlers';
import { initialConditions, listSources, listViewOf } from './listModel';
import { listRowKey } from './listPreview';

export default function BillListPage(props: PageComponentProps) {
  const query = usePublishedBill(props.componentKey);
  if (query.error || (query.data && !query.data.permissions.includes('listPage')))
    return (
      <RequestErrorState
        error={query.error ?? createAccessDeniedError('无权查看此单据列表')}
        onRetry={() => void query.refetch()}
      />
    );
  if (!query.data) return <Spin />;
  return (
    <BillList
      key={[query.data.definition.objectKey, query.data.orgId, query.data.publishedVersion].join(
        ':',
      )}
      {...props}
      published={query.data}
      refreshDefinition={query.refetch}
    />
  );
}

function BillList({
  appNumber,
  componentKey,
  published,
  refreshDefinition,
}: PageComponentProps & { published: PublishedBill; refreshDefinition: () => Promise<unknown> }) {
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const openNew = useWorkbenchStore((state) => state.openAddNewTab);
  const openBill = useWorkbenchStore((state) => state.openBillTab);
  const { definition, permissions, publishedVersion } = published;
  const { objectKey, name } = definition;
  const revision = { objectKey, publishedVersion };
  const page = { objectKey, name };
  const editKey = componentKey + '/edit';
  const allow = (action: string) =>
    definition.operations.includes(action) && permissions.includes(action);
  const canCreate = permissions.includes('detail') && allow('save');
  const canDelete = allow('delete');
  const handlers = useBillListHandlers(definition);
  const feedback = useOperationFeedback();
  const [failure, setFailure] = useState<string>();
  const error = handlers.error ?? failure;
  const invoke = useCallback(<Result,>(event: string, run: () => Result) => {
    try {
      return run();
    } catch {
      // 列表处理器没有业务命令权限。失败后停用该页，避免继续使用未经处理的数据。
      setFailure('列表界面插件执行失败（' + event + '），请检查插件后重新打开列表');
      return undefined;
    }
  }, []);
  const view = listViewOf(definition);
  const detailKey = definition.entities.find((entity) => entity.id === view.detailId)?.key;
  const rowKey = (record: BillRecord) => listRowKey(record, detailKey);
  const list = useListPageQuery({
    queryKey: billQueryKeys.list(revision),
    enabled: !error,
    queryFn: (params) => {
      const next = invoke('查询前', () => handlers.beforeQuery(params));
      if (!next) throw new Error('列表界面插件未允许本次查询');
      return billApi.listPage(revision, next);
    },
    initialColumnFilters: () => initialConditions(view, listSources(definition)),
  });
  const selection = useListSelection(
    list.records.map((record) => ({ id: rowKey(record), record })),
    list.selectionScope,
  );
  const queried = useRef<number | undefined>(undefined);
  useEffect(() => {
    if (!error && list.query.isSuccess && list.query.dataUpdatedAt !== queried.current) {
      queried.current = list.query.dataUpdatedAt;
      invoke('查询后', () => handlers.afterQuery(list.records));
    }
  }, [handlers, list.query.isSuccess, list.query.dataUpdatedAt, list.records, error, invoke]);
  const tabs = useWorkbenchStore((state) => state.workspaces[appNumber]?.contentTabs);
  const opened = useRef(new Map<string, BillRecord>());
  useEffect(() => {
    for (const [id, record] of opened.current) {
      if (!tabs?.some((tab) => tab.componentKey === editKey && tab.billId === id)) {
        opened.current.delete(id);
        if (!error) invoke('关闭详情后', () => handlers.afterClose(record));
      }
    }
  }, [tabs, handlers, editKey, error, invoke]);
  const lastSelection = useRef('');
  const selectionChanged = useEffectEvent(() => {
    if (!error)
      invoke('选择变化', () =>
        handlers.selectionChanged(selection.selectedRecords.map((item) => item.record)),
      );
  });
  useEffect(() => {
    const key = selection.selectedIds.join(',');
    if (key !== lastSelection.current) {
      lastSelection.current = key;
      selectionChanged();
    }
  }, [selection.selectedIds]);
  const remove = useIndividualDeleteMutation(
    (row: BillRecord) => billApi.delete(revision, row),
    (ids) =>
      selection.retainFailed(
        selection.selectedRecords
          .filter((item) => ids.includes(item.record.id))
          .map((item) => item.id),
      ),
    (id) => billQueryKeys.detail(revision, id),
    () =>
      client.invalidateQueries(
        { queryKey: billQueryKeys.lists(objectKey) },
        { throwOnError: true },
      ),
  );
  const open = (row: BillRecord) => {
    const allowed = invoke('打开详情前', () => handlers.beforeOpen(row));
    if (!allowed) {
      if (allowed === false) feedback.warning('列表界面插件已阻止打开该单据');
      return;
    }
    openBill(
      appNumber,
      editKey,
      row.id,
      canCreate && isStandardBillEditable(row.billStatus) ? OperationType.EDIT : OperationType.VIEW,
      undefined,
      page,
    );
    const current = useWorkbenchStore.getState().workspaces[appNumber];
    if (current?.contentTabs.some((tab) => tab.componentKey === editKey && tab.billId === row.id))
      opened.current.set(row.id, row);
  };
  const deleteSelected = () => {
    // 明细行可以分别勾选，但删除始终按单据去重并核对单头版本。
    const selected = [
      ...new Map(selection.selectedRecords.map(({ record }) => [record.id, record])).values(),
    ];
    if (!selected.length) return;
    void confirm({
      type: 'delete',
      title: '删除' + name,
      description:
        formatOperationTargets(selected.map((row) => row.number)) +
        '\n只有暂存状态的单据可以删除，是否继续？',
      confirmText: '删除',
      onConfirm: () => remove.mutateAsync(selected),
    });
  };
  const refresh = () => {
    selection.clearSelection();
    void refreshDefinition();
    list.onRefresh();
  };
  if (error) return <PageNotice notice={{ key: 'list-plugin', type: 'error', title: error }} />;
  const needsSelection = definition.plugins.some(
    (binding) => binding.enabled && binding.event === 'list.selectionChanged',
  );
  return (
    <BillTable
      definition={definition}
      published={{ ...revision, orgId: published.orgId }}
      title={name}
      columnSettingsKey={componentKey + ':' + published.orgId}
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={refresh}
      open={permissions.includes('detail') ? open : undefined}
      dataSource={list.records}
      rowKey={rowKey}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      onPageChange={list.onPageChange}
      {...list.columnQueryProps}
      onQuickSearch={list.onSearch}
      filterSummary={list.keyword ? '关键字：' + list.keyword : undefined}
      onAddNew={canCreate ? () => openNew(appNumber, editKey, undefined, page) : undefined}
      onDelete={canDelete ? deleteSelected : undefined}
      onRefresh={refresh}
      selectMode={canDelete || needsSelection ? 'checkbox' : undefined}
      selectedRowKeys={selection.selectedRowKeys}
      onSelectChange={selection.setSelectedRowKeys}
      isRowSelectable={(row) => !canDelete || isStandardBillEditable(row.billStatus)}
    />
  );
}
