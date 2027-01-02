import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { Spin, Form } from 'antd';
import type { FormInstance } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppModal from '@/domain/common/component/AppModal';
import { PageNotice } from '@/domain/common/component/PageNotice';
import type { EditSnapshot } from './useEditSnapshot';
import { useEditCommandAccess } from './useEditCommandAccess';
import type { EditField } from './EditPage';
import { EditFormFields } from './EditFormFields';
import type { FieldGridColumns } from './fieldGridColumns';
import type { AccessResource } from '../access/access';
import { PermissionActions } from '../access/PermissionActions';
import '../pageLayout.css';
import './ModalEditPage.css';

interface ModalEditPageProps {
  title: string;
  open: boolean;
  onClose: () => void;
  fields: EditField[];
  /** 领域通过 useWatch 联动有业务约束的字段。 */
  form?: FormInstance;
  readOnly?: boolean;
  /** 从服务端数据稳定派生的初始值；引用变化代表新快照。 */
  initialValues?: Record<string, unknown>;
  snapshot?: EditSnapshot;
  /** 保存回调，接收 Form 校验通过后的字段值 */
  onSave: (values: Record<string, unknown>) => Promise<void>;
  loading?: boolean;
  saving?: boolean;
  error?: Error | null;
  onRetry?: () => void;
  width?: number;
  /** 普通弹框限制为两列，含整行明细的宽弹框可按容器宽度自动排布。 */
  maxColumns?: FieldGridColumns;
  access?: AccessResource<{ save: string }>;
}

/** 通用 Modal 编辑模板 — 三段式布局：标题栏 + 可滚动字段区 + 底部按钮，使用 antd Form 驱动校验 */
const ModalEditPage = ({
  title,
  open,
  onClose,
  fields,
  form: suppliedForm,
  readOnly = false,
  initialValues,
  snapshot,
  onSave,
  loading = false,
  saving = false,
  error = null,
  onRetry,
  width = 600,
  maxColumns = 2,
  access,
}: ModalEditPageProps) => {
  const [form] = Form.useForm(suppliedForm);
  const formId = useId();
  const lastAppliedInitialValues = useRef<typeof initialValues>(undefined);
  const wasOpen = useRef(false);
  const blocked = Boolean(error) || loading || saving || !open;
  const commands = useEditCommandAccess(open ? access : undefined, readOnly || blocked, true);
  const commandPending = useRef(false);
  const [pending, setPending] = useState(false);
  const busy = pending || saving;
  const fieldsEditable = !readOnly && commands.editable && !blocked && !pending;

  useLayoutEffect(() => {
    // 快速重开会中断退场动画，不一定触发 afterOpenChange(false)。关闭时即解除旧记录绑定。
    if (wasOpen.current && !open) {
      snapshot?.release();
      form.resetFields();
      lastAppliedInitialValues.current = undefined;
    }
    wasOpen.current = open;
  }, [form, open, snapshot]);

  // Modal 打开且数据加载完成后同步到 Form
  useEffect(() => {
    if (
      open &&
      !snapshot?.editing &&
      !loading &&
      !error &&
      initialValues &&
      initialValues !== lastAppliedInitialValues.current
    ) {
      form.setFieldsValue(initialValues);
      lastAppliedInitialValues.current = initialValues;
    }
  }, [form, initialValues, loading, open, error, snapshot?.editing]);

  const handleClose = () => {
    if (busy) return;
    onClose();
  };

  const handleSave = async () => {
    if (!commands.canExecute('save') || commandPending.current) return;
    // 异步校验期间也冻结操作，避免表单变化后仍提交之前的快照。
    commandPending.current = true;
    setPending(true);
    try {
      const values = await form.validateFields();
      if (!commands.canExecute('save')) return;
      await onSave(values);
    } catch {
      // 表单校验错误由 Form 展示，命令错误由领域 Mutation 统一处理。
    } finally {
      commandPending.current = false;
      setPending(false);
    }
  };

  return (
    <AppModal
      title={title}
      open={open}
      onCancel={handleClose}
      className="sm-modal-edit"
      closeDisabled={busy}
      width={width}
      footer={
        <PermissionActions
          grouped={false}
          prefix={access?.prefix}
          actions={
            readOnly
              ? [{ key: 'close', label: '关闭', onClick: handleClose }]
              : [
                  { key: 'cancel', label: '取消', disabled: busy, onClick: handleClose },
                  {
                    key: 'save',
                    label: '保存',
                    permission: access?.permissions.save,
                    type: 'primary',
                    loading: busy,
                    disabled: Boolean(error) || loading,
                    onClick: handleSave,
                  },
                ]
          }
        />
      }
    >
      {error && <RequestErrorState error={error} onRetry={onRetry} />}
      <div
        className="sm-modal-edit-content"
        hidden={Boolean(error)}
        inert={Boolean(error) || loading || busy}
      >
        <Spin spinning={loading}>
          {snapshot?.changed && !busy && (
            <PageNotice
              notice={{
                key: 'edit-version-changed',
                type: 'warning',
                title: title + '已发生变化，请保留当前修改后重新打开核对。',
              }}
            />
          )}
          <Form
            name={`modal-edit-${formId}`}
            form={form}
            layout="vertical"
            className="sm-edit-form"
            disabled={!fieldsEditable}
            onValuesChange={snapshot?.capture}
          >
            <EditFormFields fields={fields} editable={fieldsEditable} maxColumns={maxColumns} />
          </Form>
        </Spin>
      </div>
    </AppModal>
  );
};

export default ModalEditPage;
