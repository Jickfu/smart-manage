import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useState } from 'react';
import { Button, Upload } from 'antd';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import EditOutlined from '@ant-design/icons/EditOutlined';
import UploadOutlined from '@ant-design/icons/UploadOutlined';
import type { UploadProps } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { businessAttachmentApi } from '@/domain/common/attachment/api';
import { UserAvatar } from '@/domain/sys/base/user/UserAvatar';
import type { UserInfoVO } from '@/types/api';
import { selectIsAdministrator } from '@/stores/user';
import { updateCurrentUserAvatar } from '@/api/user';
import '@/domain/sys/base/user/UserEditPage.css';
import CurrentLoginLogModal from './CurrentLoginLogModal';
import CurrentOperateLogModal from './CurrentOperateLogModal';
import PersonalCredentialModal, { type CredentialType } from './PersonalCredentialModal';
import PersonalInfoModal from './PersonalInfoModal';

interface PersonalSettingsModalProps {
  open: boolean;
  userInfo: UserInfoVO | null;
  onClose: () => void;
  onProfileSaved: (profile: UserInfoVO) => void;
  onReauthenticationRequired: () => void;
}

type AvatarUploadRequest = Parameters<NonNullable<UploadProps['customRequest']>>[0];

const AVATAR_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp']);

