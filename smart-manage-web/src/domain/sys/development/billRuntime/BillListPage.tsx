import BillActionReport from './BillActionReport';
import { useCallback, useEffect, useEffectEvent, useRef, useState } from 'react';
import { hashKey, useQueryClient } from '@tanstack/react-query';
import { Spin } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { isStandardBillEditable } from '@/domain/common/bill/billStatus';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { PageNotice } from '@/domain/common/component/PageNotice';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { EXPORT_LIMIT, getExportLimitNotice } from '@/domain/common/dataExchange/exportLimit';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { serializeListFilters } from '@/domain/common/page/list/listQuery';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { useBillConversion } from '../billConversion/runtime/useBillConversion';
import { useBillDraw } from '../billConversion/runtime/useBillDraw';
import { invalidateRelatedBills } from '../billConversion/runtime/queryKeys';
import { billApi } from './api';
import BillExchangeActions from '../billExchange/BillExchangeActions';
import { usePrintAction } from '../billPrint/usePrintAction';
import BillTable from './BillTable';
import { billQueryKeys, masterDataRefreshKeys } from './queryKeys';
import { allowsRowAction } from './rowActions';
import type { BillRecord, PublishedBill } from './types';
import { usePublishedBill } from './usePublishedBill';
import { useBillListHandlers } from './useBillListHandlers';
import { initialConditions, listSources, listViewOf } from './listModel';
import { listRowKey } from './listPreview';
import MasterTreePanel from './MasterTreePanel';
import { ALL_NODES, useMasterTree, useTreeRange } from './masterTree';
import { arrangeActions } from './commandButtons';
import { commandsAt } from './commandModel';
import { useBillCommands, type OperationEvent } from './useBillCommands';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { useMasterActions } from './useMasterActions';
import { fieldAccessKey } from './billValues';

function canDeleteRow(row: BillRecord) {
  return (
    !row.currentInstanceId &&
    isStandardBillEditable(row.billStatus) &&
    allowsRowAction(row, 'delete')
  );
}

export default function BillListPage(props: PageComponentProps) {
  const query = usePublishedBill(props.componentKey);
  if (query.error || (query.data && !query.data.permissions.includes('listPage')))
    return (
      <RequestErrorState
        error={query.error ?? createAccessDeniedError('无权查看此对象列表')}
        onRetry={() => void query.refetch()}
      />
    );
  if (!query.data) return <Spin />;
  return (
    <BillList
      key={[
        query.data.definition.objectKey,
        query.data.orgId,
        query.data.publishedVersion,
        fieldAccessKey(query.data.definition),
      ].join(':')}
      {...props}
      published={query.data}
      refreshDefinition={query.refetch}
    />
  );
}

