import { useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { Alert, Button, Flex, Form, Spin, Tag, Typography } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { backfillIssue } from '../../delivery/evolution';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import type { DesignCatalog } from '../../billDesign/types';
import { appSolutionApi } from '../api';
import { preflightIssues } from '../archive';
import { ExecutionDialog } from '../ExecutionDialog';
import { useInstallation } from '../useInstallation';
import { appSolutionAccess } from '../permissions';
import { appSolutionKeys } from '../queryKeys';
import { useDesignCatalog } from '../useDesignCatalog';
import { useSolutionAccess } from '../useSolutionAccess';
import ConflictEditor from '../ConflictEditor';
import type { Repair } from '../ConflictDetails';
import { ReviewTabs } from './ReviewTabs';
import type {
  Candidate,
  CandidateRequest,
  InstallCandidate,
  Review,
  ReviewSource,
  Settings,
} from './types';

const permissions = appSolutionAccess.permissions;
const labels = { DRAFT: '待核准', APPROVED: '已核准', DISCARDED: '已放弃', INSTALLED: '已安装' };
const colors = {
  DRAFT: 'warning',
  APPROVED: 'success',
  DISCARDED: 'default',
  INSTALLED: 'processing',
};
export function CandidateStatus({ status }: { status: Candidate['status'] }) {
  return <Tag color={colors[status]}>{labels[status]}</Tag>;
}

type Props = {
  appNumber: string;
  source: ReviewSource;
  onClose: (retry?: InstallCandidate) => void;
};
const emptySettings: Settings = { mappings: [], routes: [], samples: [], authorizations: [] };

export function CandidateDialog({ appNumber, source, onClose }: Props) {
  const existing = 'id' in source;
  const access = useSolutionAccess(
    permissions.list,
    existing ? permissions.candidateDetail : permissions.previewCandidate,
  );
  const catalog = useDesignCatalog(access.allowed);
  // 查询键只保留候选 ID 或包摘要。关闭即释放候选，切回窗口时不覆盖未提交的设置。
  const query = useQuery({
    queryKey: appSolutionKeys.candidate(existing ? source.id : source.digest),
    queryFn: ({ signal }) =>
      existing
        ? appSolutionApi.candidateDetail(source.id, signal)
        : appSolutionApi.previewCandidate(
            { content: source.content, settings: emptySettings },
            signal,
          ),
    enabled: access.allowed,
    gcTime: 0,
    staleTime: Infinity,
    refetchOnWindowFocus: false,
    retry: false,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = access.error ?? catalog.error ?? getBlockingQueryError(query);
  function renderBlocked(close: () => void, busy = false) {
    return (
      <AppModal
        title="环境映射与审核"
        open
        onCancel={close}
        closeDisabled={busy}
        width={1080}
        bodyMode="fixed"
        footer={
          <Button disabled={busy} onClick={close}>
            关闭
          </Button>
        }
      >
        <div className="sm-app-modal-content">
          {error ? (
            <RequestErrorState
              error={error}
              onRetry={
                access.error
                  ? access.retry
                  : catalog.error
                    ? catalog.refresh
                    : () => void query.refetch()
              }
            />
          ) : (
            <Spin />
          )}
        </div>
      </AppModal>
    );
  }
  if (!query.data) return renderBlocked(() => onClose(existing ? source.retry : undefined));
  // 安装后会刷新权限和目录。查询中断时隐藏候选并停用命令，保留当前修订和安装请求号。
  const available = !error && access.allowed ? catalog.data : undefined;
  return (
    <Workspace
      appNumber={appNumber}
      key={existing ? source.id : source.digest}
      source={source}
      onClose={onClose}
      initial={query.data}
      catalog={available}
      backfill={catalog.backfill}
      can={(permission) => !!available && access.can(permission)}
      renderBlocked={renderBlocked}
    />
  );
}

type Command =
  | { action: 'preview' | 'save'; request: CandidateRequest }
  | {
      action: 'approve';
      id: string;
      version: number;
      reviewId: string;
      createAndActivate?: boolean;
    }
  | { action: 'discard'; id: string; version: number }
  | { action: 'reload'; id: string };

async function execute(command: Command) {
  switch (command.action) {
    case 'preview':
      return appSolutionApi.previewCandidate(command.request);
    case 'save':
      return appSolutionApi.saveCandidate(command.request);
    case 'approve':
      return appSolutionApi.approveCandidate({
        id: command.id,
        version: command.version,
        reviewId: command.reviewId,
        ...(command.createAndActivate ? { createAndActivate: true } : {}),
      });
    case 'discard':
      await appSolutionApi.discardCandidate({ id: command.id, version: command.version });
      return null;
    case 'reload':
      return appSolutionApi.candidateDetail(command.id);
  }
}

function Workspace({
  appNumber,
  source,
  initial,
  onClose,
  catalog,
  backfill,
  can,
  renderBlocked,
}: Props & {
  initial: Review;
  catalog?: DesignCatalog;
  backfill: boolean;
  can: (permission: string) => boolean;
  renderBlocked: (close: () => void, busy: boolean) => ReactNode;
}) {
  const [repair, setRepair] = useState<Repair>();
  const [review, setReview] = useState(initial);
  const [previous, setPrevious] = useState('id' in source ? source.retry : undefined);
  const [tab, setTab] = useState('references');
  const [form] = Form.useForm<{ settings: Settings }>();
  const [edited, setEdited] = useState(false);
  const [stale, setStale] = useState<'flow' | 'result' | false>(false);
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const command = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    retry: false,
    mutationFn: execute,
    onSuccess: async (next, operation) => {
      if (next) {
        setReview(next);
        form.setFieldValue('settings', next.settings);
        setStale(false);
        if (operation.action !== 'preview') setEdited(false);
        if (
          operation.action === 'preview' ||
          operation.action === 'save' ||
          operation.action === 'reload'
        )
          setTab('result');
      }
      switch (operation.action) {
        case 'discard':
          onClose();
          feedback.success('已放弃候选，现有审批保持不变');
          break;
        case 'approve':
          feedback.success('已核准候选，尚未生效');
          break;
        case 'save':
          feedback.success('候选已保存');
          break;
        default:
          return;
      }
      await client.invalidateQueries({ queryKey: appSolutionKeys.view('candidates') });
    },
  });
  const candidate = review.candidate;
  const plan = review.plan;
  const issues = catalog ? [...new Set([...review.issues, ...preflightIssues(plan, catalog)])] : [];
  const approved = candidate?.status === 'APPROVED' && review.approved === true && !edited;
  const canInstall = approved && can(permissions.install) && can(permissions.installCandidate);
  const permissionIssue = canInstall && backfillIssue(plan.items, backfill);
  if (permissionIssue) issues.push(permissionIssue);
  const eligible =
    canInstall &&
    !command.isPending &&
    !issues.length &&
    !!review.reviewId &&
    review.flows.length > 0 &&
    plan.release !== plan.previous &&
    !plan.items.some((item) => item.action === 'REVIEW');
  // 重开时已重新读取候选。旧修订或旧审核摘要不能作为新候选的安装依据。
  const retry =
    previous?.id === candidate?.id &&
    previous?.version === candidate?.version &&
    previous?.reviewId === review.reviewId
      ? previous
      : undefined;
  const install = useInstallation(
    appSolutionApi.installCandidate,
    eligible ? review : undefined,
    retry,
  );
  const { uncertain, run } = install;
  const busy = command.isPending || install.pending;
  const canEdit = !uncertain && !run && can(permissions.saveCandidate) && review.flows.length > 0;
  const canApprove =
    can(permissions.approveCandidate) &&
    candidate?.status === 'DRAFT' &&
    !approved &&
    !edited &&
    !busy &&
    !issues.length &&
    !!review.reviewId;
  const canDiscard =
    can(permissions.discardCandidate) && !!candidate && !busy && !uncertain && !run;
  const invalid = !!candidate && candidate.status === 'APPROVED' && !review.approved && !edited;
  // 应用级确认框独立存在。权限、包、草稿或复核结果改变时，不能沿用原按钮的命令。
  const allowed = useRef<{
    review: Review;
    approve: boolean;
    discard: boolean;
    save: boolean;
  } | null>(null);
  useLayoutEffect(() => {
    allowed.current = { review, approve: canApprove, discard: canDiscard, save: canEdit && !busy };
    return () => {
      allowed.current = null;
    };
  }, [review, canApprove, canDiscard, canEdit, busy]);

  function close() {
    if (busy) return;
    if (!edited) return onClose(uncertain);
    void confirm({
      type: 'warning',
      title: '放弃未保存的修改？',
      description: '关闭后不会保留本次未保存的映射和审核设置。',
      confirmText: '放弃修改',
      onConfirm: onClose,
    });
  }
  const reload = !!candidate && !edited;
  const canCheck = can(reload ? permissions.candidateDetail : permissions.previewCandidate);
  function process(action: 'preview' | 'save') {
    if (busy) return;
    if (action === 'preview' && reload) {
      command.mutate({ action: 'reload', id: candidate.id });
      return;
    }
    const settings = form.getFieldValue('settings');
    if (candidate) {
      const request = { id: candidate.id, version: candidate.version, settings };
      if (action === 'save' && candidate.status === 'APPROVED' && edited) {
        void confirm({
          type: 'warning',
          title: '更新已核准的候选？',
          description: '保存将撤销此候选的原核准记录，修改后的设置需要重新核准。当前审批不受影响。',
          confirmText: '更新候选',
          onConfirm: async () => {
            if (
              allowed.current?.review !== review ||
              !allowed.current.save ||
              settings !== form.getFieldValue('settings')
            ) {
              feedback.warning('候选或权限已变化，请重新核对');
              return;
            }
            await command.mutateAsync({ action, request });
          },
        });
      } else command.mutate({ action, request });
    } else if ('content' in source)
      command.mutate({ action, request: { content: source.content, settings } });
  }
  function decide(action: 'approve' | 'discard') {
    if (!candidate || !allowed.current?.[action]) return;
    const { id, version } = candidate;
    const approve = action === 'approve';
    const bootstrap = approve && review.plan.directory?.activate;
    void confirm({
      type: approve ? 'warning' : 'destructive',
      title: bootstrap
        ? '核准创建应用并随审批切换上线？'
        : approve
          ? '核准此候选？'
          : '放弃此候选？',
      description: (
        <>
          {candidate.name}（{candidate.number}） {candidate.release} · 修订 {version}
          {bootstrap && (
            <div>执行时同步创建并上线应用 {review.plan.application}，同时安装目录和切换审批。</div>
          )}
          <div>
            {approve
              ? '核准后保留映射、适用方案及受限能力的审核依据，当前不会安装或启用。'
              : '已保存的候选和未保存的修改都将无法继续使用，不影响现有单据及审批。'}
          </div>
        </>
      ),
      confirmText: approve ? '核准' : '放弃候选',
      onConfirm: async () => {
        if (allowed.current?.review !== review || !allowed.current[action]) {
          feedback.warning('候选或权限已变化，请重新核对');
          return;
        }
        await command.mutateAsync(
          approve
            ? {
                action: 'approve',
                id,
                version,
                reviewId: review.reviewId,
                ...(bootstrap ? { createAndActivate: true } : {}),
              }
            : { action: 'discard', id, version },
        );
      },
    });
  }
  function recheck() {
    if (!candidate || busy) return;
    command.mutate(
      { action: 'reload', id: candidate.id },
      {
        onSuccess: () => {
          setPrevious(undefined);
          install.reset();
        },
      },
    );
  }
  if (!catalog) return renderBlocked(close, busy);
  if (repair)
    return (
      <ConflictEditor
        application={plan.application}
        appNumber={appNumber}
        repair={repair}
        onClose={() => setRepair(undefined)}
      />
    );
  if (run) {
    return (
      <ExecutionDialog
        appNumber={appNumber}
        run={run}
        onClose={close}
        loading={busy}
        onRecheck={
          run.status === 'FAILED' && can(permissions.candidateDetail) ? recheck : undefined
        }
      />
    );
  }
  const action = plan.previous ? '升级并切换' : '安装并切换';
  function executeInstall() {
    if (!candidate || !install.ready) return;
    const { id, version } = candidate;
    const { routes, authorizations } = review.settings;
    const allOrgs = routes.some((route) => route.scope === 'ALL');
    const children = routes.some((route) => route.includeChildren);
    install.execute(
      action,
      plan,
      (requestId) => ({ id, version, reviewId: review.reviewId, requestId }),
      <>
        <div>
          已核准修订 {version} · {routes.length} 条审批方案
          {allOrgs ? '（涉及全部组织）' : children ? '（含下级组织）' : ''}
        </div>
        {authorizations.length > 0 && (
          <div>涉及 {authorizations.length} 个流程的自动执行授权。</div>
        )}
        <div>新提交按新方案匹配，在途审批沿用原流程版本。</div>
      </>,
    );
  }
  return (
    <AppModal
      title="环境映射与审核"
      open
      width={1080}
      bodyMode="fixed"
      closeDisabled={busy}
      onCancel={close}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            关闭
          </Button>
          {candidate && !uncertain && can(permissions.discardCandidate) && (
            <Button danger disabled={busy} onClick={() => decide('discard')}>
              放弃候选
            </Button>
          )}
          {uncertain && can(permissions.candidateDetail) && (
            <Button disabled={busy} onClick={recheck}>
              已核对记录，重新核对候选
            </Button>
          )}
          {!uncertain && canCheck && (
            <Button disabled={busy} onClick={() => process('preview')}>
              核对并试算
            </Button>
          )}
          {canEdit && (
            <Button
              type={!candidate || edited ? 'primary' : 'default'}
              disabled={busy || (!!candidate && !edited && !invalid)}
              onClick={() => process('save')}
            >
              保存候选
            </Button>
          )}
          {candidate && can(permissions.approveCandidate) && !approved && (
            <Button type="primary" disabled={!canApprove} onClick={() => decide('approve')}>
              核准
            </Button>
          )}
          {canInstall && (
            <Button
              type="primary"
              disabled={!install.ready}
              loading={install.pending}
              onClick={executeInstall}
            >
              {uncertain ? '重试原请求' : action}
            </Button>
          )}
        </>
      }
    >
      <div className="sm-app-modal-content">
        <Flex vertical gap="small">
          <Flex align="center" gap="small">
            <span>
              {plan.name} · {plan.release}
            </span>
            <Typography.Text type="secondary">
              {plan.application} / {plan.number}
            </Typography.Text>
            {edited || !candidate ? (
              <Tag color="processing">未保存</Tag>
            ) : invalid ? (
              <Tag color="error">核准已失效</Tag>
            ) : (
              <CandidateStatus status={candidate.status} />
            )}
            {candidate && (
              <Typography.Text type="secondary">修订 {candidate.version}</Typography.Text>
            )}
            {busy && <Spin size="small" />}
          </Flex>
          {install.progress ??
            (stale ? (
              <Alert
                showIcon
                type="warning"
                title="设置已修改。请重新核对或保存，更新试算和影响分析。"
              />
            ) : invalid ? (
              <Alert
                showIcon
                type="warning"
                title="环境或依赖已变化，原核准已失效，请重新核对并保存后再核准。"
              />
            ) : approved && issues.length > 0 ? (
              <Alert
                showIcon
                type="error"
                title="候选已核准，预检仍有问题。请在“影响与审核”中核对后再安装。"
              />
            ) : (
              <Alert
                showIcon
                type={approved ? 'success' : 'info'}
                title={
                  approved
                    ? '已核准，尚未生效。当前单据、流程与授权保持不变。'
                    : '保存候选和核准均不会安装方案、授权或切换现有审批。'
                }
                description={
                  can(permissions.candidates) && can(permissions.candidateDetail)
                    ? '已保存的候选可以从“审核候选”继续处理。'
                    : undefined
                }
              />
            ))}
          <Form form={form} component={false} initialValues={{ settings: initial.settings }}>
            <Form.Item noStyle name="settings">
              <ReviewTabs
                controls={{ appNumber, onRepair: setRepair }}
                review={review}
                tab={tab}
                setTab={setTab}
                disabled={busy || !canEdit}
                stale={stale}
                onEdit={(flowChanged) => {
                  setEdited(true);
                  setStale((previous) => (flowChanged || previous === 'flow' ? 'flow' : 'result'));
                }}
                catalog={catalog}
                issues={issues}
              />
            </Form.Item>
          </Form>
        </Flex>
      </div>
    </AppModal>
  );
}
