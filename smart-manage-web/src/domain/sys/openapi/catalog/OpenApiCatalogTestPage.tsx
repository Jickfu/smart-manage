import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Form } from 'antd';
import { ApiError } from '@/api/ApiError';
import {
  getBlockingQueryError,
  isInitialQueryPending,
  isResourceUnavailable,
} from '@/api/queryErrorFeedback';
import JsonCodeEditor from '@/domain/common/component/JsonCodeEditor';
import RefSelector from '@/domain/common/component/RefSelector';
import EditPage from '@/domain/common/page/edit/EditPage';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useWorkbenchStore } from '@/stores/workbench';
import { openApiPlatformApi } from '../api';
import { openApiCatalogTestAccess } from '../permissions';
import { openApiQueryKeys } from '../queryKeys';
import { useOpenApiTestApplicationRefSelector } from './refSelector/useOpenApiTestApplicationRefSelector';
import type { OpenApiTestApplication } from '../types';
import '../OpenApiPage.css';

function formatRequestExample(value?: string) {
  if (!value) return '{}';
  try {
    return JSON.stringify(JSON.parse(value), null, 2);
  } catch {
    return value;
  }
}

export default function OpenApiCatalogTestPage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const [selection, setSelection] = useState<OpenApiTestApplication | null>();
  const [lastRequest, setLastRequest] = useState<string>();
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.catalogDetail(props.billId),
    queryFn: () => openApiPlatformApi.catalogDetail(props.billId!),
    enabled: Boolean(props.billId),
  });
  const detail = detailQuery.data;
  const detailError = getBlockingQueryError(detailQuery);
  const testable = Boolean(
    props.billId && !detailError && detail?.status === 'PUBLISHED' && detail.testable,
  );
  const applicationsQuery = useQuery({
    meta: { errorPresentation: 'local' },
    queryKey: openApiQueryKeys.testApplications(props.billId, detail?.version),
    queryFn: () => openApiPlatformApi.catalogTestApplications(props.billId!),
    enabled: testable,
  });
  const executeMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => {
      const application = values.application as OpenApiTestApplication;
      return openApiPlatformApi.catalogTestExecute({
        releaseId: props.billId!,
        applicationId: application.id,
        applicationVersion: application.version,
        requestJson: String(values.requestJson),
      });
    },
    onSuccess: (response, values) => {
      setLastRequest(String(values.requestJson));
      feedback.success(`调用成功，耗时 ${response.durationMs} ms`);
    },
    onSettled: async (_response, error) => {
      if (
        applicationsQuery.isEnabled &&
        (isResourceUnavailable(error) || (error instanceof ApiError && error.apiCode === 100409))
      ) {
        await applicationsQuery.refetch();
      }
    },
  });
  // 应用变更后，旧候选已不能证明当前执行身份。刷新失败即撤下，重试成功才恢复。
  const candidates = testable && applicationsQuery.isSuccess ? applicationsQuery.data : undefined;
  const checkingCandidates = applicationsQuery.fetchStatus !== 'idle';
  const applications = useMemo(() => candidates ?? [], [candidates]);
  const error =
    detailError ??
    (testable ? getBlockingQueryError({ data: candidates, error: applicationsQuery.error }) : null);
  const snapshot = useEditSnapshot(detail);
  // 编辑中的表单不会重新灌入初始值。候选首次到达时已有草稿，须由用户明确选择执行身份。
  if (selection === undefined && candidates)
    setSelection(snapshot.editing ? null : (candidates[0] ?? null));
  const current = applications.find((item) => item.id === selection?.id);
  let warning: string | undefined;
  if (!testable) {
    warning = detail?.registrationReason ?? '当前 API 版本暂不可试调';
  } else if (!applications.length) {
    if (candidates) warning = '暂无已启用且获授权的第三方应用';
  } else if (!selection) {
    warning = '请选择执行身份对应的第三方应用';
  } else if (!current) {
    warning = '所选应用已不可用，请重新选择';
  } else if (
    current.version !== selection.version ||
    current.name !== selection.name ||
    current.number !== selection.number
  ) {
    warning = '第三方应用已变化，请核对后重新选择';
  }
  const available = Boolean(current) && !warning && !error;
  // 试调不保存 API 元数据。最新发布状态和应用已核对，保留草稿即可继续操作。
  const noticeTitle =
    warning ??
    (snapshot.changed ? 'API 发布状态已更新，请核对第三方应用和请求内容后再执行' : undefined);
  const { reset } = executeMutation;
  useEffect(() => {
    // 失效期间只隐藏响应会导致恢复授权后旧响应重新出现。
    if (!available) reset();
  }, [available, reset]);
  const result = available ? executeMutation.data : undefined;
  const applicationRefSelector = useOpenApiTestApplicationRefSelector(props.billId, applications);
  const initialValues = useMemo(
    () => ({
      application: selection,
      requestJson: lastRequest ?? formatRequestExample(detail?.requestExample),
    }),
    [selection, detail, lastRequest],
  );
  return (
    <EditPage
      access={openApiCatalogTestAccess}
      snapshot={snapshot}
      saveBlocked={!available || checkingCandidates}
      onValuesChange={(values) => {
        if ('application' in values)
          setSelection(values.application as OpenApiTestApplication | null);
        if (!executeMutation.isIdle) executeMutation.reset();
      }}
      notice={
        detail
          ? {
              key: noticeTitle ? 'test-warning' : 'test-scope',
              type: noticeTitle ? 'warning' : 'info',
              title:
                noticeTitle ??
                '业务试调只验证应用授权、代理身份和业务响应。签名、防重放及报文加密需通过第三方客户端联调验证。',
            }
          : undefined
      }
      title={`API 在线测试${detail ? ` - ${detail.name}` : ''}`}
      sections={[
        {
          key: 'test',
          label: '业务试调',
          content: (editable) => (
            <FormFieldGrid>
              <FormFieldCell>
                <Form.Item
                  name="application"
                  label="第三方应用"
                  getValueProps={() => ({ value: current ?? null })}
                  rules={[{ required: true, message: '请选择执行身份对应的第三方应用' }]}
                  className="sm-edit-field-content"
                >
                  <RefSelector
                    disabled={!editable || !testable || checkingCandidates}
                    {...applicationRefSelector}
                  />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell fullWidth>
                <Form.Item
                  name="requestJson"
                  label="请求 JSON"
                  rules={[{ required: true, message: '请求 JSON 不能为空' }]}
                  className="sm-edit-field-content"
                >
                  <JsonCodeEditor ariaLabel="请求 JSON" readOnly={!editable} />
                </Form.Item>
              </FormFieldCell>
              <FormFieldCell fullWidth>
                <Form.Item
                  label={result ? `响应数据（${result.durationMs} ms）` : '响应数据'}
                  className="sm-edit-field-content"
                >
                  <JsonCodeEditor
                    value={result ? JSON.stringify(result.response, null, 2) : '{}'}
                    ariaLabel="响应数据"
                    readOnly
                  />
                </Form.Item>
              </FormFieldCell>
            </FormFieldGrid>
          ),
        },
      ]}
      initialValues={initialValues}
      operationType={OperationType.EDIT}
      loading={isInitialQueryPending(detailQuery, applicationsQuery)}
      error={error as Error | null}
      onRetry={async () => {
        if (!detailQuery.isEnabled) return;
        if (detailError || isResourceUnavailable(applicationsQuery.error)) {
          // 候选被拒绝可能是版本已下线，先核对详情，避免对下线版本反复请求。
          const latest = await detailQuery.refetch();
          // 发布记录版本变化时新查询会自动启动，不能再重试旧版本的候选请求。
          if (
            !latest.isSuccess ||
            latest.data.status !== 'PUBLISHED' ||
            !latest.data.testable ||
            latest.data.version !== detail?.version
          )
            return;
        }
        if (applicationsQuery.isEnabled) void applicationsQuery.refetch();
      }}
      saveLabel="执行"
      saving={executeMutation.isPending}
      onSave={(values) => executeMutation.mutateAsync(values).then(() => undefined)}
      closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    />
  );
}