function BillList({
  active,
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
  const canRead = permissions.includes('detail');
  const canCreate = canRead && allow('save');
  const canImport = canCreate && permissions.includes('import');
  const canExport = canRead && permissions.includes('export');
  const master = definition.masterData;
  const canDelete = !master && allow('delete');
  const withTree = !!master && master.structure !== 'FLAT';
  const [node, setNode] = useState(ALL_NODES);
  const tree = useMasterTree(revision, active && withTree);
  const range = useTreeRange(master?.structure, tree.data?.nodes);
  const nodes = tree.data?.nodes ?? [];
  const current = nodes.find((item) => item.id === node);
  const treeKey = current?.id ?? ALL_NODES;
  const scope = range.range(treeKey);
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
    queryKey: withTree ? [...billQueryKeys.list(revision), scope] : billQueryKeys.list(revision),
    enabled: active && !error && (!withTree || !!tree.data),
    queryFn: (params) => {
      const next = invoke('查询前', () => handlers.beforeQuery(params));
      if (!next) throw new Error('列表界面插件未允许本次查询');
      return billApi.listPage(revision, { ...next, ...scope });
    },
    initialColumnFilters: () => initialConditions(view, listSources(definition)),
  });
  const selection = useListSelection(
    list.records.map((record) => ({ id: rowKey(record), record })),
    // 权限变化可能收窄可选行，旧的跨页勾选不能沿用到新的命令范围。
    {
      ...list.selectionScope,
      key: hashKey([
        list.selectionScope.key,
        canRead,
        canDelete,
        canExport,
        allow('enable'),
        allow('disable'),
      ]),
    },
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
    (ids) => {
      if (ids.length) invalidateRelatedBills(client);
      return client.invalidateQueries(
        { queryKey: billQueryKeys.lists(objectKey) },
        { throwOnError: true },
      );
    },
  );
  const open = (row: BillRecord) => {
    const allowed = invoke('打开详情前', () => handlers.beforeOpen(row));
    if (!allowed) {
      if (allowed === false)
        feedback.warning(master ? '列表界面插件已阻止打开该资料' : '列表界面插件已阻止打开该单据');
      return;
    }
    openBill(
      appNumber,
      editKey,
      row.id,
      // 同一资料会复用已打开的页签，启停后能否编辑由详情按最新状态判断。
      canCreate &&
        allowsRowAction(row, 'save') &&
        (master || isStandardBillEditable(row.billStatus))
        ? OperationType.EDIT
        : OperationType.VIEW,
      undefined,
      page,
    );
    const current = useWorkbenchStore.getState().workspaces[appNumber];
    if (current?.contentTabs.some((tab) => tab.componentKey === editKey && tab.billId === row.id))
      opened.current.set(row.id, row);
  };
  // 明细可以跨页多选，转换和删除始终按整张单据执行。混选非暂存单时禁止整批删除。
  const selected = [
    ...new Map(selection.selectedRecords.map(({ record }) => [record.id, record])).values(),
  ];
  const canRemove =
    canDelete &&
    selected.length > 0 &&
    selection.selectedRecords.every(({ record }) => canDeleteRow(record));
  const selectedBill = selected.length === 1 ? selected[0] : undefined;
  const exportNotice = canExport ? getExportLimitNotice(selected.length, list.total) : undefined;
  const loadError = (withTree && tree.error) || getBlockingQueryError(list.query);
  const readable = !master && canRead && !loadError;
  const canPrint = readable && permissions.includes('print');
  const printing = usePrintAction(
    {
      key: objectKey,
      version: publishedVersion,
      purpose: 'BILL',
      ids: selected.map((row) => row.id),
    },
    canPrint && active,
    list.query.isFetching || selected.length > 100,
  );
  const notify: OperationEvent = (event, operation, rows) => {
    const result = invoke(event, () => handlers.notify('list.' + event, operation, rows));
    if (result === false) feedback.warning('列表界面插件已阻止本次操作，请检查所选记录');
    return result === true;
  };
  const commands = useBillCommands(
    published,
    !readable || list.query.isFetching || remove.isPending,
    notify,
    selection.clearSelection,
    (failed) =>
      selection.retainFailed(
        selection.selectedRecords
          .filter(({ record }) => failed.has(record.id))
          .map((item) => item.id),
      ),
  );
  const masterActions = useMasterActions(
    published,
    notify,
    !!loadError || list.query.isFetching,
    selection.clearSelection,
  );
  const actions = masterActions(selectedBill);
  const resetScope = () => {
    list.resetPage();
    selection.clearSelection();
  };
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: objectKey,
    active,
    list: true,
    canRead:
      readable &&
      Boolean(
        definition.workflowEnabled ||
        selectedBill?.currentInstanceId ||
        list.records.some((record) => record.currentInstanceId),
      ),
    record: selectedBill,
    loadHistory: (id) => billApi.workflowRounds(objectKey, id),
    onReturn: list.onRefresh,
  });
  const draw = useBillDraw({ objectKey, active, canCreate: readable && canCreate });
  const conversion = useBillConversion({
    objectKey,
    record: selectedBill,
    records: selected,
    active,
    canRead: readable,
    pushBlocked: list.query.isFetching || !selected.every((item) => allowsRowAction(item, 'push')),
    onPushed: selection.clearSelection,
  });
  const deleteAction = (rows: BillRecord[], allowed: boolean): PermissionAction => ({
    key: 'delete',
    label: '删除',
    danger: true,
    disabled:
      !allowed || remove.isPending || commands.pending || !!loadError || list.query.isFetching,
    loading:
      remove.isPending &&
      rows.some((record) => remove.variables.some((entry) => entry.id === record.id)),
    onClick: () => {
      if (
        !allowed ||
        remove.isPending ||
        commands.pending ||
        !notify('buttonClick', 'delete', rows)
      )
        return;
      void confirm({
        type: 'delete',
        title: '删除' + name,
        description:
          formatOperationTargets(rows.map((row) => row.number)) +
          '\n只有未发起过审批的暂存单据可以删除，是否继续？',
        confirmText: '删除',
        onConfirm: async () => {
          if (!notify('beforeOperation', 'delete', rows)) return;
          const { deletedIds } = await remove.mutateAsync(rows);
          if (deletedIds.length)
            notify(
              'afterOperation',
              'delete',
              rows.filter((row) => deletedIds.includes(row.id)),
            );
        },
      });
    },
  });
  const listButtons = commandsAt(definition, 'list');
  const standard = [...actions, ...(canDelete ? [deleteAction(selected, canRemove)] : [])];
  const toolbar = arrangeActions(listButtons, standard, (item) =>
    commands.action(item, item.batchMode ? selected : selectedBill),
  );
  const defaults = standard.filter(
    (action) => !listButtons.some((item) => item.operation === action.key),
  );
  const rowButtons = commandsAt(definition, 'row').filter((item) =>
    item.operation === 'custom'
      ? commands.action(item) !== undefined
      : standard.some((action) => action.key === item.operation),
  );
  const needsCustomSelection = toolbar.some((item) => item.key.startsWith('command_'));
  const refresh = () => {
    selection.clearSelection();
    void refreshDefinition();
    if (withTree && active) tree.reload();
    list.onRefresh();
  };
  if (error) return <PageNotice notice={{ key: 'list-plugin', type: 'error', title: error }} />;
  const needsSelection = definition.plugins.some(
    (binding) => binding.enabled && binding.event === 'list.selectionChanged',
  );
  const multiSelect =
    canPrint ||
    canExport ||
    needsCustomSelection ||
    canDelete ||
    needsSelection ||
    conversion.available ||
    history.available;
  let selectMode: 'radio' | 'checkbox' | undefined;
  if (actions.length && !canExport) selectMode = 'radio';
  else if (multiSelect) selectMode = 'checkbox';
  return (
    <>
      <div className="sm-bill-origin" hidden={Boolean(history.view)}>
        <BillTable
          definition={definition}
          published={{ ...revision, orgId: published.orgId }}
          title={name}
          columnSettingsKey={componentKey + ':' + published.orgId}
          loading={list.query.isLoading || (withTree && tree.loading)}
          error={loadError}
          treePanel={
            withTree &&
            tree.data?.structure !== 'FLAT' && (
              <MasterTreePanel
                nodes={nodes}
                selected={treeKey}
                onSelect={(key) => {
                  setNode(key);
                  resetScope();
                }}
                footer={range.footer(treeKey, resetScope)}
              />
            )
          }
          onRetry={refresh}
          tableNotice={
            needsCustomSelection &&
            selected.length > 100 &&
            listButtons.some((item) => item.batchMode)
              ? {
                  key: 'command-limit',
                  title: '批量操作最多选择 100 张单据，当前已选 ' + selected.length + ' 张。',
                }
              : exportNotice
          }
          toolbarExtra={
            (canImport || canExport) && (
              <BillExchangeActions
                revision={{ ...revision, expectedOrgId: published.orgId }}
                name={name}
                canImport={canImport}
                canExport={canExport}
                exportDisabled={!!exportNotice || list.query.isFetching}
                ids={selected.map((row) => row.id)}
                params={() => {
                  const next = invoke('查询前', () =>
                    handlers.beforeQuery({
                      pageNum: 1,
                      pageSize: EXPORT_LIMIT,
                      keyword: list.keyword || undefined,
                      filters: serializeListFilters(list.columnFilters),
                      sortField: list.columnSort?.field,
                      sortOrder: list.columnSort?.order,
                    }),
                  );
                  return next ? { ...next, ...scope } : undefined;
                }}
                onImported={() => {
                  selection.clearSelection();
                  return refreshEditQueries(
                    client,
                    master ? masterDataRefreshKeys() : [billQueryKeys.lists(objectKey)],
                  );
                }}
              />
            )
          }
          open={canRead ? open : undefined}
          dataSource={list.records}
          rowKey={rowKey}
          total={list.total}
          pageNum={list.pageNum}
          pageSize={list.pageSize}
          onPageChange={list.onPageChange}
          {...list.columnQueryProps}
          onQuickSearch={list.onSearch}
          filterSummary={list.keyword ? '关键字：' + list.keyword : undefined}
          onAddNew={
            canCreate
              ? () =>
                  openNew(
                    appNumber,
                    editKey,
                    current?.enabled ? { treeNodeId: current.id } : undefined,
                    page,
                  )
              : undefined
          }
          toolbarActions={[
            { builtin: 'add' },
            ...draw.actions,
            ...defaults.filter((item) => !item.danger),
            ...toolbar,
            ...printing.actions,
            ...conversion.actions,
            ...(history.available ? history.actions : []),
            { builtin: 'refresh' },
            ...defaults.filter((item) => item.danger),
          ]}
          rowActions={
            rowButtons.length
              ? (record) =>
                  arrangeActions(
                    rowButtons,
                    [
                      ...masterActions(record),
                      ...(canDelete ? [deleteAction([record], canDeleteRow(record))] : []),
                    ],
                    (item) => commands.action(item, record),
                  )
              : undefined
          }
          onRefresh={refresh}
          selectMode={selectMode}
          selectedRowKeys={selection.selectedRowKeys}
          onSelectChange={selection.setSelectedRowKeys}
          isRowSelectable={(row) =>
            canExport ||
            canPrint ||
            conversion.available ||
            history.available ||
            needsSelection ||
            needsCustomSelection ||
            !canDelete ||
            canDeleteRow(row)
          }
        />
        {draw.dialog}
        {printing.dialog}
        {conversion.dialog}
      </div>
      {history.view}
      {history.dialog}
      {commands.report && <BillActionReport {...commands.report} />}
    </>
  );
}
