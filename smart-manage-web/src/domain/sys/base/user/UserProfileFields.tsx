import { usePasswordPolicy } from '@/security/usePasswordPolicy';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { Button, Form, Input, Select, Upload } from 'antd';
import { BeijingDatePicker as DatePicker } from '@/domain/common/component/BeijingDatePicker';
import type { UploadProps } from 'antd';
import { businessAttachmentApi } from '@/domain/common/attachment/api';
import { UserAvatar } from './UserAvatar';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';

interface UserProfileFieldsProps {
  editable: boolean;
  isAddNew: boolean;
  canReadSensitive: boolean;
  contactAccessChanged: boolean;
  onRecheckContact?: () => void;
  avatarUploading: boolean;
  onProfileChange: () => void;
  onUploadingChange: (uploading: boolean) => void;
}

const AVATAR_ACCEPT = 'image/jpeg,image/png,image/webp';
const ALLOWED_AVATAR_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp']);
export function UserProfileFields({
  editable,
  isAddNew,
  canReadSensitive,
  contactAccessChanged,
  onRecheckContact,
  avatarUploading,
  onProfileChange,
  onUploadingChange,
}: UserProfileFieldsProps) {
  const { hint: passwordPolicyHint, rule: passwordPolicyRule } = usePasswordPolicy(isAddNew);
  const feedback = useOperationFeedback();
  const form = Form.useFormInstance();
  const name = Form.useWatch('name', form) as string | undefined;
  const number = Form.useWatch('number', form) as string | undefined;
  const username = Form.useWatch('username', form) as string | undefined;
  const avatar = Form.useWatch('avatar', form) as string | undefined;
  const avatarAttachmentId = Form.useWatch('avatarAttachmentId', form) as string | undefined;
  const phoneChanged = Form.useWatch('phoneChanged', form) as string | undefined;
  const emailChanged = Form.useWatch('emailChanged', form) as string | undefined;
  const phoneProtected = !isAddNew && !canReadSensitive && phoneChanged !== 'true';
  const emailProtected = !isAddNew && !canReadSensitive && emailChanged !== 'true';
  const customRequest: UploadProps['customRequest'] = async ({ file, onSuccess, onError }) => {
    onUploadingChange(true);
    try {
      const sourceFile = file as File;
      const attachment = await businessAttachmentApi.upload('sys.base.user-avatar', sourceFile);
      const reader = new FileReader();
      reader.onload = () => {
        if (form.getFieldValue('avatarAttachmentId') === attachment.id) {
          form.setFieldValue('avatar', String(reader.result));
        }
      };
      reader.readAsDataURL(sourceFile);
      form.setFieldValue('avatarAttachmentId', attachment.id);
      form.setFieldValue('avatarUploadSessionId', attachment.uploadSessionId);
      // setFieldValue 不触发表单的 onValuesChange，单独记录用户头像操作。
      onProfileChange();
      onSuccess?.(attachment);
    } catch (error) {
      feedback.fromError(error, '头像上传失败');
      onError?.(error as Error);
    } finally {
      onUploadingChange(false);
    }
  };
  const beforeUpload: UploadProps['beforeUpload'] = (file) => {
    if (ALLOWED_AVATAR_TYPES.has(file.type)) return true;
    feedback.warning('头像仅支持 JPG、PNG、WebP 格式');
    return Upload.LIST_IGNORE;
  };

  return (
    <div className="sm-user-profile-layout">
      <Form.Item name="avatar" hidden>
        <Input />
      </Form.Item>
      <Form.Item name="avatarAttachmentId" hidden>
        <Input />
      </Form.Item>
      <Form.Item name="avatarUploadSessionId" hidden>
        <Input />
      </Form.Item>
      <Form.Item name="phoneChanged" hidden>
        <Input />
      </Form.Item>
      <Form.Item name="emailChanged" hidden>
        <Input />
      </Form.Item>
      <div className="sm-user-profile-avatar">
        {editable ? (
          <div className="sm-user-avatar-upload">
            <UserAvatar name={name} number={number} username={username} src={avatar} size={120} />
            {avatarAttachmentId ? (
              <div className="sm-user-avatar-upload-mask">
                <button
                  type="button"
                  onClick={() => {
                    form.setFieldValue('avatar', undefined);
                    form.setFieldValue('avatarAttachmentId', undefined);
                    form.setFieldValue('avatarUploadSessionId', undefined);
                    onProfileChange();
                  }}
                >
                  删除头像
                </button>
              </div>
            ) : (
              <div className="sm-user-avatar-upload-mask sm-user-avatar-upload-mask--full">
                <Upload
                  className="sm-user-avatar-upload-control sm-user-avatar-upload-control--full"
                  accept={AVATAR_ACCEPT}
                  disabled={avatarUploading}
                  beforeUpload={beforeUpload}
                  maxCount={1}
                  showUploadList={false}
                  customRequest={customRequest}
                >
                  <button type="button" disabled={avatarUploading}>
                    {avatarUploading ? '上传中' : '上传头像'}
                  </button>
                </Upload>
              </div>
            )}
          </div>
        ) : (
          <UserAvatar name={name} number={number} username={username} src={avatar} size={120} />
        )}
      </div>
      <div className="sm-user-profile-sections">
        <section className="sm-user-profile-section">
          <h3 className="sm-user-profile-section-title">人员信息</h3>
          <FormFieldGrid>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                name="name"
                label="姓名"
                rules={[
                  { required: true, message: '姓名不能为空' },
                  { max: 255, message: '姓名不能超过255个字符' },
                ]}
              >
                <Input variant="underlined" disabled={!editable} />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                name="number"
                label="工号"
                rules={[
                  { required: true, message: '工号不能为空' },
                  { max: 100, message: '工号不能超过100个字符' },
                ]}
              >
                <Input variant="underlined" disabled={!editable} />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell>
              <Form.Item className="sm-edit-field-content" name="gender" label="性别">
                <Select
                  variant="underlined"
                  allowClear
                  disabled={!editable}
                  options={[
                    { label: '男', value: 'MALE' },
                    { label: '女', value: 'FEMALE' },
                  ]}
                />
              </Form.Item>
            </FormFieldCell>
            <FormFieldCell>
              <Form.Item className="sm-edit-field-content" name="birthday" label="生日">
                <DatePicker
                  className="sm-user-profile-control"
                  variant="underlined"
                  disabled={!editable}
                />
              </Form.Item>
            </FormFieldCell>
          </FormFieldGrid>
        </section>
        <section className="sm-user-profile-section">
          <h3 className="sm-user-profile-section-title">账号信息</h3>
          <FormFieldGrid>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                name="username"
                label="用户名"
                rules={[{ required: true, message: '用户名不能为空' }]}
              >
                <Input variant="underlined" disabled={!editable} maxLength={100} />
              </Form.Item>
            </FormFieldCell>
            {isAddNew && (
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="password"
                  label="初始密码"
                  rules={[passwordPolicyRule]}
                  tooltip={passwordPolicyHint}
                >
                  <Input.Password
                    variant="underlined"
                    disabled={!editable}
                    autoComplete="new-password"
                  />
                </Form.Item>
              </FormFieldCell>
            )}
            {contactAccessChanged ? (
              <FormFieldCell fullWidth>
                <Form.Item className="sm-edit-field-content" label="联系方式">
                  {onRecheckContact ? (
                    <>
                      手机和邮箱的读取权限与详情不一致。
                      {/* 重新核对只读取数据，只读表单也可使用。 */}
                      <Button type="link" disabled={false} onClick={onRecheckContact}>
                        重新核对
                      </Button>
                    </>
                  ) : (
                    '手机和邮箱的读取权限变化或复核失败，本次保存不修改联系方式。'
                  )}
                </Form.Item>
              </FormFieldCell>
            ) : (
              <>
                <FormFieldCell>
                  <Form.Item
                    className="sm-edit-field-content"
                    name="phone"
                    label="手机"
                    rules={
                      phoneProtected
                        ? undefined
                        : [{ pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确' }]
                    }
                    tooltip={
                      editable && phoneProtected ? (
                        <Button
                          type="link"
                          onClick={() => {
                            form.setFieldValue('phone', '');
                            form.setFieldValue('phoneChanged', 'true');
                            onProfileChange();
                          }}
                        >
                          重新填写手机号
                        </Button>
                      ) : undefined
                    }
                  >
                    <Input variant="underlined" disabled={!editable || phoneProtected} />
                  </Form.Item>
                </FormFieldCell>
                <FormFieldCell>
                  <Form.Item
                    className="sm-edit-field-content"
                    name="email"
                    label="邮箱"
                    rules={
                      emailProtected
                        ? undefined
                        : [
                            { type: 'email', message: '邮箱格式不正确' },
                            { max: 255, message: '邮箱不能超过255个字符' },
                          ]
                    }
                    tooltip={
                      editable && emailProtected ? (
                        <Button
                          type="link"
                          onClick={() => {
                            form.setFieldValue('email', '');
                            form.setFieldValue('emailChanged', 'true');
                            onProfileChange();
                          }}
                        >
                          重新填写邮箱
                        </Button>
                      ) : undefined
                    }
                  >
                    <Input variant="underlined" disabled={!editable || emailProtected} />
                  </Form.Item>
                </FormFieldCell>
              </>
            )}
          </FormFieldGrid>
        </section>
      </div>
    </div>
  );
}
