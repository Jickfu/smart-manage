import { usePasswordPolicy } from '@/security/usePasswordPolicy';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useState } from 'react';
import { Button, Form, Input, Select } from 'antd';
import ArrowLeftOutlined from '@ant-design/icons/ArrowLeftOutlined';
import { sm2 } from 'sm-crypto';
import AppModal from '@/domain/common/component/AppModal';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import {
  getCurrentPasswordPublicKey,
  updateCurrentUserContact,
  updateCurrentUserPassword,
  verifyCurrentUserPassword,
  requestCurrentPasswordEmailCode,
  updateCurrentUserPasswordByEmail,
  requestCurrentEmailCode,
  bindCurrentEmail,
  renameCurrentUser,
} from '@/api/user';
import type { UserInfoVO } from '@/types/api';
import { useWorkbenchStore } from '@/stores/workbench';

export type CredentialType = 'PHONE' | 'EMAIL' | 'PASSWORD' | 'USERNAME';

interface PersonalCredentialModalProps {
  type: CredentialType;
  onClose: () => void;
  onProfileSaved: (profile: UserInfoVO) => void;
  onReauthenticationRequired: () => void;
  emailPasswordAvailable: boolean;
}

interface VerifyValues {
  verificationMethod: 'PASSWORD' | 'EMAIL';
  password?: string;
}

interface ChangeValues {
  value: string;
  confirmValue?: string;
  code?: string;
}

const TITLES: Record<CredentialType, string> = {
  PHONE: '更改手机号',
  EMAIL: '更改邮箱',
  PASSWORD: '更改密码',
  USERNAME: '更改用户名',
};

const NEW_VALUE_LABELS: Record<CredentialType, string> = {
  PHONE: '新手机号',
  EMAIL: '新邮箱',
  PASSWORD: '新密码',
  USERNAME: '新用户名',
};

