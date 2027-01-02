import { useState } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useQueryClient } from '@tanstack/react-query';
import { isStandardBillEditable } from '@/domain/common/bill/billStatus';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { invalidateRelatedBills } from '../billConversion/runtime/queryKeys';
import { billApi } from './api';
import { billQueryKeys } from './queryKeys';
import { matches } from './fieldRules';
import { allowsRowAction } from './rowActions';
import { commandLabel } from './commandButtons';
import type { BillActionResult, BillButtonCommand, BillRecord, PublishedBill } from './types';

export type OperationEvent = (
  event: 'buttonClick' | 'beforeOperation' | 'afterOperation',
  operation: string,
  records: BillRecord[],
) => boolean;

/** 自定义操作只对服务器上同一版暂存单执行。编辑中不提交未保存输入，也不带入处理器或参数。 */
export function useBillCommands(
  published: PublishedBill,
  blocked: boolean,
  notify: OperationEvent,
  clear?: () => void,
  retainFailed?: (ids: Set<string>) => void,
) {
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const { definition, orgId, publishedVersion, permissions } = published;
  const revision = { objectKey: definition.objectKey, publishedVersion, expectedOrgId: orgId };
  const feedback = useOperationFeedback();
  type Command = {
    records: BillRecord[];
    command: BillButtonCommand;
    preflight?: BillActionResult[];
  };
  // 逐单预览失败的单据只保留错误，不在点击确认后重新发起写入。
  function readyRecords({ records, preflight }: Command) {
    if (!preflight) return records;
    const ready = new Set(preflight.filter((item) => item.success).map((item) => item.id));
    return records.filter((record) => ready.has(record.id));
  }
  const [dialog, setDialog] = useState<
    Command & { results: BillActionResult[]; preview: boolean; version: number; org: string }
  >();
  const preview = useCommandMutation({
    mutationFn: ({ records, command }: Command) =>
      billApi.previewAction(revision, records, command),
    onSuccess: (results, params) =>
      setDialog({ ...params, results, preview: true, version: publishedVersion, org: orgId }),
  });
  const mutation = useCommandMutation({
    mutationFn: async (params: Command) => {
      const { records, command, preflight } = params;
      if (records.length > 1) {
        const results = await billApi.executeBatch(revision, readyRecords(params), command);
        if (!preflight) return results;
        const byId = new Map(results.map((result) => [result.id, result]));
        return preflight.map((row) => (row.success ? byId.get(row.id)! : row));
      }
      await billApi.execute(revision, records[0]!, command.id);
      return null;
    },
    onSuccess: (results, { records, command }) => {
      const failed = new Set(results?.filter((item) => !item.success).map((item) => item.id) ?? []);
      const successful = records.filter((record) => !failed.has(record.id));
      if (results)
        setDialog({
          records,
          command,
          results,
          preview: false,
          version: publishedVersion,
          org: orgId,
        });
      else {
        setDialog(undefined);
        feedback.success(command.name + '成功');
      }
      if (failed.size) retainFailed?.(failed);
      else clear?.();
      if (!successful.length) return;
      notify('afterOperation', command.id, successful);
      invalidateRelatedBills(client);
      return refreshEditQueries(client, [
        billQueryKeys.lists(definition.objectKey),
        ...successful.map((record) => billQueryKeys.detail(revision, record.id)),
      ]);
    },
  });
  const pending = mutation.isPending || preview.isPending;
  function perform(params: Command) {
    if (!blocked && !pending && notify('beforeOperation', params.command.id, readyRecords(params)))
      mutation.mutate(params);
  }
  function action(
    command: BillButtonCommand,
    selected?: BillRecord | BillRecord[],
  ): PermissionAction | undefined {
    const key = 'command_' + command.id;
    if (
      command.operation !== 'custom' ||
      !permissions.includes(key) ||
      !permissions.includes('save') ||
      !permissions.includes('detail')
    )
      return;
    const chosen = selected ?? [];
    const records = Array.isArray(chosen) ? chosen : [chosen];
    const disabled =
      blocked ||
      pending ||
      !records.length ||
      records.length > 100 ||
      (!command.batchMode && records.length > 1) ||
      records.some(
        (record) =>
          !allowsRowAction(record, 'save') ||
          !isStandardBillEditable(record.billStatus) ||
          (!!command.enabledWhen &&
            !matches(command.enabledWhen, definition.entities[0]!, record.values)),
      );
    const active = mutation.isPending ? mutation.variables : preview.variables;
    return {
      key,
      label: commandLabel(command),
      disabled,
      loading:
        pending && active?.records[0]?.id === records[0]?.id && active?.command.id === command.id,
      onClick: () => {
        if (disabled || !notify('buttonClick', command.id, records)) return;
        const params = { records, command };
        if (command.preview) {
          preview.mutate(params);
          return;
        }
        const subject =
          records.length === 1 ? '“' + records[0]!.number + '”' : records.length + ' 张单据';
        const batchHint =
          command.batchMode === 'GROUP'
            ? '整组提交，任一单据失败则全部回滚。'
            : '逐单提交，失败不影响其他单据。';
        void confirm({
          type: 'normal',
          title: command.name,
          description:
            '确定对' +
            subject +
            '执行“' +
            command.name +
            '”吗？' +
            (records.length > 1 ? batchHint : ''),
          onConfirm: async () => {
            if (notify('beforeOperation', command.id, records)) await mutation.mutateAsync(params);
          },
        });
      },
    };
  }
  const report =
    dialog && dialog.version === publishedVersion && dialog.org === orgId
      ? {
          ...dialog,
          pending,
          blocked,
          close: () => setDialog(undefined),
          submit: () =>
            perform({
              records: dialog.records,
              command: dialog.command,
              preflight: dialog.command.batchMode === 'EACH' ? dialog.results : undefined,
            }),
        }
      : undefined;
  return { action, pending, report };
}
