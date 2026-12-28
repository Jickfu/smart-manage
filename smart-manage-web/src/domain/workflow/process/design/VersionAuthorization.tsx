import { useState } from 'react';
import { Alert, Button, Form, Input } from 'antd';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useQueryClient } from '@tanstack/react-query';
import AppModal from '@/domain/common/component/AppModal';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { designAccess } from './permissions';
import { designApi } from './api';
import { designKeys } from './queryKeys';
import { managementKeys } from '../management/queryKeys';
import type { Definition } from './types';

interface Props {
  definitionId: string;
  release: Definition;
}
export function VersionAuthorization({ definitionId, release }: Props) {
  const administrator = useUserStore(selectIsAdministrator);
  const { can } = usePermissionAccess(designAccess.prefix);
  const [reason, setReason] = useState<string>();
  const queryClient = useQueryClient();
  const authorized = release.automationAuthorized;
  const action = authorized ? '收回授权' : '恢复授权';
  const update = useCommandMutation({
    mutationFn: designApi.authorize,
    successMessage: authorized
      ? '已收回该版本的自动执行授权'
      : '已恢复授权。挂起步骤仍需人工恢复。',
    onSuccess: async () => {
      setReason(undefined);
      // 版本授权影响方案启用资格，同步发布记录与方案，保留正在编辑的定义草稿。
      await Promise.all(
        [designKeys.versions(definitionId), managementKeys.all].map((queryKey) =>
          queryClient.invalidateQueries({ queryKey }, { throwOnError: true }),
        ),
      );
    },
  });
  if (typeof authorized !== 'boolean') return null;
  const canAuthorize = administrator && can(designAccess.permissions.publish);
  if (!canAuthorize && reason !== undefined) setReason(undefined);
  return (
    <>
      <Alert
        showIcon
        type={authorized ? 'info' : 'warning'}
        title={authorized ? '自动执行已授权' : '自动执行授权已收回'}
        action={
          canAuthorize && (
            <Button
              size="small"
              danger={authorized}
              disabled={update.isPending}
              onClick={() => setReason('')}
            >
              {action}
            </Button>
          )
        }
      />
      {canAuthorize && reason !== undefined && (
        <AppModal
          title={action + ' · ' + release.name + ' V' + release.publishedVersion}
          open
          width={520}
          bodyMode="fixed"
          closeDisabled={update.isPending}
          onCancel={() => setReason(undefined)}
          footer={
            <>
              <Button disabled={update.isPending} onClick={() => setReason(undefined)}>
                取消
              </Button>
              <Button
                type="primary"
                danger={authorized}
                loading={update.isPending}
                disabled={!reason.trim() || reason.length > 500}
                onClick={() =>
                  update.mutate({
                    id: release.id,
                    version: release.version,
                    enabled: !authorized,
                    reason: reason.trim(),
                  })
                }
              >
                {action}
              </Button>
            </>
          }
        >
          <div className="sm-wf-fields sm-wf-dialog sm-wf-dialog-compact">
            <p>
              {authorized
                ? '新提交的单据不能再使用该版本。进行中的实例不能执行脚本、业务服务或登记变量消息。已登记的消息仍会投递。'
                : '该版本将重新允许执行脚本、业务服务和登记变量消息。已挂起的步骤仍需授权人员手动恢复。'}
            </p>
            <Form layout="vertical" variant="underlined" className="sm-edit-form">
              <FormFieldGrid maxColumns={1}>
                <FormFieldCell>
                  <Form.Item label="操作理由" required className="sm-edit-field-content">
                    <Input.TextArea
                      required
                      rows={4}
                      showCount
                      maxLength={500}
                      disabled={update.isPending}
                      value={reason}
                      onChange={(event) => setReason(event.target.value)}
                    />
                  </Form.Item>
                </FormFieldCell>
              </FormFieldGrid>
            </Form>
          </div>
        </AppModal>
      )}
    </>
  );
}