export default function PersonalCredentialModal({
  type,
  onClose,
  onProfileSaved,
  onReauthenticationRequired,
  emailPasswordAvailable,
}: PersonalCredentialModalProps) {
  const { hint: passwordPolicyHint, rule: passwordPolicyRule } = usePasswordPolicy(
    type === 'PASSWORD',
  );
  const feedback = useOperationFeedback();
  const [verifyForm] = Form.useForm<VerifyValues>();
  const [changeForm] = Form.useForm<ChangeValues>();
  const [step, setStep] = useState<'verify' | 'change'>('verify');
  const [saving, setSaving] = useState(false);
  const [emailCodeSent, setEmailCodeSent] = useState(false);
  const verificationMethod = Form.useWatch('verificationMethod', verifyForm);

  const next = async () => {
    let values: VerifyValues;
    try {
      values = await verifyForm.validateFields();
    } catch {
      return;
    }
    setSaving(true);
    try {
      if (type === 'PASSWORD' && values.verificationMethod === 'EMAIL') {
        await requestCurrentPasswordEmailCode();
        changeForm.setFieldValue('code', '');
        feedback.success('验证码已发送到当前已验证邮箱');
      } else if (type === 'PASSWORD') {
        const publicKey = await getCurrentPasswordPublicKey();
        const encryptedPassword = sm2.doEncrypt(values.password ?? '', publicKey, 1);
        await verifyCurrentUserPassword(encryptedPassword);
      }
      setStep('change');
    } catch (error) {
      feedback.fromError(error, '验证失败');
    } finally {
      setSaving(false);
    }
  };

  const submit = async () => {
    if (saving) return;
    // 密码策略校验可能等待网络，期间不能返回上一步或关闭后继续提交。
    setSaving(true);
    try {
      const verification = await verifyForm.validateFields().catch(() => undefined);
      if (!verification) return;
      const change = await changeForm.validateFields().catch(() => undefined);
      if (!change) return;

      // 改密、改名和绑定邮箱会撤销当前会话，必须在提交前完成工作台关闭检查。
      const bindingEmail = type === 'EMAIL' && emailCodeSent;
      const requiresLogin = type === 'PASSWORD' || type === 'USERNAME' || bindingEmail;
      if (requiresLogin && !(await useWorkbenchStore.getState().checkAllDirty())) return;
      if (bindingEmail) {
        await bindCurrentEmail(change.value.trim(), change.code ?? '');
        feedback.success('邮箱已验证并绑定，请重新登录');
        onReauthenticationRequired();
        return;
      }
      const publicKey = await getCurrentPasswordPublicKey();
      const encryptedPassword = verification.password
        ? sm2.doEncrypt(verification.password, publicKey, 1)
        : '';
      if (type === 'PASSWORD') {
        const encryptedNewPassword = sm2.doEncrypt(change.value, publicKey, 1);
        if (verification.verificationMethod === 'EMAIL') {
          await updateCurrentUserPasswordByEmail(change.code ?? '', encryptedNewPassword);
        } else {
          await updateCurrentUserPassword(encryptedPassword, encryptedNewPassword);
        }
        feedback.success('密码已修改，请重新登录');
        onReauthenticationRequired();
      } else if (type === 'USERNAME') {
        await renameCurrentUser(change.value.trim(), encryptedPassword);
        feedback.success('用户名已修改，请重新登录');
        onReauthenticationRequired();
      } else if (type === 'EMAIL') {
        await requestCurrentEmailCode(encryptedPassword, change.value.trim());
        setEmailCodeSent(true);
        feedback.success('验证码已发送到新邮箱');
      } else {
        const profile = await updateCurrentUserContact({
          verificationMethod: 'PASSWORD',
          password: encryptedPassword,
          type,
          value: change.value.trim(),
        });
        onProfileSaved(profile);
        feedback.success('手机号已修改');
        onClose();
      }
    } catch (error) {
      feedback.fromError(error, '操作失败');
    } finally {
      setSaving(false);
    }
  };

  return (
    <AppModal
      title={TITLES[type]}
      open
      width={520}
      bodyMode="natural"
      closeDisabled={saving}
      onCancel={onClose}
      footer={
        <>
          <Button disabled={saving} onClick={onClose}>
            取消
          </Button>
          {step === 'verify' ? (
            <Button type="primary" loading={saving} onClick={() => void next()}>
              下一步
            </Button>
          ) : (
            <Button type="primary" loading={saving} onClick={() => void submit()}>
              {type === 'EMAIL' && !emailCodeSent ? '发送验证码' : '确定'}
            </Button>
          )}
        </>
      }
    >
      <div className="sm-personal-credential">
        {step === 'change' && (
          <Button
            className="sm-personal-credential-back"
            type="text"
            icon={<ArrowLeftOutlined />}
            disabled={saving}
            onClick={() => {
              if (emailCodeSent) {
                setEmailCodeSent(false);
                changeForm.setFieldValue('code', '');
              }
              setStep('verify');
            }}
          >
            返回验证
          </Button>
        )}
        <Form
          form={verifyForm}
          layout="vertical"
          className="sm-edit-form"
          disabled={saving}
          initialValues={{ verificationMethod: 'PASSWORD' }}
          hidden={step !== 'verify'}
        >
          <FormFieldGrid maxColumns={1}>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                name="verificationMethod"
                label="验证方式"
              >
                <Select
                  variant="underlined"
                  options={[
                    { value: 'PASSWORD', label: '原密码验证' },
                    ...(type === 'PASSWORD' && emailPasswordAvailable
                      ? [{ value: 'EMAIL' as const, label: '邮箱验证码' }]
                      : []),
                  ]}
                  popupMatchSelectWidth
                />
              </Form.Item>
            </FormFieldCell>
            <Form.Item
              noStyle
              shouldUpdate={(previous, current) =>
                previous.verificationMethod !== current.verificationMethod
              }
            >
              {({ getFieldValue }) =>
                getFieldValue('verificationMethod') === 'PASSWORD' ? (
                  <FormFieldCell>
                    <Form.Item
                      className="sm-edit-field-content"
                      name="password"
                      label="密码"
                      rules={[{ required: true, message: '请输入当前密码' }]}
                    >
                      <Input.Password variant="underlined" autoComplete="current-password" />
                    </Form.Item>
                  </FormFieldCell>
                ) : (
                  <div className="sm-personal-credential-email-tip">
                    验证码将发送到当前账号已验证的邮箱。
                  </div>
                )
              }
            </Form.Item>
          </FormFieldGrid>
        </Form>
        <Form
          form={changeForm}
          onValuesChange={(changed) => {
            // 验证码只对应发送时的邮箱，修正地址后必须重新发送。
            if (emailCodeSent && 'value' in changed) {
              setEmailCodeSent(false);
              changeForm.setFieldValue('code', '');
            }
          }}
          layout="vertical"
          className="sm-edit-form"
          disabled={saving}
          hidden={step !== 'change'}
        >
          <FormFieldGrid maxColumns={1}>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                name="value"
                label={NEW_VALUE_LABELS[type]}
                tooltip={type === 'PASSWORD' ? passwordPolicyHint : undefined}
                rules={[
                  ...(type === 'PASSWORD'
                    ? [passwordPolicyRule]
                    : [{ required: true, message: '请输入新值' }]),
                  ...(type === 'EMAIL'
                    ? [{ type: 'email' as const, message: '邮箱格式不正确' }]
                    : []),
                  ...(type === 'PHONE'
                    ? [{ pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确' }]
                    : []),
                ]}
              >
                {type === 'PASSWORD' ? (
                  <Input.Password variant="underlined" autoComplete="new-password" />
                ) : (
                  <Input
                    variant="underlined"
                    maxLength={type === 'PHONE' ? 11 : type === 'EMAIL' ? 255 : 100}
                  />
                )}
              </Form.Item>
            </FormFieldCell>
            {type === 'EMAIL' && emailCodeSent && (
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="code"
                  label="邮箱验证码"
                  rules={[
                    { required: true, message: '请输入邮箱验证码' },
                    { pattern: /^\d{6}$/, message: '请输入6位邮箱验证码' },
                  ]}
                >
                  <Input
                    variant="underlined"
                    maxLength={6}
                    inputMode="numeric"
                    autoComplete="one-time-code"
                  />
                </Form.Item>
              </FormFieldCell>
            )}
            {type === 'PASSWORD' && (
              <>
                {verificationMethod === 'EMAIL' && (
                  <FormFieldCell>
                    <Form.Item
                      className="sm-edit-field-content"
                      name="code"
                      label="邮箱验证码"
                      rules={[
                        { required: true, message: '请输入邮箱验证码' },
                        { pattern: /^\d{6}$/, message: '请输入6位邮箱验证码' },
                      ]}
                    >
                      <Input
                        variant="underlined"
                        maxLength={6}
                        inputMode="numeric"
                        autoComplete="one-time-code"
                      />
                    </Form.Item>
                  </FormFieldCell>
                )}
                <FormFieldCell>
                  <Form.Item
                    className="sm-edit-field-content"
                    name="confirmValue"
                    label="确认新密码"
                    dependencies={['value']}
                    rules={[
                      { required: true, message: '请再次输入新密码' },
                      ({ getFieldValue }) => ({
                        validator: (_: unknown, value: string) =>
                          !value || getFieldValue('value') === value
                            ? Promise.resolve()
                            : Promise.reject(new Error('两次输入的密码不一致')),
                      }),
                    ]}
                  >
                    <Input.Password variant="underlined" autoComplete="new-password" />
                  </Form.Item>
                </FormFieldCell>
              </>
            )}
          </FormFieldGrid>
        </Form>
      </div>
    </AppModal>
  );
}
