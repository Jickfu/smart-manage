import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { isErrorFeedbackSuppressed } from '@/api/errorPresentation';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { Button, Form } from 'antd';
import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { jobApi } from './api';
import { jobAccess } from './permissions';
import { jobQueryKeys } from './queryKeys';
import { executionQueryKeys } from '../execution/queryKeys';
import type { JobClassOption } from './types';
import type { ReferenceVO } from '@/domain/sys/base/common/types';
import { useAppRefSelector } from '@/domain/sys/base/app/refSelector/useAppRefSelector';

const cronPresets = [
  { label: '每天 08:00', value: '0 0 8 * * ?' },
  { label: '每 5 分钟', value: '0 0/5 * * * ?' },
  { label: '每 10 分钟', value: '0 0/10 * * * ?' },
  { label: '每 30 分钟', value: '0 0/30 * * * ?' },
  { label: '每小时整点', value: '0 0 * * * ?' },
  { label: '每周一 08:00', value: '0 0 8 ? * MON' },
  { label: '每月 1 日 08:00', value: '0 0 8 1 * ?' },
];

/** 预览跟随表单当前值，包括清空、选择预设和服务端重新回填。 */
function CronPreview() {
  const form = Form.useFormInstance();
  const cronExpression = Form.useWatch('cronExpression', form) as string | undefined;
  const expression = cronExpression?.trim() ?? '';
  const preview = useQuery({
    meta: { errorPresentation: 'local' },
    queryKey: jobQueryKeys.cronPreview(expression),
    queryFn: () => jobApi.cronPreview(expression),
    enabled: Boolean(expression),
    retry: false,
  });
  if (!expression) return null;
  if (preview.isFetching) return '正在计算…';
  if (preview.error && !isErrorFeedbackSuppressed(preview.error)) {
    return (
      <>
        <RequestErrorDescription error={preview.error} fallbackMessage="执行时间计算失败" />
        <Button type="link" onClick={() => void preview.refetch()}>
          重试
        </Button>
      </>
    );
  }
  return preview.data?.join('；') ?? '暂无可执行时间';
}

