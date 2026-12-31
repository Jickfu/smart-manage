import { useState } from 'react';
import { Spin } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import {
  ExchangeButtons,
  type DataExportLayout,
} from '@/domain/common/dataExchange/DataExchangeActions';
import { useArtifactExport } from '@/domain/common/dataExchange/useArtifactExport';
import { useUserStore } from '@/stores/user';
import { billExchangeApi } from './api';
import BillImportDialog from './BillImportDialog';
import ColumnMappingDialog from './ColumnMappingDialog';
import type { ExportScope, ExchangeRevision, ExchangeColumn, ImportTarget } from './types';
import { useExchangeColumns } from './useExchangeColumns';

interface ExchangeProps extends ImportTarget {
  canImport: boolean;
  canExport: boolean;
  params: ExportScope | (() => ExportScope | undefined);
  ids?: string[];
  exportDisabled?: boolean;
}

type Selection = { params: ExportScope; ids?: string[]; layout: DataExportLayout };

function ExportDialog({
  revision,
  name,
  selection,
  onCancel,
  onApply,
}: {
  revision: ExchangeRevision;
  name: string;
  selection: Selection;
  onCancel: () => void;
  onApply: (columns: ExchangeColumn[]) => void;
}) {
  const { layout, ids } = selection;
  const query = useExchangeColumns(revision, layout);
  const tip = ids?.length ? '已选 ' + ids.length + ' 条' : '当前筛选结果';
  const title =
    name +
    ' · ' +
    (layout === 'IMPORT_TEMPLATE' ? '按导入模板导出' : '按导出模板导出') +
    '（' +
    tip +
    '）';
  return query.error || !query.data || !query.isFetchedAfterMount ? (
    <AppModal open title={title} width={972} onCancel={onCancel}>
      {query.error ? (
        <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <Spin />
      )}
    </AppModal>
  ) : (
    <ColumnMappingDialog
      title={title}
      columns={query.data.columns}
      maxColumns={query.data.maxColumns}
      submitLabel="导出"
      onCancel={onCancel}
      onApply={onApply}
    />
  );
}

function Commands({
  revision,
  name,
  canImport,
  canExport,
  params,
  ids,
  exportDisabled,
  onImported,
}: ExchangeProps) {
  const [importing, setImporting] = useState(false);
  const [selection, setSelection] = useState<Selection>();
  const task = useArtifactExport(billExchangeApi.export, name + '导出完成');
  return (
    <>
      <ExchangeButtons
        showImport={canImport}
        showExport={canExport}
        exporting={task.isPending}
        onRetryDownload={task.retryDownload}
        exportDisabled={exportDisabled}
        onImport={() => setImporting(true)}
        onExport={(layout) => {
          // 打开模板设置时固定勾选与查询条件，避免后台刷新后导出范围意外扩大。
          const scope = typeof params === 'function' ? params() : params;
          if (scope) setSelection({ layout, params: scope, ids: ids?.length ? ids : undefined });
        }}
      />
      {canImport && importing && (
        <BillImportDialog
          revision={revision}
          name={name}
          onImported={onImported}
          onCancel={() => setImporting(false)}
        />
      )}
      {canExport && selection && (
        <ExportDialog
          revision={revision}
          name={name}
          selection={selection}
          onCancel={() => setSelection(undefined)}
          onApply={(columns) => {
            setSelection(undefined);
            task.mutate({
              ...selection.params,
              ids: selection.ids,
              ...revision,
              layout: selection.layout,
              columns,
            });
          }}
        />
      )}
    </>
  );
}

export default function BillExchangeActions(props: ExchangeProps) {
  const { revision, canImport, canExport } = props;
  const user = useUserStore((state) => state.userInfo);
  const orgId = user?.currentOrgId;
  if ((!canImport && !canExport) || orgId !== revision.expectedOrgId) return null;
  return (
    <Commands
      key={[
        revision.objectKey,
        revision.publishedVersion,
        user?.id,
        orgId,
        canImport,
        canExport,
      ].join(':')}
      {...props}
    />
  );
}
