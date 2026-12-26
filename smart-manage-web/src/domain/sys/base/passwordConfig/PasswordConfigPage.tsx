import { useMemo, useState } from 'react';
import { Result } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import EditPage, { type EditField } from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { passwordConfigApi } from './api';
import { passwordConfigAccess } from './permissions';
import { passwordConfigQueryKeys } from './queryKeys';
import { passwordPolicyQueryKey } from '@/security/usePasswordPolicy';
import { selectIsAdministrator, useUserStore } from '@/stores/user';

const fields: EditField[] = [
  {
    label: '密码最小长度',
    dataIndex: 'minLength',
    type: 'number',
    tooltip: '允许设置为4～64位；长度过短会降低安全性。',
    rules: [{ required: true, type: 'integer', min: 4, max: 64, message: '请输入4～64的整数' }],
  },
  {
    label: '启用密码复杂度',
    dataIndex: 'complexityEnabled',
    type: 'switch',
    tooltip: '启用后必须同时包含大写字母、小写字母、数字和特殊字符。',
  },
];

export default function PasswordConfigPage(props: PageComponentProps) {
  const administrator = useUserStore(selectIsAdministrator);
  if (!administrator) return <Result status="403" title="仅管理员可维护密码策略" />;
  return <PasswordConfigEditor {...props} />;
}

function PasswordConfigEditor({ appNumber, tabKey }: PageComponentProps) {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const { can } = usePermissionAccess(passwordConfigAccess.prefix);
  const canSave = can(passwordConfigAccess.permissions.save);
  const [savedVersion, setSavedVersion] = useState<number>();
  const query = useQuery({
    queryKey: passwordConfigQueryKeys.singleton,
    queryFn: passwordConfigApi.singleton,
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(query.data);
  const detail = snapshot.data;
  const refreshRequired = savedVersion !== undefined && savedVersion === query.data?.version;
  const initialValues = useMemo(() => (detail ? { ...detail } : {}), [detail]);
  const error = getBlockingQueryError({
    error: query.error,
    data: refreshRequired ? undefined : query.data,
  });
  const saveMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => {
      if (!detail) throw new Error('请先加载密码策略');
      return passwordConfigApi.save({
        id: detail.id,
        version: detail.version,
        minLength: values.minLength as number,
        complexityEnabled: values.complexityEnabled as boolean,
      });
    },
    onSuccess: async () => {
      // 保存后旧版本失效。公共规则首查可能还在途，先取消以免复用提交前的响应。
      setSavedVersion(detail?.version);
      await queryClient.cancelQueries({ queryKey: passwordPolicyQueryKey });
      const [detailResult, policyResult] = await Promise.allSettled([
        query.refetch({ throwOnError: true }),
        queryClient.invalidateQueries({ queryKey: passwordPolicyQueryKey }, { throwOnError: true }),
      ]);
      if (detailResult.status === 'rejected') {
        feedback.warning('密码策略已保存，详情刷新失败，请重试加载');
      } else if (policyResult.status === 'rejected') {
        feedback.warning('密码策略已保存，已打开的密码表单将在提交时重试加载规则');
      } else {
        feedback.success('密码策略已保存');
      }
    },
  });
  return (
    <EditPage
      title="密码策略"
      access={passwordConfigAccess}
      sections={[
        {
          ...editFormSection('policy', '密码要求', fields),
          notice: {
            key: 'password-policy-effect',
            title: '保存后对新设、修改和重置的密码立即生效。现有密码仍可登录，不会触发强制改密。',
          },
        },
      ]}
      snapshot={snapshot}
      editable={canSave}
      saveBlocked={!detail || refreshRequired || !canSave}
      initialValues={initialValues}
      operationType={OperationType.EDIT}
      closeGuard={{ appNumber, tabKey }}
      loading={isInitialQueryPending(query)}
      error={error}
      onRetry={() => query.refetch()}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      headerActions={[{ builtin: 'save' }]}
    />
  );
}
