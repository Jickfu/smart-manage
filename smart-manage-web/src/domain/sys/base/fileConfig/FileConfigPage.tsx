import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useEffect } from 'react';
import { Alert, Form, Input, InputNumber, Select, Switch } from 'antd';
import { useMutation, useQuery } from '@tanstack/react-query';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useConfigEditor } from '@/domain/sys/base/configCommon/useConfigEditor';
import { fileConfigApi } from './api';
import { fileConfigAccess } from './permissions';
import type { FileConfigSaveForm } from './types';
import {
  activeLocation,
  changesLockedLocation,
  locksFtpAccount,
  isValidS3Endpoint,
  storageDraft,
} from './storageDraft';
import './FileConfigPage.css';

const FileConfigPage = ({ appNumber, tabKey }: PageComponentProps) => {
  const feedback = useOperationFeedback();
  const isAdministrator = useUserStore(selectIsAdministrator);
  const { can } = usePermissionAccess(fileConfigAccess.prefix);
  const writable = isAdministrator && can(fileConfigAccess.permissions.save);
  const [form] = Form.useForm<FileConfigSaveForm>();
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: ['sys', 'file-config', 'singleton'],
    queryFn: fileConfigApi.singleton,
  });
  const {
    data: config,
    capture,
    save,
    finish,
    blocked,
    refreshAfterSave,
    shell,
  } = useConfigEditor(appNumber, tabKey, query, writable);
  useEffect(() => {
    if (!config) return;
    form.resetFields();
    form.setFieldsValue({
      storageType: config.storageType,
      localDir: config.localDir,
      ftpHost: config.ftpHost,
      ftpPort: config.ftpPort ?? 21,
      ftpUsername: config.ftpUsername,
      ftpPassword: '',
      ftpDir: config.ftpDir,
      ftpPassiveMode: config.ftpPassiveMode ?? true,
      s3Endpoint: config.s3Endpoint,
      s3Region: config.s3Region ?? 'us-east-1',
      s3Bucket: config.s3Bucket,
      s3AccessKey: config.s3AccessKey,
      s3SecretKey: '',
      s3PathStyle: config.s3PathStyle ?? true,
    });
  }, [form, config]);
  const storageType = Form.useWatch('storageType', form) ?? 'LOCAL';
  const usernameLocked = locksFtpAccount(query.data);
  const moved = Form.useWatch(
    (values: FileConfigSaveForm) => changesLockedLocation(query.data, values),
    form,
  );
  const ftpUsername = Form.useWatch('ftpUsername', form);
  const checkFtpAccount =
    query.data?.locationLocked &&
    query.data.storageType === 'FTP' &&
    storageType === 'FTP' &&
    !usernameLocked &&
    ftpUsername &&
    ftpUsername !== query.data.ftpUsername;
  // 复用表单校验与互斥，凭据仅在发请求时从冻结的表单读取，不写入 Mutation 变量。
  const saveMutation = useCommandMutation({
    mutationFn: () => {
      const values = form.getFieldsValue();
      return fileConfigApi.save({
        ...storageDraft(values),
        storageType: values.storageType,
        id: config?.id,
        version: config?.version,
      });
    },
    successMessage: '存储配置保存成功',
    onSuccess: refreshAfterSave,
  });
  const testMutation = useMutation({
    mutationFn: () => {
      const draft = storageDraft(form.getFieldsValue());
      if ('ftpHost' in draft) return fileConfigApi.testFtp(draft);
      if ('s3Endpoint' in draft) return fileConfigApi.testS3(draft);
      return fileConfigApi.testLocal(draft);
    },
    onSuccess: (result) => feedback.success(result),
    onError: (error) => feedback.fromError(error),
  });
  const handleTest = () =>
    save(form, (values) => {
      const field =
        values.storageType === 'FTP'
          ? 'ftpPassword'
          : values.storageType === 'S3'
            ? 's3SecretKey'
            : undefined;
      if (field && !values[field]?.trim()) {
        finish();
        form.setFields([
          {
            name: field,
            errors: [
              field === 'ftpPassword'
                ? '测试连接时必须重新输入 FTP 密码'
                : '测试连接时必须重新输入 Secret Key',
            ],
          },
        ]);
        return;
      }
      testMutation.mutate(undefined, { onSettled: finish });
    });
  return (
    <EditPageShell
      title="存储配置"
      {...shell}
      actions={
        writable && (
          <PermissionActions
            prefix={fileConfigAccess.prefix}
            actions={[
              {
                key: 'save',
                label: '保存',
                permission: fileConfigAccess.permissions.save,
                type: 'primary',
                disabled: blocked || moved,
                loading: saveMutation.isPending,
                onClick: () =>
                  save(form, () => saveMutation.mutate(undefined, { onSettled: finish })),
              },
              {
                key: 'test',
                label:
                  storageType === 'LOCAL'
                    ? '检查本地目录'
                    : storageType === 'FTP'
                      ? '测试 FTP 连接'
                      : '检查 S3 存储桶',
                permission: fileConfigAccess.permissions.save,
                disabled: blocked,
                loading: testMutation.isPending,
                onClick: handleTest,
              },
            ]}
          />
        )
      }
    >
      <Form
        form={form}
        layout="vertical"
        className="sm-edit-form sm-file-config-form"
        disabled={blocked}
        inert={writable && blocked}
        onValuesChange={capture}
      >
        <EditSectionCollapse
          defaultActiveKeys={['storage']}
          items={[
            {
              key: 'storage',
              label: '存储设置',
              children: (
                <>
                  {query.data && (
                    <Alert
                      className="sm-file-config-state"
                      type={query.data.locationLocked ? 'warning' : 'info'}
                      showIcon
                      title={
                        query.data.id ? `当前生效：${activeLocation(query.data)}` : '尚未配置存储'
                      }
                      description={
                        query.data.locationLocked
                          ? checkFtpAccount
                            ? '更换账号前请核对绝对路径是否仍指向原物理目录，否则历史文件将无法访问。'
                            : usernameLocked
                              ? '仍有未清理的附件或文件制品。使用登录目录或相对目录时，存储位置和用户名均锁定，密码可以更换。'
                              : '仍有未清理的附件或文件制品，不能切换存储类型或位置。可更新凭据。'
                          : '当前无存储位置限制。保存后生效，检查操作不会写入文件。'
                      }
                    />
                  )}
                  <FormFieldGrid>
                    <FormFieldCell>
                      <Form.Item
                        className="sm-edit-field-content"
                        name="storageType"
                        label="当前存储类型"
                        tooltip="保存后，系统文件将使用该存储类型"
                        rules={[{ required: true, message: '请选择存储类型' }]}
                      >
                        <Select
                          className="sm-edit-control-full"
                          variant="underlined"
                          placeholder="请选择存储类型"
                          showSearch={false}
                          options={[
                            { label: '本地存储', value: 'LOCAL' },
                            { label: 'FTP 存储', value: 'FTP' },
                            { label: 'S3 / MinIO', value: 'S3' },
                          ]}
                        />
                      </Form.Item>
                    </FormFieldCell>
                    {storageType === 'LOCAL' ? (
                      <FormFieldCell>
                        <Form.Item
                          className="sm-edit-field-content"
                          name="localDir"
                          label="本地存储目录"
                          rules={[
                            { required: true, whitespace: true, message: '本地存储目录不能为空' },
                            { max: 500 },
                          ]}
                        >
                          <Input
                            variant="underlined"
                            placeholder="例如 /data/smart-manage/smfiles/"
                          />
                        </Form.Item>
                      </FormFieldCell>
                    ) : storageType === 'FTP' ? (
                      <>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="ftpHost"
                            label="FTP 主机"
                            rules={[
                              { required: true, whitespace: true, message: 'FTP 主机不能为空' },
                              { max: 200 },
                            ]}
                          >
                            <Input variant="underlined" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="ftpPort"
                            label="FTP 端口"
                            rules={[
                              {
                                required: true,
                                type: 'integer',
                                min: 1,
                                max: 65535,
                                message: '请输入 1 至 65535 的整数端口',
                              },
                            ]}
                          >
                            <InputNumber
                              className="sm-edit-control-full"
                              min={1}
                              max={65535}
                              variant="underlined"
                            />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="ftpUsername"
                            label="FTP 用户名"
                            rules={[
                              { required: true, whitespace: true, message: 'FTP 用户名不能为空' },
                              { max: 200 },
                            ]}
                          >
                            <Input
                              disabled={blocked || usernameLocked}
                              variant="underlined"
                              autoComplete="off"
                            />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="ftpPassword"
                            label="FTP 密码"
                            tooltip={
                              config?.ftpPasswordConfigured
                                ? '已配置密码，留空保存时保留原密码。测试连接时必须重新输入。'
                                : '尚未配置密码'
                            }
                            rules={[
                              {
                                validator: (_, value) =>
                                  config?.ftpPasswordConfigured || value?.trim()
                                    ? Promise.resolve()
                                    : Promise.reject(new Error('FTP 密码不能为空')),
                              },
                            ]}
                          >
                            <Input.Password variant="underlined" autoComplete="new-password" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="ftpDir"
                            label="FTP 远程目录"
                            tooltip="留空使用登录目录。测试只检查已有目录，上传时才会按需创建。"
                            rules={[
                              { max: 500 },
                              {
                                pattern: /^(?!.*(?:^|[\\/])\.{1,2}(?:[\\/]|$)).*$/,
                                message: '不能包含相对路径片段',
                              },
                            ]}
                          >
                            <Input variant="underlined" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="ftpPassiveMode"
                            label="被动模式"
                            valuePropName="checked"
                          >
                            <Switch />
                          </Form.Item>
                        </FormFieldCell>
                      </>
                    ) : (
                      <>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="s3Endpoint"
                            label="S3 Endpoint"
                            rules={[
                              { required: true, message: 'S3 Endpoint 不能为空' },
                              { max: 500 },
                              {
                                validator: (_, value) =>
                                  !value || isValidS3Endpoint(value)
                                    ? Promise.resolve()
                                    : Promise.reject(
                                        new Error('请输入不含凭据、查询参数或片段的 HTTP(S) 地址'),
                                      ),
                              },
                            ]}
                          >
                            <Input
                              variant="underlined"
                              placeholder="例如 https://minio.example.com"
                            />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="s3Region"
                            label="S3 Region"
                            rules={[{ required: true, message: 'S3 Region 不能为空' }]}
                          >
                            <Input variant="underlined" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="s3Bucket"
                            label="私有 Bucket"
                            rules={[{ required: true, message: 'Bucket 不能为空' }]}
                          >
                            <Input variant="underlined" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="s3AccessKey"
                            label="Access Key"
                            rules={[{ required: true, message: 'Access Key 不能为空' }]}
                          >
                            <Input variant="underlined" autoComplete="off" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="s3SecretKey"
                            label="Secret Key"
                            tooltip={
                              config?.s3SecretKeyConfigured
                                ? '已配置密钥，留空保存时保留原密钥。测试时必须重新输入。'
                                : '尚未配置密钥'
                            }
                            rules={[
                              {
                                validator: (_, value) =>
                                  config?.s3SecretKeyConfigured || value?.trim()
                                    ? Promise.resolve()
                                    : Promise.reject(new Error('Secret Key 不能为空')),
                              },
                            ]}
                          >
                            <Input.Password variant="underlined" autoComplete="new-password" />
                          </Form.Item>
                        </FormFieldCell>
                        <FormFieldCell>
                          <Form.Item
                            className="sm-edit-field-content"
                            name="s3PathStyle"
                            label="Path Style"
                            tooltip="MinIO 通常需要启用 Path Style"
                            valuePropName="checked"
                          >
                            <Switch />
                          </Form.Item>
                        </FormFieldCell>
                      </>
                    )}
                  </FormFieldGrid>
                </>
              ),
            },
          ]}
        />
      </Form>
    </EditPageShell>
  );
};

export default FileConfigPage;
