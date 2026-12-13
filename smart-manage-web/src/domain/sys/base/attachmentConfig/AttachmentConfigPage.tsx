import { useEffect, useState } from 'react';
import type { Key } from 'react';
import { Form, Input, InputNumber } from 'antd';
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
import { attachmentConfigApi } from './api';
import { attachmentConfigAccess } from './permissions';
import type { AttachmentConfigSaveForm } from './types';
import './AttachmentConfigPage.css';

interface StringRuleTableProps {
  name: 'allowedExtensions' | 'allowedMimeTypes';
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
                rules={[{ required: true, whitespace: true, message: `${columnTitle}不能为空` }]}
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
  } = useConfigEditor(appNumber, tabKey, query);
  useEffect(() => {
    if (config) form.setFieldsValue(config);
  }, [form, config]);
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
      }
    >
      <Form
        form={form}
        layout="vertical"
        className="sm-edit-form sm-attachment-config-form"
        disabled={blocked}
        inert={blocked}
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
                      label="单文件最大大小（MB）"
                      name="maxUploadBytes"
                      getValueProps={(value) => ({
                        value: value ? value / 1024 / 1024 : undefined,
                      })}
                      normalize={(value) => Math.round(Number(value) * 1024 * 1024)}
                      rules={[{ required: true, message: '请输入单文件最大大小' }]}
                    >
                      <InputNumber
                        className="sm-edit-control-full"
                        min={1}
                        max={100}
                        precision={0}
                        variant="underlined"
                      />
                    </Form.Item>
                  </FormFieldCell>
                  <FormFieldCell>
                    <Form.Item
                      className="sm-edit-field-content"
                      label="临时附件有效期（小时）"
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
              children: (
                <div key={config?.version} className="sm-attachment-config-rule-tables">
                  <StringRuleTable
                    disabled={blocked}
                    name="allowedExtensions"
                    title="允许扩展名"
                    columnTitle="扩展名"
                    placeholder="例如 pdf（不带点）"
                    emptyMessage="请至少配置一个扩展名"
                  />
                  <StringRuleTable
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