export default function PersonalSettingsModal({
  open,
  userInfo,
  onClose,
  onProfileSaved,
  onReauthenticationRequired,
}: PersonalSettingsModalProps) {
  const feedback = useOperationFeedback();
  const [avatarSaving, setAvatarSaving] = useState(false);
  const [credentialType, setCredentialType] = useState<CredentialType>();
  const [loginLogOpen, setLoginLogOpen] = useState(false);
  const [operateLogOpen, setOperateLogOpen] = useState(false);
  const [personalInfoOpen, setPersonalInfoOpen] = useState(false);

  const saveAvatar = async (upload?: AvatarUploadRequest) => {
    if (!userInfo) return;
    setAvatarSaving(true);
    try {
      const attachment = upload
        ? await businessAttachmentApi.upload('sys.base.user-avatar', upload.file as File)
        : undefined;
      // 只在服务端确认更改后刷新头像，冲突时不展示未生效的临时附件。
      const profile = await updateCurrentUserAvatar({
        expectedAvatarAttachmentId: userInfo.avatarAttachmentId,
        avatarAttachmentId: attachment?.id,
        uploadSessionId: attachment?.uploadSessionId,
      });
      onProfileSaved(profile);
      upload?.onSuccess?.(attachment);
      feedback.success('头像已更新');
    } catch (error) {
      feedback.fromError(error, '头像更新失败');
      upload?.onError?.(error as Error);
    } finally {
      setAvatarSaving(false);
    }
  };

  const rows = [
    { label: '姓名', value: userInfo?.name || '-' },
    { label: '公司', value: userInfo?.companyName || '-' },
    { label: '部门', value: userInfo?.currentOrgName || '-' },
  ];

  return (
    <>
      <AppModal
        title="个人设置"
        open={open}
        width={780}
        bodyMode="fixed"
        className="sm-personal-settings-modal"
        closeDisabled={avatarSaving}
        onCancel={onClose}
        footer={null}
      >
        <div className="sm-personal-settings-layout">
          <nav className="sm-personal-settings-nav" aria-label="个人设置栏目">
            <button type="button" className="sm-personal-settings-nav-item--active">
              账号信息
            </button>
            <button
              type="button"
              disabled={avatarSaving}
              onClick={() => setCredentialType('PASSWORD')}
            >
              修改密码
            </button>
          </nav>
          <section className="sm-personal-settings-content">
            <div className="sm-personal-settings-card">
              <div className="sm-personal-settings-avatar">
                <div className="sm-user-avatar-upload">
                  <UserAvatar
                    size={104}
                    name={userInfo?.name}
                    username={userInfo?.username}
                    src={userInfo?.avatar}
                  />
                  <div className="sm-user-avatar-upload-mask sm-user-avatar-upload-mask--full">
                    <Upload
                      className="sm-user-avatar-upload-control"
                      accept="image/jpeg,image/png,image/webp"
                      disabled={avatarSaving}
                      maxCount={1}
                      showUploadList={false}
                      customRequest={saveAvatar}
                      beforeUpload={(file) => {
                        if (AVATAR_TYPES.has(file.type)) return true;
                        feedback.warning('头像仅支持 JPG、PNG、WebP 格式');
                        return Upload.LIST_IGNORE;
                      }}
                    >
                      <button type="button" disabled={avatarSaving}>
                        <UploadOutlined /> 修改
                      </button>
                    </Upload>
                    {userInfo?.avatarAttachmentId && (
                      <button
                        type="button"
                        disabled={avatarSaving}
                        onClick={() => void saveAvatar()}
                      >
                        <DeleteOutlined /> 删除
                      </button>
                    )}
                  </div>
                </div>
              </div>

              {/* 头像与资料命令都返回完整资料，等待头像生效后再编辑以免旧响应覆盖新资料。 */}
              <div className="sm-personal-settings-info">
                {rows.map((row) => (
                  <div className="sm-personal-settings-row" key={row.label}>
                    <span>{row.label}</span>
                    <strong>{row.value}</strong>
                  </div>
                ))}
                {selectIsAdministrator({ userInfo }) ? (
                  <div className="sm-personal-settings-row">
                    <span>用户名</span>
                    <strong>{userInfo?.username}</strong>
                  </div>
                ) : (
                  <EditableRow
                    label="用户名"
                    disabled={avatarSaving}
                    value={userInfo?.username}
                    onEdit={() => setCredentialType('USERNAME')}
                  />
                )}
                <EditableRow
                  label="手机"
                  disabled={avatarSaving}
                  value={userInfo?.phone}
                  onEdit={() => setCredentialType('PHONE')}
                />
                <EditableRow
                  label="邮箱"
                  disabled={avatarSaving}
                  value={userInfo?.email}
                  onEdit={() => setCredentialType('EMAIL')}
                />
                <EditableRow
                  label="密码"
                  disabled={avatarSaving}
                  value="••••••••"
                  onEdit={() => setCredentialType('PASSWORD')}
                />
              </div>

              <div className="sm-personal-settings-footer">
                <Button
                  type="link"
                  disabled={avatarSaving}
                  onClick={() => setPersonalInfoOpen(true)}
                >
                  个人信息
                </Button>
                <Button type="link" onClick={() => setLoginLogOpen(true)}>
                  登录日志
                </Button>
                <Button type="link" onClick={() => setOperateLogOpen(true)}>
                  操作日志
                </Button>
              </div>
            </div>
          </section>
        </div>
      </AppModal>
      {credentialType && (
        <PersonalCredentialModal
          key={credentialType}
          type={credentialType}
          onClose={() => setCredentialType(undefined)}
          onProfileSaved={onProfileSaved}
          onReauthenticationRequired={onReauthenticationRequired}
          emailPasswordAvailable={Boolean(
            userInfo?.emailVerifiedAt && !selectIsAdministrator({ userInfo }),
          )}
        />
      )}
      <CurrentLoginLogModal open={loginLogOpen} onClose={() => setLoginLogOpen(false)} />
      <CurrentOperateLogModal open={operateLogOpen} onClose={() => setOperateLogOpen(false)} />
      <PersonalInfoModal
        open={personalInfoOpen}
        userInfo={userInfo}
        onClose={() => setPersonalInfoOpen(false)}
        onSaved={onProfileSaved}
      />
    </>
  );
}

function EditableRow({
  label,
  value,
  disabled,
  onEdit,
}: {
  label: string;
  value?: string;
  disabled: boolean;
  onEdit: () => void;
}) {
  return (
    <div className="sm-personal-settings-row">
      <span>{label}</span>
      <strong>{value || '-'}</strong>
      <Button
        type="text"
        disabled={disabled}
        icon={<EditOutlined />}
        aria-label={`修改${label}`}
        onClick={onEdit}
      />
    </div>
  );
}
