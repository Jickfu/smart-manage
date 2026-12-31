import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Alert, Button, Flex, Spin } from 'antd';
import { ApiError } from '@/api/ApiError';
import { useUserStore } from '@/stores/user';
import { generateUUID } from '@/utils';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import DataImportModal from '@/domain/common/dataExchange/DataImportModal';
import { downloadBlob } from '@/domain/common/dataExchange/fileDownload';
import {
  pendingImport,
  trackImport,
  forgetImport,
  importVersion,
} from '@/domain/common/dataExchange/pendingImport';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { billExchangeApi } from './api';
import ColumnMappingDialog from './ColumnMappingDialog';
import { useExchangeColumns } from './useExchangeColumns';
import type {
  ExchangeColumn,
  ExchangeTemplate,
  ImportRequest,
  ImportResult,
  ImportTarget,
} from './types';

interface Props extends ImportTarget {
  onCancel: () => void;
  initialization?: {
    check: (form: ImportRequest) => Promise<ImportResult>;
    import: (form: ImportRequest) => Promise<ImportResult>;
  };
}
interface Receipt {
  requestId: string;
  publishedVersion: number;
  retry?: ImportRequest;
}
type ImportTask = Receipt & { checkOnly: boolean };

function PrepareImport({
  name,
  revision,
  onCancel,
  submit,
  busy,
  initialization,
}: Omit<Props, 'onImported'> & {
  submit: (request: ImportRequest) => void;
  busy: boolean;
}) {
  const catalog = useExchangeColumns(revision, 'IMPORT_TEMPLATE');
  const [file, setFile] = useState<File>();
  const [mapping, setMapping] = useState<ExchangeColumn[]>();
  const [editing, setEditing] = useState(false);
  const [checked, setChecked] = useState<{ request: ImportRequest; result: ImportResult }>();
  const template = useCommandMutation({
    mutationFn: billExchangeApi.template,
    gcTime: 0,
  });
  const preflight = useCommandMutation({
    gcTime: 0,
    mutationFn: initialization?.check ?? billExchangeApi.check,
    onSuccess: (result, request) => setChecked({ result, request }),
  });
  const title = (initialization ? '初始化' : '导入') + name;
  const initializeHint = '按编码新增或复用相同内容，遇到冲突整批取消，不覆盖已有资料。';
  if (catalog.error || !catalog.data || !catalog.isFetchedAfterMount)
    return (
      <AppModal open title={title} width={920} onCancel={onCancel}>
        {catalog.error ? (
          <RequestErrorState error={catalog.error} onRetry={() => void catalog.refetch()} />
        ) : (
          <Spin />
        )}
      </AppModal>
    );
  const { columns, limit, maxColumns } = catalog.data;
  const bill = columns.some((column) => column.key === 'bizDate');
  const withEntries = columns.some((column) => column.key === 'group');
  const options: ExchangeTemplate = {
    ...revision,
    layout: 'IMPORT_TEMPLATE',
    columns: mapping ?? columns.map(({ key, title }) => ({ key, title })),
  };
  const tooWide = options.columns.length > maxColumns;
  let issue: string | undefined;
  if (!columns.length) issue = '没有可导入的字段';
  else if (columns.filter((column) => column.required).length > maxColumns)
    issue = '必填字段超过 ' + maxColumns + ' 列，请检查对象设计。';
  else if (initialization && tooWide)
    issue = '初始化模板超过 ' + maxColumns + ' 列，请在资料列表中使用自选字段导入。';
  if (issue)
    return (
      <AppModal title={title} width={580} open onCancel={onCancel}>
        <div className="sm-app-modal-content">
          <Alert type="warning" showIcon title={issue} />
        </div>
      </AppModal>
    );
  if (editing || tooWide)
    return (
      <ColumnMappingDialog
        title={name + ' · 导入模板字段'}
        columns={columns}
        maxColumns={maxColumns}
        mapping={mapping}
        submitLabel="确定"
        onCancel={() => (tooWide ? onCancel() : setEditing(false))}
        onApply={(next) => {
          setMapping(next);
          setEditing(false);
        }}
      />
    );
  if (checked) {
    const { result, request } = checked;
    const ready = !result.failed && !result.errors.length && !!result.total;
    const consequence = initialization
      ? initializeHint
      : '确认后批量新增，保存校验失败将整批回滚。';
    const back = () => setChecked(undefined);
    return (
      <AppModal
        open
        title={name + ' · 导入预检'}
        onCancel={back}
        width={680}
        closeDisabled={busy}
        footer={
          <>
            <Button disabled={busy} onClick={back}>
              返回修改
            </Button>
            {ready && (
              <Button type="primary" loading={busy} onClick={() => submit(request)}>
                确认导入
              </Button>
            )}
          </>
        }
      >
        <Flex vertical gap={12} className="sm-app-modal-content">
          <Alert
            type={ready ? 'info' : 'warning'}
            showIcon
            title={
              request.file.name +
              ' · 共 ' +
              result.total +
              ' 条，预检通过 ' +
              result.success +
              ' 条'
            }
            description={ready ? consequence : '尚未写入任何数据，请修正后重新预检。'}
          />
          {[...result.errors, ...result.warnings].map((message, index) => (
            <div key={index}>{message}</div>
          ))}
        </Flex>
      </AppModal>
    );
  }
  const createHint = bill
    ? '单据保存为暂存，不提交审批，不覆盖已有记录。'
    : '新增资料，不修改已有记录。';
  return (
    <DataImportModal
      open
      title={title}
      file={file}
      importing={template.isPending || preflight.isPending}
      mode="CREATE_ONLY"
      modeOptions={[
        {
          value: 'CREATE_ONLY',
          label: initialization ? '初始化资料' : '仅新增',
          description: initialization ? initializeHint : createHint,
        },
      ]}
      failurePolicy="ATOMIC"
      failurePolicyOptions={[
        { value: 'ATOMIC', label: '整批导入', description: '所有记录校验通过后才写入。' },
      ]}
      matchRule={<>按模板表头和列顺序匹配。引用填写编码，多选以 | 分隔。</>}
      notice={
        '每次最多 ' +
        limit +
        ' 行。' +
        (withEntries ? '分组标识每行必填，同一单据的单头字段可只填首行。' : '每行对应一条记录。')
      }
      templateSettings={
        !initialization && (
          <Button type="link" onClick={() => setEditing(true)}>
            设置模板字段（{options.columns.length}）
          </Button>
        )
      }
      onFileChange={setFile}
      onDownloadTemplate={() =>
        template.mutate(options, {
          onSuccess: (blob) => downloadBlob(blob, name + '导入模板.xlsx'),
        })
      }
      onCancel={onCancel}
      submitLabel="预检"
      onSubmit={() => {
        if (file) preflight.mutate({ requestId: generateUUID(), file, options });
      }}
    />
  );
}

