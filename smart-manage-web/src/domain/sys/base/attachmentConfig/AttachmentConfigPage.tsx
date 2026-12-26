import { useEffect, useState } from 'react';
import type { Key } from 'react';
import { Dropdown, Form, Input, InputNumber } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { FormListFieldData } from 'antd/es/form';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { useQuery } from '@tanstack/react-query';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useConfigEditor } from '@/domain/sys/base/configCommon/useConfigEditor';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import {
  addUploadPreset,
  normalizeRule,
  ruleIssue,
  uploadPresets,
  type RuleName,
} from './uploadRules';
import { attachmentConfigApi } from './api';
import { attachmentConfigAccess } from './permissions';
import type { AttachmentConfigSaveForm } from './types';
import './AttachmentConfigPage.css';

interface StringRuleTableProps {
  name: RuleName;
  writable: boolean;
  title: string;
  columnTitle: string;
  placeholder: string;
  emptyMessage: string;
  disabled: boolean;
}

function StringRuleTable({
  name,
  title,
  columnTitle,
  placeholder,
  emptyMessage,
  writable,
  disabled,
}: StringRuleTableProps) {
  const [selectedRowKeys, setSelectedRowKeys] = useState<Key[]>([]);
  return (
    <Form.List
      name={name}
      rules={[
        {
          validator: async (_rule, values: string[] | undefined) => {
            if (!values?.length) throw new Error(emptyMessage);
            if (values.map(normalizeRule).join(',').length > 2000)
              throw new Error(title + '合计不能超过 2000 个字符（含分隔逗号）');
          },
        },
      ]}
    >
      {(fields, { add, remove }, { errors }) => {
        const columns: ColumnsType<FormListFieldData> = [
          {
            title: <RequiredDetailColumnTitle>{columnTitle}</RequiredDetailColumnTitle>,
            render: (_value, field) => (
              <Form.Item
                name={field.name}
                rules={[
                  ({ getFieldValue }) => ({
                    validator: async (_rule, value: string) => {
                      const issue = ruleIssue(name, value, getFieldValue(name) ?? []);
                      if (issue) throw new Error(issue);
                    },
                  }),
                ]}
              >
                <Input variant="borderless" placeholder={placeholder} />
              </Form.Item>
            ),
          },
        ];
        return (
          <section className="sm-attachment-config-rule-table">
            <div className="sm-attachment-config-rule-toolbar">
              <span className="sm-attachment-config-rule-title">{title}</span>
              {writable && (
                <div className="sm-attachment-config-rule-actions">
                  <EditSectionActionButton disabled={disabled} onClick={() => add('')}>
                    新增
                  </EditSectionActionButton>
                  <EditSectionActionButton
                    danger
                    disabled={disabled || selectedRowKeys.length === 0}
                    onClick={() => {
                      const selectedIndexes = fields
                        .filter((field) => selectedRowKeys.includes(field.key))
                        .map((field) => field.name);
                      remove(selectedIndexes);
                      setSelectedRowKeys([]);
                    }}
                  >
                    删除
                  </EditSectionActionButton>
                </div>
              )}
            </div>
            <EditableDetailTable<FormListFieldData>
              editable={!disabled}
              columns={columns}
              dataSource={fields}
              selectedRowKeys={selectedRowKeys}
              onSelectedRowKeysChange={setSelectedRowKeys}
            />
            <Form.ErrorList errors={errors} />
          </section>
        );
      }}
    </Form.List>
  );
}

