import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import JsonCodeEditor from '@/domain/common/component/JsonCodeEditor';
import { PageNotice } from '@/domain/common/component/PageNotice';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import EditPage, { type EditField } from '@/domain/common/page/edit/EditPage';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { openApiPlatformApi } from '../api';
import { openApiInvocationAccess } from '../permissions';
import { openApiQueryKeys } from '../queryKeys';
import { invocationResultOptions } from './invocationPresentation';

const fields: EditField[] = [
  { label: '日志 ID', dataIndex: 'id', type: 'text' },
  { label: '请求时间', dataIndex: 'requestTime', type: 'datetime' },
  { label: '第三方系统', dataIndex: 'applicationNumber', type: 'text' },
  { label: 'Key ID', dataIndex: 'credentialKeyId', type: 'text' },
  { label: '操作标识', dataIndex: 'operationKey', type: 'text', columnSpan: 2 },
  { label: 'Request ID', dataIndex: 'requestId', type: 'text' },
  { label: 'Trace ID', dataIndex: 'traceId', type: 'text' },
  { label: '客户端 IP', dataIndex: 'clientIp', type: 'text' },
  { label: '结果', dataIndex: 'resultType', type: 'select', options: invocationResultOptions },
  { label: '结果码', dataIndex: 'resultCode', type: 'number' },
  { label: '耗时（ms）', dataIndex: 'durationMs', type: 'number' },
  { label: '请求字节', dataIndex: 'requestBytes', type: 'number' },
  { label: '响应字节', dataIndex: 'responseBytes', type: 'number' },
  { label: '错误信息', dataIndex: 'errorMessage', type: 'textarea', fullWidth: true },
];

export default function OpenApiInvocationDetailPage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const requestTime = props.context?.requestTime;
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.invocationDetail(props.billId, requestTime),
    queryFn: () => openApiPlatformApi.invocationDetail(props.billId!, requestTime!),
    enabled: Boolean(props.billId && requestTime),
  });
  const initialValues = useMemo(() => (query.data ? { ...query.data } : {}), [query.data]);
  // 排障报文必须保留服务端原文，避免 JSON 数值重解析丢失精度或改写指数、截断片段。
  const requestBody = query.data?.requestBody ?? undefined;
  const responseBody = query.data?.responseBody ?? undefined;
  const copyBody = async (body: string | undefined, label: string) => {
    if (body === undefined) return;
    try {
      await navigator.clipboard.writeText(body);
      feedback.success(`${label}已复制`);
    } catch {
      feedback.error('复制失败，请检查浏览器剪贴板权限');
    }
  };
  return (
    <EditPage
      title="调用记录"
      access={openApiInvocationAccess}
      sections={[
        editFormSection('basic', '调用信息', fields),
        {
          key: 'requestBody',
          label: '请求数据（脱敏）',
          notice: query.data?.requestBodyTruncated
            ? {
                key: 'invocation-request-body-truncated',
                type: 'warning',
                title: '请求正文已按 16 KiB 上限截断，当前内容不完整',
              }
            : undefined,
          extra: () => (
            <EditSectionActionButton
              disabled={requestBody === undefined}
              onClick={() => copyBody(requestBody, '请求数据')}
            >
              复制请求数据
            </EditSectionActionButton>
          ),
          content: () =>
            query.data ? (
              requestBody !== undefined ? (
                <JsonCodeEditor value={requestBody} readOnly ariaLabel="请求数据（脱敏）" />
              ) : (
                <PageNotice
                  notice={{
                    key: 'invocation-request-body-unavailable',
                    title: '未采集正文（历史记录、未进入业务处理或无法安全采集）',
                  }}
                />
              )
            ) : null,
        },
        {
          key: 'responseBody',
          label: '返回数据（脱敏）',
          notice: query.data?.responseBodyTruncated
            ? {
                key: 'invocation-response-body-truncated',
                type: 'warning',
                title: '响应正文已按 16 KiB 上限截断，当前内容不完整',
              }
            : undefined,
          extra: () => (
            <EditSectionActionButton
              disabled={responseBody === undefined}
              onClick={() => copyBody(responseBody, '返回数据')}
            >
              复制返回数据
            </EditSectionActionButton>
          ),
          content: () =>
            query.data ? (
              responseBody !== undefined ? (
                <JsonCodeEditor value={responseBody} readOnly ariaLabel="返回数据（脱敏）" />
              ) : (
                <PageNotice
                  notice={{
                    key: 'invocation-response-body-unavailable',
                    title: '未采集正文（历史记录、未进入业务处理或无法安全采集）',
                  }}
                />
              )
            ) : null,
        },
      ]}
      initialValues={initialValues}
      operationType={OperationType.VIEW}
      loading={query.isLoading}
      error={getBlockingQueryError(query) as Error | null}
      onRetry={() => query.refetch()}
      headerActions={[{ builtin: 'exit' }]}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    />
  );
}
