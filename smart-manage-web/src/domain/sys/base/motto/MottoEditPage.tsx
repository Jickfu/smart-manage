import { useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { mottoApi } from './api';
import { normalizeMottoContent, periodOptions } from './mottoPresentation';
import { mottoAccess } from './permissions';
import { mottoQueryKeys } from './queryKeys';
import type { MottoPeriod } from './types';

interface Props {
  open: boolean;
  mottoId?: string;
  onClose: () => void;
}

export default function MottoEditPage({ open, mottoId, onClose }: Props) {
  const queryClient = useQueryClient();
  const { can } = usePermissionAccess(mottoAccess.prefix);
  const editable = can(mottoAccess.permissions.save);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: mottoQueryKeys.detail(mottoId),
    queryFn: () => mottoApi.detail(mottoId!),
    enabled: Boolean(open && mottoId),
    staleTime: 0,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const initialValues = useMemo(
    () => (detail ? { period: detail.period, content: detail.content } : {}),
    [detail],
  );
  const fields: EditField[] = [
    {
      label: '时段',
      dataIndex: 'period',
      type: 'select',
      options: periodOptions,
      placeholder: '请选择时段',
      fullWidth: true,
      disabled: !editable,
      rules: [{ required: true, message: '请选择时段' }],
    },
    {
      label: '箴言内容',
      dataIndex: 'content',
      type: 'textarea',
      placeholder: '请输入箴言，最多100个字符',
      fullWidth: true,
      disabled: !editable,
      rules: [
        { required: true, transform: normalizeMottoContent, message: '请输入箴言内容' },
        {
          // 与服务端一致，按 Unicode 码点计数，文本允许自动折行但不保存强制换行。
          validator: async (_rule, value?: string) => {
            const content = value?.trim() ?? '';
            if (Array.from(content).length > 100) throw new Error('箴言内容不能超过100个字符');
            if (/[\p{Cc}\p{Cs}\p{Zl}\p{Zp}]/u.test(content)) {
              throw new Error('箴言内容不能包含换行或控制字符');
            }
          },
        },
      ],
    },
  ];
  const saveMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) =>
      mottoApi.save({
        id: mottoId,
        version: detail?.version,
        period: values.period as MottoPeriod,
        content: normalizeMottoContent(values.content as string),
      }),
    successMessage: mottoId ? '保存成功' : '新增成功',
    onSuccess: (id) => {
      // 列表在后台刷新，不能让上一笔保存的等待状态锁住随后打开的弹框。
      onClose();
      queryClient.removeQueries({ queryKey: mottoQueryKeys.detail(id) });
      void queryClient.invalidateQueries({ queryKey: mottoQueryKeys.lists() });
    },
  });

  return (
    <ModalEditPage
      title="箴言"
      access={mottoAccess}
      open={open}
      onClose={onClose}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      loading={isInitialQueryPending(detailQuery)}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => {
        if (open && mottoId) void detailQuery.refetch();
      }}
      onSave={async (values) => {
        if (editable) await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
    />
  );
}
