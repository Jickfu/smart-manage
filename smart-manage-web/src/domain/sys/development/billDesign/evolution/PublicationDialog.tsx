import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Alert, Button, Checkbox, Flex, Spin, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { isDeliveryRejected } from '../../delivery/rejected';
import { generateUUID } from '@/utils';
import { usePlanAccess } from '../../appWorkspace/release/access';
import { openReleasePlan } from '../../appWorkspace/release/navigation';
import type { PublicationRequest, PublicationReceipt } from '../../delivery/evolution';
import { EvolutionDetails } from '../../delivery/EvolutionDetails';
import { backfillIssue, needsConfirmation } from '../../delivery/evolution';
import { billDesignApi } from '../api';
import { billDesignKeys } from '../queryKeys';
import type { BillDesignDetail, Revision } from '../types';

interface Props {
  revision: Revision;
  name: string;
  appNumber: string;
  appName: string;
  mayPublish: boolean;
  mayFill: boolean;
  samples: boolean;
  stale: boolean;
  close: () => void;
  published: (detail?: BillDesignDetail) => Promise<void>;
  pending: (busy: boolean) => void;
}

function Collaborate({
  appNumber,
  appName,
  revision,
  close,
}: Pick<Props, 'appNumber' | 'appName' | 'revision' | 'close'>) {
  const access = usePlanAccess();
  if (!access.read || !access.save || access.error) return null;
  return (
    <Button
      onClick={() => {
        const application = revision.objectKey.split('.').slice(0, 2).join('.');
        openReleasePlan(appNumber, application, 'PUBLISH', appName, 'BILL:' + revision.objectKey);
        close();
      }}
    >
      转协同发布
    </Button>
  );
}

export default function PublicationDialog(props: Props) {
  const { revision, mayPublish, mayFill, stale, samples, published, pending, close } = props;
  const [confirmed, setConfirmed] = useState<string>();
  const [uncertain, setUncertain] = useState<PublicationRequest>();
  const [failure, setFailure] = useState<Pick<PublicationReceipt, 'status' | 'message'>>();
  const plan = useQuery({
    queryKey: billDesignKeys.evolution(revision, samples),
    queryFn: () => billDesignApi.evolution(revision),
    gcTime: 0,
    staleTime: Infinity,
    retry: false,
    meta: { errorPresentation: 'local' },
  });
  const result = plan.data;
  const permissionIssue = backfillIssue([{ evolution: result }], mayFill);
  const restricted = result?.steps.some(needsConfirmation);
  const detailed =
    !!result && (result.steps.some((step) => step.kind !== 'COMMENT') || !!result.issues.length);
  const blocked =
    !!plan.error ||
    !result ||
    !!result.issues.length ||
    stale ||
    !mayPublish ||
    !!permissionIssue ||
    (restricted && confirmed !== result.fingerprint);
  async function recover(request: PublicationRequest, reason?: unknown) {
    // 发布响应中断后按原请求号核对事务结果，不用新的请求号重复执行。
    const receipt = await billDesignApi
      .receipt({
        objectKey: request.objectKey,
        requestId: request.requestId,
      })
      .catch(() => null);
    if (!receipt) {
      // 首次请求仍可能持有发布锁。原号重试遇到锁冲突或撤权，须继续核对首次执行的回执。
      if (!uncertain && isDeliveryRejected(reason)) {
        setUncertain(undefined);
        setFailure({ status: 'REJECTED', message: reason.message });
      } else setUncertain(request);
      return;
    }
    if (receipt.status === 'COMMITTED') {
      await published();
    } else {
      setUncertain(undefined);
      setFailure(receipt);
    }
  }
  const execute = useMutation({
    retry: false,
    networkMode: 'always',
    gcTime: 0,
    mutationFn: async ({ request, lookup }: { request: PublicationRequest; lookup?: boolean }) => {
      if (lookup) return recover(request);
      let detail: BillDesignDetail;
      try {
        detail = await billDesignApi.publish(request);
      } catch (error) {
        return recover(request, error);
      }
      // 重放可能返回当时的发布快照，另一个会话已经保存了更新草稿，必须重新读取。
      await published(uncertain ? undefined : detail);
    },
    onMutate: () => pending(true),
    onError: (_error, { request }) => setUncertain(request),
    onSettled: () => pending(false),
  });
  const busy = execute.isPending;
  function recheck() {
    setConfirmed(undefined);
    setFailure(undefined);
    void plan.refetch();
  }
  function publish() {
    if (!result || busy || plan.isFetching || blocked || failure) return;
    execute.mutate({
      request: uncertain ?? {
        ...revision,
        requestId: generateUUID(),
        fingerprint: result.fingerprint,
      },
    });
  }
  return (
    <AppModal
      open
      width={detailed ? 1180 : 600}
      resizable={detailed}
      title={'发布预检 · ' + props.name}
      closeDisabled={busy}
      onCancel={() => {
        if (!busy) close();
      }}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            {mayPublish ? '取消' : '关闭'}
          </Button>
          {uncertain && (
            <Button
              disabled={busy}
              onClick={() => execute.mutate({ request: uncertain, lookup: true })}
            >
              核对回执
            </Button>
          )}
          {!uncertain && !busy && !stale && !failure && !plan.error && !!result?.issues.length && (
            <Collaborate {...props} />
          )}
          {!uncertain && !stale && (
            <Button type="default" disabled={busy} loading={plan.isFetching} onClick={recheck}>
              重新预检
            </Button>
          )}
          {mayPublish && (
            <Button
              type="primary"
              disabled={blocked || !!failure || plan.isFetching}
              loading={busy}
              onClick={publish}
            >
              {uncertain ? '重试原请求' : '发布'}
            </Button>
          )}
        </>
      }
    >
      <Flex vertical className="sm-bd-dialog-content" gap="small">
        <Typography.Text>
          {revision.objectKey}　已保存草稿 {revision.version}
        </Typography.Text>
        {stale && <Alert type="warning" showIcon title="草稿已更新，请重新打开后再预检" />}
        {uncertain && (
          <Alert
            type="warning"
            showIcon
            title="未取得执行结果，请先核对回执，重试将使用原请求号。"
            description={<Typography.Text copyable>{uncertain.requestId}</Typography.Text>}
          />
        )}
        {failure && (
          <Alert
            type="error"
            showIcon
            title={failure.status === 'ROLLED_BACK' ? '发布已回滚' : '本次发布未执行'}
            description={failure.message}
          />
        )}
        {plan.error && <RequestErrorState error={plan.error} onRetry={recheck} />}
        {plan.isPending && <Spin />}
        {result && !plan.error && (
          <>
            {detailed ? (
              <EvolutionDetails evolution={result} showSamples={samples} />
            ) : (
              result.changes.map((description, index) => <div key={index}>{description}</div>)
            )}
            {permissionIssue && <Alert type="warning" showIcon title={permissionIssue} />}
            {restricted && mayPublish && !permissionIssue && !result.issues.length && (
              <Checkbox
                disabled={busy || !!uncertain || plan.isFetching}
                checked={confirmed === result.fingerprint}
                onChange={(event) =>
                  setConfirmed(event.target.checked ? result.fingerprint : undefined)
                }
              >
                已核对结构变更、存量数据处理范围和依赖影响
              </Checkbox>
            )}
            {!detailed && (
              <Typography.Text type="secondary">
                发布后按预检计划更新业务结构与可访问页面。
              </Typography.Text>
            )}
          </>
        )}
      </Flex>
    </AppModal>
  );
}