export default function BillImportDialog(props: Props) {
  const user = useUserStore((state) => state.userInfo);
  const { revision } = props;
  if (!user || user.currentOrgId !== revision.expectedOrgId) return null;
  const prefix = [
    'sm',
    props.initialization ? 'bill-init' : 'bill-import',
    user.id,
    revision.expectedOrgId,
    revision.objectKey,
    '',
  ].join(':');
  return <ImportSession key={prefix + revision.publishedVersion} prefix={prefix} {...props} />;
}

/** 预检与写入使用同一文件、列映射和请求号，结果未知时仅允许重试原请求或查回执。 */
function ImportSession({
  prefix,
  name,
  revision,
  onCancel,
  onImported,
  initialization,
}: Props & { prefix: string }) {
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const [receipt, setReceipt] = useState<Receipt | undefined>(() => {
    const requestId = pendingImport(prefix);
    const publishedVersion = requestId && importVersion(prefix, requestId);
    return requestId && publishedVersion ? { requestId, publishedVersion } : undefined;
  });
  const run = useMutation({
    gcTime: 0,
    mutationFn: async (task: ImportTask) => {
      if (!task.checkOnly && task.retry) {
        if (!trackImport(prefix, task.requestId, task.publishedVersion))
          feedback.warning('浏览器无法记住请求号，请保留本页直至核对完成');
        return (initialization ?? billExchangeApi).import(task.retry);
      }
      return billExchangeApi.result({
        ...revision,
        publishedVersion: task.publishedVersion,
        requestId: task.requestId,
      });
    },
  });
  // 仅在发起请求的弹框还挂载时处理回执。切换账号、组织或权限后由原操作人重新核对。
  const execute = (task: ImportTask) =>
    run.mutate(task, {
      onError: (error) => {
        // 首次写入明确被拒才可修改后改用新号，超时或重试失败均不能推断之前的请求已回滚。
        if (
          !receipt &&
          !task.checkOnly &&
          error instanceof ApiError &&
          error.source === 'API' &&
          error.apiCode !== undefined &&
          error.apiCode >= 100400 &&
          error.apiCode < 100500
        )
          forgetImport(prefix, task.requestId);
        else setReceipt(task);
        feedback.fromError(error);
      },
      onSuccess: async (result) => {
        if (result.pending) {
          setReceipt(task);
          feedback.warning('尚未查到导入回执，请稍后重新查询');
          return;
        }
        forgetImport(prefix, task.requestId);
        onCancel();
        feedback.success(
          name + (initialization ? '初始化完成' : '导入完成') + '，成功 ' + result.success + ' 条',
        );
        if (result.warnings.length) feedback.warning(result.warnings.join('；'));
        try {
          await onImported();
        } catch {
          feedback.warning('导入已成功，列表刷新失败，请手动刷新');
        }
      },
    });
  if (!receipt)
    return (
      <PrepareImport
        name={name}
        revision={revision}
        onCancel={onCancel}
        busy={run.isPending}
        initialization={initialization}
        submit={(request) =>
          execute({
            requestId: request.requestId,
            publishedVersion: revision.publishedVersion,
            retry: request,
            checkOnly: false,
          })
        }
      />
    );
  const abandon = () =>
    void confirm({
      type: 'warning',
      title: '结束结果核对',
      description: '服务端可能仍在处理。结束核对后请先检查列表，避免重复导入。',
      confirmText: '结束核对',
      onConfirm: () => {
        forgetImport(prefix, receipt.requestId);
        onCancel();
      },
    });
  return (
    <AppModal
      open
      title={name + ' · 核对导入结果'}
      onCancel={onCancel}
      closeDisabled={run.isPending}
      width={620}
      footer={
        <>
          <Button disabled={run.isPending} onClick={onCancel}>
            稍后查询
          </Button>
          <Button disabled={run.isPending} onClick={abandon}>
            结束核对
          </Button>
          {receipt.retry && (
            <Button
              disabled={run.isPending}
              onClick={() => execute({ ...receipt, checkOnly: false })}
            >
              重试原请求
            </Button>
          )}
          <Button
            type="primary"
            loading={run.isPending}
            onClick={() => execute({ ...receipt, checkOnly: true })}
          >
            查询导入结果
          </Button>
        </>
      }
    >
      <div className="sm-app-modal-content">
        <p>尚未取得最终结果，请先查询原请求，避免重复导入。</p>
        <p>导入请求号 {receipt.requestId}</p>
      </div>
    </AppModal>
  );
}