const JobEditPage = (props: PageComponentProps) => {
  // 只读详情已有应用引用和执行类全名，无需申请应用目录和管理员专属的执行类列表。
  const readOnly = props.operationType === OperationType.VIEW;
  const canPreview = usePermissionAccess(jobAccess.prefix).can(jobAccess.permissions.save);
  const appSelector = useAppRefSelector(!readOnly);
  const { isAddNew, afterSave, exit } = useEditSavePostCommit(props, () => [
    jobQueryKeys.all,
    executionQueryKeys.catalog(),
  ]);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: jobQueryKeys.detail(props.billId),
    queryFn: () => jobApi.detail(props.billId!),
    enabled: Boolean(props.billId),
  });
  const defaultQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: jobQueryKeys.createNewData(),
    queryFn: jobApi.createNewData,
    enabled: isAddNew,
  });
  const classesQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: jobQueryKeys.classes(),
    queryFn: jobApi.classes,
    enabled: !readOnly,
    staleTime: 5 * 60 * 1000,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const status = detailQuery.data?.status ?? defaultQuery.data?.status ?? 'PAUSED';
  const jobClassSelector = useMemo(
    () =>
      defineRefSelector<JobClassOption>({
        selectorKey: 'scheduler-job-class',
        modalTitle: '选择执行类',
        fetchFn: async ({ pageNum, pageSize, keyword }) => {
          const normalizedKeyword = keyword?.trim().toLowerCase();
          const records = (classesQuery.data ?? []).filter(
            (item) =>
              !normalizedKeyword ||
              item.simpleName.toLowerCase().includes(normalizedKeyword) ||
              item.className.toLowerCase().includes(normalizedKeyword) ||
              item.description.toLowerCase().includes(normalizedKeyword),
          );
          const start = (pageNum - 1) * pageSize;
          return { records: records.slice(start, start + pageSize), total: records.length };
        },
        displayRender: (record) => `${record.simpleName}（${record.className}）`,
        fieldNames: { key: 'className', label: 'simpleName' },
        columns: [
          { title: '执行类', dataIndex: 'simpleName', width: 180 },
          { title: '完整类名', dataIndex: 'className', width: 360 },
          { title: '用途说明', dataIndex: 'description' },
        ],
      }),
    [classesQuery.data],
  );
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '任务编码',
        dataIndex: 'number',
        type: 'text',
        disabled: detail?.isSystem,
        rules: [{ required: true, message: '任务编码不能为空' }],
      },
      {
        label: '任务名称',
        dataIndex: 'jobName',
        type: 'text',
        disabled: detail?.isSystem,
        rules: [{ required: true, message: '任务名称不能为空' }],
      },
      {
        label: '所属应用',
        dataIndex: 'app',
        type: 'ref-selector',
        refSelector: appSelector,
        disabled: detail?.isSystem,
        rules: [{ required: true, message: '所属应用不能为空' }],
      },
      {
        label: '状态',
        dataIndex: 'status',
        type: 'custom',
        content: status === 'ENABLED' ? '已启用' : '已暂停',
      },
      readOnly
        ? {
            label: '执行类',
            dataIndex: 'jobClassName',
            type: 'readonly',
            columnSpan: 2,
          }
        : {
            label: '执行类',
            dataIndex: 'jobClass',
            type: 'ref-selector',
            columnSpan: 2,
            disabled: detail?.isSystem,
            refSelector: jobClassSelector,
            rules: [{ required: true, message: '执行类不能为空' }],
          },
      {
        label: '共享资源互斥键',
        dataIndex: 'mutexKey',
        type: 'text',
        columnSpan: 2,
        disabled: detail?.isSystem,
        placeholder: '相同互斥键的任务不会同时执行；留空表示不互斥',
      },
      ...(readOnly
        ? []
        : [
            {
              label: '常用执行频率',
              dataIndex: 'cronPreset',
              type: 'select' as const,
              columnSpan: 2 as const,
              placeholder: '选择常用频率或直接填写 Cron',
              options: cronPresets,
            },
          ]),
      {
        label: 'Cron 表达式',
        dataIndex: 'cronExpression',
        type: 'text',
        columnSpan: 2,
        rules: [{ required: true, message: 'Cron 表达式不能为空' }],
      },
      ...(canPreview
        ? [
            {
              label: '未来五次执行时间（服务端时区）',
              dataIndex: 'cronPreview',
              type: 'custom' as const,
              content: <CronPreview />,
              fullWidth: true,
            },
          ]
        : []),
      { label: '任务参数（JSON）', dataIndex: 'jobData', type: 'textarea', fullWidth: true },
      { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
    ],
    [detail?.isSystem, jobClassSelector, appSelector, status, readOnly, canPreview],
  );
  const initialValues = useMemo(
    () => ({
      ...(detail ?? {}),
      app: detail?.app ?? null,
      cronExpression: detail?.cronExpression ?? defaultQuery.data?.cronExpression ?? '0 0 3 * * ?',
      jobData: detail?.jobData ?? '',
      mutexKey: detail?.mutexKey ?? '',
      jobClass: classesQuery.data?.find((item) => item.className === detail?.jobClassName) ?? null,
    }),
    [classesQuery.data, defaultQuery.data, detail],
  );
  const saveMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => {
      const jobClass = values.jobClass as JobClassOption;
      return jobApi.save({
        id: props.billId,
        version: detail?.version,
        number: String(values.number).trim(),
        jobName: String(values.jobName).trim(),
        appId: (values.app as ReferenceVO).id,
        jobClassName: jobClass.className,
        cronExpression: String(values.cronExpression).trim(),
        jobData: String(values.jobData ?? ''),
        mutexKey: String(values.mutexKey ?? ''),
        description: String(values.description ?? ''),
      });
    },
    onSuccess: (savedId) => afterSave(savedId),
  });
  // 新增默认值失败不能阻断已有任务；只读页也不应继承编辑页的执行类加载错误。
  const enabledQueries = [detailQuery, defaultQuery, classesQuery].filter(
    (query) => query.isEnabled,
  );

  return (
    <EditPage
      snapshot={snapshot}
      title="定时任务"
      access={jobAccess}
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={props.operationType ?? OperationType.EDIT}
      closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
      loading={isInitialQueryPending(...enabledQueries)}
      error={enabledQueries.map(getBlockingQueryError).find(Boolean)}
      onRetry={() => Promise.all(enabledQueries.map((query) => query.refetch()))}
      onValuesChange={(changedValues, _allValues, form) => {
        if ('jobClass' in changedValues) {
          const selectedClass = changedValues.jobClass as JobClassOption | null;
          if (selectedClass) {
            form.setFieldsValue({
              description: selectedClass.description,
              jobData: selectedClass.parameterTemplate,
              ...(selectedClass.appId
                ? {
                    app: {
                      id: selectedClass.appId,
                      number: selectedClass.appNumber,
                      name: selectedClass.appName,
                    },
                  }
                : {}),
            });
          }
        }
        if ('cronPreset' in changedValues && changedValues.cronPreset) {
          form.setFieldValue('cronExpression', changedValues.cronPreset);
        }
        if ('cronExpression' in changedValues) {
          form.setFieldValue('cronPreset', undefined);
        }
      }}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default JobEditPage;