const AttachmentConfigPage = ({ appNumber, tabKey }: PageComponentProps) => {
  const [form] = Form.useForm<AttachmentConfigSaveForm>();
  const feedback = useOperationFeedback();
  const { can } = usePermissionAccess(attachmentConfigAccess.prefix);
  const writable =
    useUserStore(selectIsAdministrator) && can(attachmentConfigAccess.permissions.save);
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: ['sys', 'attachment-config', 'singleton'],
    queryFn: attachmentConfigApi.singleton,
  });
  const {
    data: config,
    capture,
    save,
    blocked,
    refreshAfterSave,
    shell,
  } = useConfigEditor(appNumber, tabKey, query, writable);
  useEffect(() => {
    // Long 在详情响应中统一为字符串。上限为 100 MB，可安全转成数字用于表单校验。
    if (config) form.setFieldsValue({ ...config, maxUploadBytes: Number(config.maxUploadBytes) });
  }, [form, config]);
  const addPreset = (key: string) => {
    if (blocked) return;
    const preset = uploadPresets.find((item) => item.label === key);
    if (!preset) return;
    const next = addUploadPreset(form.getFieldsValue(), preset);
    if (!next) {
      feedback.info('所选类型已在白名单中');
      return;
    }
    capture();
    form.setFieldsValue(next);
  };
  const saveMutation = useCommandMutation({
    mutationFn: attachmentConfigApi.save,
    successMessage: '附件全局限制已保存',
    onSuccess: refreshAfterSave,
  });
  return (
    <EditPageShell
      title="附件配置"
      {...shell}
      actions={
        writable && (
          <PermissionActions
            prefix={attachmentConfigAccess.prefix}
            actions={[
              {
                key: 'save',
                label: '保存',
                type: 'primary',
                permission: attachmentConfigAccess.permissions.save,
                disabled: blocked,
                loading: saveMutation.isPending,
                onClick: () => save(form, saveMutation.mutate),
              },
            ]}
          />
        )
      }
    >
      <Form
        form={form}
        layout="vertical"
        className="sm-edit-form sm-attachment-config-form"
        disabled={blocked}
        inert={Boolean(writable && blocked)}
        onValuesChange={capture}
      >
        <Form.Item name="id" hidden>
          <Input />
        </Form.Item>
        <Form.Item name="version" hidden>
          <Input />
        </Form.Item>
        <EditSectionCollapse
          defaultActiveKeys={['upload-limit', 'file-types']}
          items={[
            {
              key: 'upload-limit',
              label: '上传限制',
              children: (
                <FormFieldGrid>
                  <FormFieldCell>
                    <Form.Item
                      className="sm-edit-field-content"
                      label="单文件大小上限（MB）"
                      tooltip="所有新上传的附件均受此限制，单文件最多 100 MB。"
                      name="maxUploadBytes"
                      getValueProps={(value) => ({
                        value: value ? value / 1024 / 1024 : undefined,
                      })}
                      normalize={(value) =>
                        value == null ? undefined : Math.round(value * 1024 * 1024)
                      }
                      rules={[
                        { required: true, message: '请输入单文件大小上限' },
                        {
                          type: 'integer',
                          min: 1,
                          max: 104857600,
                          message: '单文件大小上限应为 1 字节～100 MB',
                        },
                      ]}
                    >
                      <InputNumber
                        className="sm-edit-control-full"
                        min={1 / 1024 / 1024}
                        max={100}
                        variant="underlined"
                      />
                    </Form.Item>
                  </FormFieldCell>
                  <FormFieldCell>
                    <Form.Item
                      className="sm-edit-field-content"
                      label="临时附件有效期（小时）"
                      tooltip="仅影响新上传的临时附件，已上传的临时附件保留原过期时间。"
                      name="tempExpireHours"
                      rules={[{ required: true, message: '请输入临时附件有效期' }]}
                    >
                      <InputNumber
                        className="sm-edit-control-full"
                        min={1}
                        max={168}
                        precision={0}
                        variant="underlined"
                      />
                    </Form.Item>
                  </FormFieldCell>
                </FormFieldGrid>
              ),
            },
            {
              key: 'file-types',
              label: '文件类型白名单',
              summary: '扩展名和 MIME 类型均须允许，声明的类型须与文件内容一致',
              extra: writable && (
                <Dropdown
                  disabled={blocked}
                  trigger={['click']}
                  menu={{
                    items: uploadPresets.map(({ label }) => ({ label, key: label })),
                    onClick: ({ key }) => addPreset(key),
                  }}
                >
                  <EditSectionActionButton disabled={blocked}>快捷添加</EditSectionActionButton>
                </Dropdown>
              ),
              children: (
                <div key={config?.version} className="sm-attachment-config-rule-tables">
                  <StringRuleTable
                    writable={writable}
                    disabled={blocked}
                    name="allowedExtensions"
                    title="允许扩展名"
                    columnTitle="扩展名"
                    placeholder="例如 pdf（不带点）"
                    emptyMessage="请至少配置一个扩展名"
                  />
                  <StringRuleTable
                    writable={writable}
                    disabled={blocked}
                    name="allowedMimeTypes"
                    title="允许 MIME 类型"
                    columnTitle="MIME 类型"
                    placeholder="例如 application/pdf"
                    emptyMessage="请至少配置一个 MIME 类型"
                  />
                </div>
              ),
            },
          ]}
        />
      </Form>
    </EditPageShell>
  );
};

export default AttachmentConfigPage;
