import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Empty, Select, Space, Splitter, Tag, Typography } from 'antd';
import { useInfiniteQuery } from '@tanstack/react-query';
import { useConsoleExecution } from '../common/useConsoleExecution';
import ExecutionReceipt from '../common/ExecutionReceipt';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { scriptApi } from './api';
import { scriptAccess } from './permissions';
import { scriptQueryKeys } from './queryKeys';
import ScriptEditor from '@/domain/common/component/script/ScriptEditor';
import type { ScriptEditorRef } from '@/domain/common/component/script/ScriptEditor';
import {
  scriptResultLabels,
  scriptStatusColors,
  scriptStatusLabels,
  type ScriptTransactionMode,
} from './types';
import { scriptTemplates } from './scriptTemplates';
import './scriptConsole.css';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

const DEFAULT_SCRIPT = `console.log('Hello Smart Manage');
return { success: true };`;

const HELP_COMPONENT_KEY = componentKeys.scriptHelp;

export default function ScriptConsolePage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const openCustomTab = useWorkbenchStore((state) => state.openCustomTab);
  const editorRef = useRef<ScriptEditorRef>(null);
  const { can } = usePermissionAccess(scriptAccess.prefix);
  const [content, setContent] = useState(DEFAULT_SCRIPT);
  const [scriptId, setScriptId] = useState<string>();
  const [pendingId, setPendingId] = useState<string>();
  const detailRequest = useRef<AbortController | undefined>(undefined);
  const [transactionMode, setTransactionMode] = useState<ScriptTransactionMode>('ATOMIC');
  const canLoad = can(scriptAccess.permissions.listPage) && can(scriptAccess.permissions.detail);
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  useEffect(() => {
    const timer = window.setTimeout(() => setKeyword(search.trim()), 250);
    return () => window.clearTimeout(timer);
  }, [search]);
  const scriptListQuery = useInfiniteQuery({
    queryKey: scriptQueryKeys.options(keyword),
    queryFn: ({ pageParam }) => scriptApi.listPage({ pageNum: pageParam, pageSize: 30, keyword }),
    initialPageParam: 1,
    getNextPageParam: (page) =>
      page.pageNum * page.pageSize < page.total ? page.pageNum + 1 : undefined,
    enabled: canLoad,
  });
  const executeMutation = useConsoleExecution(scriptApi.execute);
  const receipt = executeMutation.data;
  const result = receipt?.result;
  const savedOptions = useMemo(() => {
    // 远程分页期间脚本可能被更新并改变排序，按 ID 合并跨页重复项。
    const scripts = new Map<string, string>();
    for (const page of scriptListQuery.data?.pages ?? []) {
      for (const script of page.records)
        scripts.set(script.id, script.number + ' · ' + script.name);
    }
    return Array.from(scripts, ([value, label]) => ({ value, label }));
  }, [scriptListQuery.data]);

  useEffect(() => () => detailRequest.current?.abort(), []);

  // 载入期间仍可编辑或替换脚本。只有当前请求能覆盖正文和已载入的脚本 ID。
  const cancelLoad = () => {
    detailRequest.current?.abort();
    detailRequest.current = undefined;
    setPendingId(undefined);
  };

  const replaceScript = (text: string, id?: string) => {
    setContent(text);
    setScriptId(id);
    executeMutation.reset();
  };

  const loadScript = async (id?: string) => {
    cancelLoad();
    if (!id) {
      setScriptId(undefined);
      return;
    }
    const controller = new AbortController();
    detailRequest.current = controller;
    setPendingId(id);
    try {
      const detail = await scriptApi.detail(id, controller.signal);
      if (!controller.signal.aborted) replaceScript(detail.content, id);
    } catch (error) {
      if (!controller.signal.aborted) feedback.fromError(error, '脚本加载失败');
    } finally {
      if (!controller.signal.aborted) {
        detailRequest.current = undefined;
        setPendingId(undefined);
      }
    }
  };

  const execute = (candidate: string) => {
    if (!can(scriptAccess.permissions.execute) || pendingId || executeMutation.isPending) return;
    if (!candidate.trim()) {
      feedback.warning('请输入要执行的脚本');
      return;
    }
    void confirmOperation({
      type: 'destructive',
      title:
        transactionMode === 'ATOMIC' ? '确认以原子事务执行脚本？' : '确认以非事务模式执行脚本？',
      description:
        transactionMode === 'ATOMIC'
          ? '加入当前 Spring 事务的数据库操作将在失败时回滚；独立事务、异步任务和外部副作用无法回滚。'
          : '脚本失败时，已经完成的数据库操作或外部副作用可能不会回滚。',
      confirmText: '确认执行',
      onConfirm: () =>
        executeMutation.mutateAsync({ scriptId, content: candidate.trim(), transactionMode }),
    });
  };

  return (
    <EditPageShell
      title="脚本控制台"
      notice={{
        key: 'script-selection',
        title: '点击执行或按 Ctrl + E 时，有选区只执行选中内容，无选区执行全部脚本。',
      }}
      loading={false}
      actions={
        <Space wrap size={6}>
          <Select
            className="sm-script-console-mode"
            disabled={executeMutation.isPending}
            value={transactionMode}
            options={[
              { value: 'ATOMIC', label: '原子事务' },
              { value: 'NON_ATOMIC', label: '非事务（高风险）' },
            ]}
            onChange={setTransactionMode}
          />
          <Select
            className="sm-script-console-template"
            disabled={executeMutation.isPending}
            placeholder="载入示例模板"
            value={undefined}
            options={scriptTemplates.map((template) => ({
              value: template.key,
              label: template.name,
            }))}
            onChange={(templateKey) => {
              const template = scriptTemplates.find((item) => item.key === templateKey);
              if (!template) return;
              void confirmOperation({
                type: 'warning',
                title: `载入“${template.name}”模板？`,
                description: '当前编辑器内容将被模板替换，已保存的脚本不会受到影响。',
                confirmText: '确认载入',
                onConfirm: () => {
                  cancelLoad();
                  replaceScript(template.content);
                },
              });
            }}
          />
          {canLoad && (
            <Select
              allowClear
              disabled={executeMutation.isPending}
              showSearch={{ filterOption: false, onSearch: setSearch }}
              onOpenChange={(open) => {
                if (!open) setSearch('');
              }}
              onPopupScroll={(event) => {
                const target = event.currentTarget;
                if (
                  target.scrollHeight - target.scrollTop - target.clientHeight < 80 &&
                  scriptListQuery.hasNextPage &&
                  !scriptListQuery.isFetching
                ) {
                  void scriptListQuery.fetchNextPage();
                }
              }}
              className="sm-script-console-saved"
              placeholder="加载已保存脚本"
              loading={scriptListQuery.isFetching || Boolean(pendingId)}
              value={pendingId ?? scriptId}
              options={savedOptions}
              onChange={loadScript}
            />
          )}
          {can(scriptAccess.permissions.execute) && (
            <Button
              type="primary"
              danger
              disabled={Boolean(pendingId)}
              loading={executeMutation.isPending}
              onClick={() => execute(editorRef.current?.getExecutableScript() ?? '')}
            >
              执行
            </Button>
          )}
          {can(scriptAccess.permissions.execute) && (
            <Button
              type="primary"
              onClick={() => {
                openCustomTab(props.appNumber, HELP_COMPONENT_KEY);
              }}
            >
              使用帮助
            </Button>
          )}
          <Button
            danger
            disabled={executeMutation.isPending}
            onClick={() =>
              void confirmOperation({
                type: 'destructive',
                title: '确认清空脚本？',
                description: '清空后当前编辑内容和执行结果将无法恢复。',
                confirmText: '确认清空',
                onConfirm: () => {
                  cancelLoad();
                  replaceScript('');
                },
              })
            }
          >
            清空
          </Button>
        </Space>
      }
    >
      <Splitter orientation="horizontal" className="sm-script-console-splitter">
        <Splitter.Panel defaultSize="55%" min={320}>
          <section className="sm-script-console-panel">
            <ScriptEditor
              ref={editorRef}
              value={content}
              onChange={(text) => {
                cancelLoad();
                setContent(text);
              }}
              disabled={executeMutation.isPending}
              onExecute={
                pendingId || executeMutation.isPending || !can(scriptAccess.permissions.execute)
                  ? undefined
                  : execute
              }
            />
          </section>
        </Splitter.Panel>
        <Splitter.Panel min={280}>
          <section className="sm-script-console-panel sm-script-result-panel">
            <div className="sm-script-result-summary">
              <Typography.Text strong>执行结果</Typography.Text>
              {result && (
                <Space wrap>
                  <Tag color={scriptStatusColors[result.status]}>
                    {scriptStatusLabels[result.status]}
                  </Tag>
                  <Tag>{scriptResultLabels[result.transactionResult]}</Tag>
                  <span>{result.executeDuration} ms</span>
                </Space>
              )}
              {receipt && (
                <ExecutionReceipt
                  requestId={receipt.requestId}
                  appNumber={props.appNumber}
                  detailKey={componentKeys.scriptLogDetail}
                  find={
                    can(scriptAccess.permissions.logList) && can(scriptAccess.permissions.logDetail)
                      ? scriptApi.logListPage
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
            ) : result ? (
              <div className="sm-script-result-content">
                {result.auditFailed && (
                  <Alert
                    type="error"
                    showIcon
                    title="执行记录更新失败"
                    description="请保留本次结果和请求标识，核实业务数据，请勿直接重跑。"
                  />
                )}
                {result.errorMessage && <Alert type="error" showIcon title={result.errorMessage} />}
                {result.truncated && (
                  <Alert type="warning" showIcon title="输出超过系统限制，已截断" />
                )}
                <pre>{result.output || '脚本执行完成，无输出。'}</pre>
              </div>
            ) : (
              <Empty
                description={executeMutation.isPending ? '正在执行脚本' : '执行脚本后在此查看结果'}
              />
            )}
          </section>
        </Splitter.Panel>
      </Splitter>
    </EditPageShell>
  );
}
