import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo, useRef, useState } from 'react';
import { Alert, Button, Empty, Space, Splitter, Table, Tag, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useConsoleExecution } from '../common/useConsoleExecution';
import ExecutionReceipt from '../common/ExecutionReceipt';
import type { PageComponentProps } from '@/domain/common/page/types';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { sqlApi } from './api';
import { sqlAccess } from './permissions';
import SqlEditor from './SqlEditor';
import type { SqlEditorRef } from './SqlEditor';
import SqlCatalogBrowser from './SqlCatalogBrowser';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import './sqlConsole.css';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

const DEFAULT_SQL = 'SELECT current_database() AS database_name, now() AS server_time;';

function requiresConfirmation(sqlText: string) {
  // WITH 的主语句可能是写入；SELECT INTO 会新建表。不确定时确认原选区。
  return !/^\s*select\b/i.test(sqlText) || /\binto\b/i.test(sqlText);
}

function displayValue(value: unknown) {
  if (value === null) return <Tag>NULL</Tag>;
  if (typeof value === 'object') return JSON.stringify(value);
  return String(value);
}

export default function SqlConsolePage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const [sqlText, setSqlText] = useState(DEFAULT_SQL);
  const editorRef = useRef<SqlEditorRef>(null);
  const { can, loading: permissionLoading } = usePermissionAccess(sqlAccess.prefix);
  const canBrowseCatalog = can(sqlAccess.permissions.catalog);
  const executeMutation = useConsoleExecution(sqlApi.execute);
  const receipt = executeMutation.data;
  const result = receipt?.result;
  const execute = (candidate: string) => {
    if (!candidate.trim()) {
      feedback.warning('请先选中要执行的 SQL，再点击执行或按 Ctrl + E');
      return;
    }
    if (permissionLoading || !can(sqlAccess.permissions.execute) || executeMutation.isPending)
      return;
    if (!requiresConfirmation(candidate)) {
      executeMutation.mutate(candidate);
      return;
    }
    void confirmOperation({
      type: 'destructive',
      title: '确认执行写入或结构变更 SQL？',
      description: '该操作可能修改数据库。多条语句仅允许纯 INSERT，并会在同一事务中执行。',
      confirmText: '确认执行',
      // 确认只绑定此刻选中的 SQL，执行期间锁定确认框。
      onConfirm: () => executeMutation.mutateAsync(candidate),
    });
  };
  const tableColumns = useMemo<ColumnsType<unknown[]>>(
    () =>
      (result?.columns ?? []).map((column, columnIndex) => ({
        title: (
          <div
            className="sm-sql-column-title"
            title={[column.typeName, column.comment].filter(Boolean).join(' · ')}
          >
            <span>{column.label}</span>
            {column.comment && <small>{column.comment}</small>}
          </div>
        ),
        key: column.key,
        width: 180,
        ellipsis: true,
        render: (_value, record) => displayValue(record[columnIndex]),
      })),
    [result],
  );
  const appendSql = (sql: string) => {
    setSqlText((current) => `${current.trimEnd()}${current.trim() ? '\n\n' : ''}${sql}`);
  };
  const workspace = (
    <Splitter
      orientation="vertical"
      className={canBrowseCatalog ? 'sm-sql-workspace-splitter' : 'sm-sql-console-splitter'}
    >
      <Splitter.Panel defaultSize="45%" min={180}>
        <section className="sm-sql-console-panel">
          <SqlEditor ref={editorRef} value={sqlText} onChange={setSqlText} onExecute={execute} />
        </section>
      </Splitter.Panel>
      <Splitter.Panel min={180}>
        <section className="sm-sql-console-panel sm-sql-result-panel">
          <div className="sm-sql-result-summary">
            <Typography.Text strong>执行结果</Typography.Text>
            {result && (
              <Space wrap>
                <Tag color={result.type === 'ERROR' ? 'error' : 'success'}>{result.type}</Tag>
                <span>
                  {result.type === 'DML' ? '影响 ' : ''}
                  {result.rowCount} 行
                </span>
                {result.type === 'DML' && result.columns && (
                  <span>展示 {result.returnedRows} 行</span>
                )}
                <span>{result.executeDuration} ms</span>
                {result.statementCount > 1 && <span>{result.statementCount} 条语句</span>}
              </Space>
            )}
            {receipt && (
              <ExecutionReceipt
                requestId={receipt.requestId}
                appNumber={props.appNumber}
                detailKey={componentKeys.sqlLogDetail}
                find={
                  can(sqlAccess.permissions.listPage) && can(sqlAccess.permissions.detail)
                    ? sqlApi.listPage
                    : undefined
                }
              />
            )}
          </div>
          {receipt && !result ? (
            <Alert
              type="warning"
              showIcon
              title="执行结果待核实"
              description="未收到可靠结果，请先查看执行记录并核实数据，请勿直接重跑。"
            />
          ) : result?.columns ? (
            <>
              {result.truncated && (
                <Alert type="warning" showIcon title={`${result.message}，结果已截断`} />
              )}
              <Table<unknown[]>
                className="sm-sql-result-table"
                size="small"
                rowKey={(_record, index) => String(index)}
                columns={tableColumns}
                dataSource={result.rows ?? []}
                pagination={false}
                sticky
                scroll={{ x: 'max-content', y: 1 }}
              />
            </>
          ) : result ? (
            <Alert
              type={result.type === 'ERROR' ? 'error' : 'success'}
              showIcon
              title={result.message || '执行完成'}
              description={
                result.statementRowCounts && result.statementRowCounts.length > 1
                  ? `各语句影响行数：${result.statementRowCounts.join('、')}`
                  : undefined
              }
            />
          ) : (
            <Empty
              description={executeMutation.isPending ? '正在执行 SQL' : '执行 SQL 后在此查看结果'}
            />
          )}
        </section>
      </Splitter.Panel>
    </Splitter>
  );
  return (
    <EditPageShell
      title="SQL 控制台"
      notice={{
        key: 'sql-selection',
        title: '请先选中要执行的 SQL，再点击执行或按 Ctrl + E；未选中时不会执行。',
      }}
      loading={permissionLoading}
      actions={
        <>
          {can(sqlAccess.permissions.execute) && (
            <Button
              type="primary"
              loading={executeMutation.isPending}
              onClick={() => execute(editorRef.current?.getExecutableSql() ?? '')}
            >
              执行
            </Button>
          )}
          <Button
            danger
            disabled={executeMutation.isPending}
            onClick={() =>
              void confirmOperation({
                type: 'destructive',
                title: '确认清空 SQL？',
                description: '清空后当前编辑内容和执行结果将无法恢复。',
                confirmText: '确认清空',
                onConfirm: () => {
                  setSqlText('');
                  executeMutation.reset();
                },
              })
            }
          >
            清空
          </Button>
        </>
      }
    >
      {permissionLoading ? null : canBrowseCatalog ? (
        <Splitter className="sm-sql-console-splitter">
          <Splitter.Panel defaultSize={360} min={280} max={560}>
            <SqlCatalogBrowser onAppendSql={appendSql} />
          </Splitter.Panel>
          <Splitter.Panel min={480}>{workspace}</Splitter.Panel>
        </Splitter>
      ) : (
        workspace
      )}
    </EditPageShell>
  );
}
