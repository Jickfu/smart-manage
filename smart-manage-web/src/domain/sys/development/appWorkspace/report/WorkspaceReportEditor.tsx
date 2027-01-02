import { useEffect, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Flex, Spin, Tag, Typography } from 'antd';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshAppQueries } from '@/domain/sys/base/app/appMutationKeys';
import { appSolutionKeys } from '../../appSolution/queryKeys';
import { publicationKeys } from '../../billDesign/publicationKeys';
import type { ReportCatalog } from '../../report/types';
import { appWorkspaceApi } from '../api';
import { workspaceRoot } from '../queryKeys';
import type { WorkspaceAccess } from '../useWorkspaceAccess';
import { useWorkspaceGroup } from '../useWorkspaceGroup';
import type { WorkspaceEditor } from '../useWorkspaceNavigation';
import { emptyReport, homeIssue, reportIssue, type Draft } from './designModel';
import HomeFields from './HomeFields';
import OutputDesignFiles from '../../delivery/OutputDesignFiles';
import DraftRecovery from '../../delivery/DraftRecovery';
import ReportFields from './ReportFields';

interface Props {
  editor: WorkspaceEditor;
  access: WorkspaceAccess['reports'];
  active: boolean;
  scope: readonly unknown[];
  onEditing: (dirty: boolean) => void;
  onClose: () => void;
  targetVersion?: number;
  managed?: boolean;
}

export default function WorkspaceReportEditor(props: Props) {
  const { access, active, scope, editor, onClose } = props;
  const { application } = editor;
  const home = editor.kind === 'HOME';
  const key = [...scope, 'reportDesign', application];
  const id = editor.kind === 'REPORT' ? editor.id : undefined;
  const allowed = home ? access.home : id ? access.read : access.catalog && access.save;
  const catalog = useQuery({
    queryKey: [...key, 'catalog'],
    queryFn: ({ signal }) => appWorkspaceApi.reportCatalog(application, signal),
    enabled: active && allowed && access.catalog,
    gcTime: 0,
    staleTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const design = useQuery<Draft>({
    queryKey: [...key, editor.kind, id],
    queryFn: async ({ signal }) =>
      home
        ? { kind: 'HOME', ...(await appWorkspaceApi.homeLayout(application, signal)) }
        : { kind: 'REPORT', ...(await appWorkspaceApi.report(application, id!, signal)) },
    enabled: active && allowed && (home || !!id),
    gcTime: 0,
    staleTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const title = home ? '首页编排' : '报表设计';
  if (!allowed) return null;
  const error = getBlockingQueryError(catalog) ?? getBlockingQueryError(design);
  const loading = isInitialQueryPending(catalog, design);
  const sources = catalog.data?.sources ?? [];
  const source =
    editor.kind === 'REPORT' && editor.sourceKey
      ? sources.find((item) => item.objectKey === editor.sourceKey)
      : sources.length === 1
        ? sources[0]
        : undefined;
  const initial = home || id ? design.data : emptyReport(application, source);
  const moved =
    props.targetVersion !== undefined &&
    initial &&
    initial.publishedVersion !== props.targetVersion;
  if (error || loading || !initial || moved) {
    const pending = error ? (
      <RequestErrorState
        error={error}
        onRetry={() => {
          if (catalog.error) void catalog.refetch();
          if (design.error) void design.refetch();
        }}
      />
    ) : (
      <Spin />
    );
    return (
      <AppModal
        open
        title={title}
        width={800}
        onCancel={onClose}
        footer={<Button onClick={onClose}>关闭</Button>}
      >
        {moved ? (
          <Typography.Text type="warning">资源已换版，请返回原任务重新核对</Typography.Text>
        ) : (
          pending
        )}
      </AppModal>
    );
  }
  return (
    <DesignDialog
      {...props}
      title={title}
      initial={initial}
      catalog={access.catalog ? catalog.data : undefined}
    />
  );
}

function DesignDialog({
  managed,
  title,
  initial,
  catalog,
  editor,
  access,
  onEditing,
  onClose,
}: Props & {
  title: string;
  initial: Draft;
  catalog?: ReportCatalog;
}) {
  const { application } = editor;
  const [saved, setSaved] = useState(initial);
  const [local, setLocal] = useState<Draft>();
  const draft = local ?? saved;
  const canSave = !!catalog && (draft.kind === 'REPORT' ? access.save : access.saveHome);
  const canPublish = !managed && (draft.kind === 'REPORT' ? access.publish : access.publishHome);
  const client = useQueryClient();
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const group = useWorkspaceGroup(
    editor.kind === 'REPORT' && !saved.version ? editor : undefined,
    !canSave,
  );
  const mutation = useCommandMutation({
    mutationFn: async (operation: 'save' | 'publish'): Promise<Draft> => {
      const publish = operation === 'publish';
      if (draft.kind === 'REPORT') {
        const definition = {
          ...draft.definition,
          name: draft.definition.name.trim(),
          unit: draft.definition.unit?.trim() || undefined,
        };
        const result = publish
          ? await appWorkspaceApi.publishReport(application, draft.id!, draft.version)
          : await appWorkspaceApi.saveReport({
              ...(draft.id
                ? { id: draft.id, version: draft.version }
                : { workspaceGroupId: group.id }),
              definition,
            });
        return { kind: 'REPORT', ...result };
      }
      const definition = {
        cards: draft.definition.cards.map((card) => ({ ...card, title: card.title.trim() })),
      };
      const result = publish
        ? await appWorkspaceApi.publishHomeLayout(application, draft.version)
        : await appWorkspaceApi.saveHomeLayout(application, draft.version, definition);
      return { kind: 'HOME', ...result };
    },
    onSuccess: async (result, operation) => {
      // 服务器返回是下次写入的版本依据。保留当前快照，目录刷新不得替换未保存的输入。
      setSaved(result);
      setLocal(undefined);
      const published = operation === 'publish';
      feedback.success(published ? '发布成功' : '草稿已保存');
      await refreshAppQueries(client, [
        workspaceRoot,
        appSolutionKeys.catalog(),
        appSolutionKeys.details(),
        ...(published ? publicationKeys([]) : []),
      ]);
    },
  });
  const [pendingImport, setPendingImport] = useState<File>();
  const busy = mutation.isPending || !!pendingImport;
  const dirty = !!local;
  useEffect(() => {
    onEditing(dirty || busy);
    return () => onEditing(false);
  }, [dirty, busy, onEditing]);
  function close() {
    if (busy) return;
    if (!dirty) {
      onClose();
      return;
    }
    void confirm({
      type: 'warning',
      title: '放弃未保存的修改？',
      description: '已保存的草稿保持不变。',
      confirmText: '放弃修改',
      onConfirm: onClose,
    });
  }
  function save() {
    if (!canSave || !catalog || !dirty || busy) return;
    const issue =
      draft.kind === 'REPORT'
        ? reportIssue(draft.definition, catalog)
        : homeIssue(draft.definition, catalog);
    if (issue) {
      feedback.warning(issue);
      return;
    }
    mutation.mutate('save');
  }
  const publishable = !dirty && saved.changed && !!saved.version;
  function publish() {
    if (!canPublish || !publishable || busy) return;
    const description =
      draft.kind === 'REPORT'
        ? '发布“' +
          draft.definition.name +
          '”后，将按新定义查询报表和已引用该报表的首页卡片。请在菜单编排中核对入口及授权。'
        : draft.definition.cards.length
          ? '将当前布局应用到没有专属首页的工作台。用户只能查看有权限的报表。'
          : '发布空布局会移除所有报表卡片，保留快速发起。';
    void confirm({
      type: 'warning',
      title: draft.kind === 'REPORT' ? '发布报表' : '发布首页',
      description,
      confirmText: '确认发布',
      onConfirm: () => mutation.mutateAsync('publish').then(() => undefined),
    });
  }
  return (
    <AppModal
      open
      title={title + ' · ' + application}
      width={draft.kind === 'REPORT' ? 920 : 1010}
      headerExtra={
        draft.kind === 'REPORT' && (
          <OutputDesignFiles
            pending={pendingImport}
            onSelect={setPendingImport}
            kind="report"
            verifyExport={async (signal) => {
              if (!draft.id) {
                await appWorkspaceApi.reportCatalog(application, signal);
                return true;
              }
              const current = await appWorkspaceApi.report(application, draft.id, signal);
              return (
                current.version === saved.version &&
                current.publishedVersion === saved.publishedVersion
              );
            }}
            application={application}
            model={draft.definition}
            canImport={canSave && !draft.id && !dirty}
            disabled={busy}
            onLoad={(definition) => setLocal({ ...draft, definition })}
          />
        )
      }
      bodyMode="fixed"
      closeDisabled={busy}
      onCancel={close}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            关闭
          </Button>
          {canSave && (
            <Button
              type={dirty ? 'primary' : 'default'}
              disabled={!dirty || busy}
              loading={mutation.isPending && mutation.variables === 'save'}
              onClick={save}
            >
              保存草稿
            </Button>
          )}
          {canPublish && (
            <Button
              type={dirty ? 'default' : 'primary'}
              disabled={!publishable || busy}
              loading={mutation.isPending && mutation.variables === 'publish'}
              onClick={publish}
            >
              发布
            </Button>
          )}
        </>
      }
    >
      <Flex vertical gap="middle" className="sm-app-modal-content">
        <Flex align="center" gap="small" wrap>
          <Tag color={saved.publishedVersion ? 'success' : 'default'}>
            {saved.publishedVersion ? '已发布 V' + saved.publishedVersion : '未发布'}
          </Tag>
          {dirty ? (
            <Typography.Text type="warning">有未保存的修改</Typography.Text>
          ) : (
            saved.changed && <Typography.Text type="secondary">草稿待发布</Typography.Text>
          )}
          {group.choice}
        </Flex>
        {saved.changed &&
          saved.publishedVersion > 0 &&
          (saved.kind === 'REPORT' && saved.id ? (
            <DraftRecovery
              saved={saved}
              dirty={dirty}
              disabled={busy}
              read={(signal) => appWorkspaceApi.report(application, saved.id!, signal)}
              backup={{
                name: saved.definition.reportKey + '.report.json',
                content: (definition) => ({ definition }),
              }}
              restore={canSave ? (definition) => setLocal({ ...saved, definition }) : undefined}
            />
          ) : (
            saved.kind === 'HOME' && (
              <DraftRecovery
                saved={saved}
                dirty={dirty}
                disabled={busy}
                read={(signal) => appWorkspaceApi.homeLayout(application, signal)}
                backup={{
                  name: application + '.home.json',
                  content: (definition) => ({ definition }),
                }}
                restore={canSave ? (definition) => setLocal({ ...saved, definition }) : undefined}
              />
            )
          ))}
        {draft.kind === 'REPORT' ? (
          <ReportFields
            model={draft.definition}
            saved={!!draft.id}
            application={application}
            sources={catalog?.sources}
            disabled={!canSave || busy}
            onChange={(definition) => setLocal({ ...draft, definition })}
          />
        ) : (
          <HomeFields
            model={draft.definition}
            application={application}
            catalog={catalog}
            disabled={!canSave || busy}
            onChange={(definition) => setLocal({ ...draft, definition })}
          />
        )}
      </Flex>
    </AppModal>
  );
}
