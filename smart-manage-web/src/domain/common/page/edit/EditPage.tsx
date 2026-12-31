import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { ConfigProvider, Form } from 'antd';
import type { FormInstance, FormItemProps } from 'antd';
import type { Rule } from 'antd/es/form';
import type { ReactNode } from 'react';
import { OperationType } from '../types';
import type { AccessResource } from '../access/access';
import { PageActionBar } from '../command/PageActionBar';
import { type PageAction } from '../command/pageActions';
import { EditPageShell } from '../EditPageShell';
import { EditSectionCollapse } from './EditSectionCollapse';
import { useBeforeCloseGuard } from '../tab/useBeforeCloseGuard';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { EditSnapshot } from './useEditSnapshot';
import { useEditCommandAccess } from './useEditCommandAccess';
import type { EditPageSection } from './editPageSection';
import type {
  RefSelectorFooterContext,
  RefSelectorTreeProps,
} from '@/domain/common/component/RefSelector';
import '../pageLayout.css';

/** 编辑字段公共属性 */
export interface EditFieldBase {
  label: string;
  dataIndex: string;
  /** 字段名右侧的问号提示，由调用方提供内容，不占用字段下方空间。 */
  tooltip?: FormItemProps['tooltip'];
  /** antd Form 校验规则，如 [{ required: true, message: '编码不能为空' }] */
  rules?: Rule[];
  disabled?: boolean;
  /** 占位提示 */
  placeholder?: string;
  /** 是否延伸至第四列标准控件的右边缘 */
  fullWidth?: boolean;
  /** 占用的标准字段列数；控件延伸至对应列标准控件的右边缘。 */
  columnSpan?: 2 | 3;
}

/** RefSelector 字段配置 — type === 'ref-selector' 时必填 */
export interface RefSelectorFieldConfig extends RefSelectorTreeProps {
  footer?: (context: RefSelectorFooterContext<Record<string, unknown>>) => ReactNode;
  onConfirm?: (
    records: readonly Record<string, unknown>[],
  ) => void | boolean | Promise<void | boolean>;
  /** 选择器标识，用于隔离不同实例的查询缓存 */
  selectorKey: string | readonly unknown[];
  mode?: 'default' | 'multiple' | 'tree-table' | 'tree-table-multiple';
  modalTitle: string;
  /** 数据获取函数，传入分页/搜索参数，返回分页结果 */
  fetchFn: (params: {
    pageNum: number;
    pageSize: number;
    keyword?: string;
    parentId?: string;
  }) => Promise<{ records: Record<string, unknown>[]; total: number }>;
  /** 选中记录的文本展示，用于输入框查看与多选值拼接。 */
  displayRender: (record: Record<string, unknown>) => string;
  /** 字段名映射 */
  fieldNames: { key: string; label: string };
  /** 表格列定义 */
  columns: {
    title: string;
    dataIndex: string;
    width?: number | string;
    render?: (text: unknown, record: Record<string, unknown>, index: number) => ReactNode;
  }[];
  /** 每页条数，默认 20 */
  pageSize?: number;
  /** 是否允许拖动选择弹框，默认关闭。 */
  modalDraggable?: boolean;
  /** 是否允许调整选择弹框大小，默认关闭。 */
  modalResizable?: boolean;
}

export interface TreeSelectFieldNode {
  value: string;
  title: string;
  children?: TreeSelectFieldNode[];
}

/** 编辑字段定义 — 按 type 分流为判别联合类型 */
export type EditField = EditFieldBase &
  (
    | { type: 'text' }
    | { type: 'password' }
    | { type: 'date' }
    | { type: 'datetime' }
    | { type: 'color' }
    | { type: 'icon-selector' }
    | { type: 'number'; min?: number; max?: number; precision?: number; step?: number }
    | { type: 'switch' }
    | { type: 'textarea'; rows?: number }
    | { type: 'select'; options?: { label: string; value: string | number }[] }
    | {
        type: 'tree-select';
        treeData?: TreeSelectFieldNode[];
      }
    | { type: 'custom'; content: ReactNode }
    | { type: 'readonly' }
    | { type: 'ref-selector'; refSelector: RefSelectorFieldConfig }
  );

interface EditPageProps {
  title: string;
  notice?: import('@/domain/common/component/PageNotice').PageNoticeConfig;
  /** 页面正文卡片完全由调用方声明，EditPage 只负责统一壳层、Form 与折叠布局。 */
  sections: EditPageSection[];
  /** 从服务端数据稳定派生的初始值；引用变化代表新快照，不得内联构造等价对象。 */
  initialValues?: Record<string, unknown>;
  /** 绑定详情的编辑页在首次修改时保留来源，保存或提交成功后才跟随最新查询。 */
  snapshot?: EditSnapshot;
  /** 领域根据数据库当前状态与业务规则给出的编辑能力；页面壳层不解释具体状态码。 */
  editable?: boolean;
  operationType: OperationType;
  loading?: boolean;
  saving?: boolean;
  /** 如附件仍在上传，仅阻止保存与提交，保留取消上传等正文操作。 */
  saveBlocked?: boolean;
  error?: Error | null;
  onRetry?: () => void;
  /** 保存回调，接收 Form 校验通过后的字段值 */
  /** 返回 false 表示命令被用户取消，页面应保留脏状态。 */
  onSave?: (values: Record<string, unknown>) => Promise<void | boolean>;
  /** 无状态命令型表单可覆盖默认“保存”文案，例如“发送”。 */
  saveLabel?: ReactNode;
  submitLabel?: ReactNode;
  /** 点击时的同步拦截先于表单校验，不改变命令提交时的权限复核。 */
  beforeCommand?: (command: 'save' | 'submit' | 'validate') => boolean;
  /** 只校验当前输入，不写入也不清除编辑快照。按保存动作的编辑权限展示。 */
  validation?: {
    label: ReactNode;
    onValidated: (values: Record<string, unknown>) => Promise<void | boolean>;
  };
  /** 提交回调，接收 Form 校验通过后的字段值 */
  onSubmit?: (values: Record<string, unknown>) => Promise<void | boolean>;
  onExit?: () => void;
  /** 当前领域的编辑命令权限声明 */
  access?: AccessResource<{ save: string; submit?: string }>;
  /** 完整有序操作声明；内置引用复用表单校验和保存流程。省略使用默认按钮。 */
  headerActions?: readonly PageAction<'save' | 'submit' | 'validate' | 'exit'>[];
  /** 注册页签关闭前的脏数据检查。 */
  closeGuard?: { appNumber: string; tabKey: string };
  /** 在初始数据装载完成后绑定表单行为，卸载或更换绑定时释放。 */
  onFormReady?: (form: FormInstance) => void | (() => void);
  onValuesChange?: (
    changedValues: Record<string, unknown>,
    allValues: Record<string, unknown>,
    form: FormInstance,
  ) => void;
  /** 保存或提交前对已校验值做领域级组装，例如合并附件上传会话。 */
  transformValues?: (values: Record<string, unknown>) => Record<string, unknown>;
  /** Form 外部卡片内容的用户编辑修订号，用于统一脏数据关闭保护。 */
  dirtyRevision?: number;
  /** 放在主单 Form 和禁用上下文之外，由调用方拥有自己的表单与命令。 */
  sidePanel?: ReactNode;
  sidePanelLabel?: string;
}

/** 页面形态决定新增和查看语义，已有数据是否可编辑由领域显式提供。 */
function isEditable(opType: OperationType, domainEditable: boolean): boolean {
  if (opType === OperationType.VIEW) return false;
  if (opType === OperationType.ADDNEW) return true;
  return domainEditable;
}

/** 通用编辑页 — 使用 antd Form 驱动校验与字段状态 */
const EditPage = ({
  sidePanel,
  sidePanelLabel,
  title,
  notice,
  sections,
  initialValues,
  snapshot,
  editable: domainEditable = true,
  operationType,
  loading = false,
  saving = false,
  saveBlocked = false,
  error = null,
  onRetry,
  onSave,
  saveLabel = '保存',
  submitLabel = '提交',
  beforeCommand,
  validation,
  onSubmit,
  onExit,
  access,
  headerActions,
  closeGuard,
  onFormReady,
  onValuesChange,
  transformValues = (values) => values,
  dirtyRevision = 0,
}: EditPageProps) => {
  const [form] = Form.useForm();
  // 实例身份不随临时页签晋升变化，隔离保留挂载的同名字段、标签和错误定位。
  const formId = useId();
  const commandPending = useRef(false);
  const pendingErrorFocus = useRef<(string | number)[] | undefined>(undefined);
  const [pending, setPending] = useState(false);
  const feedback = useOperationFeedback();
  const revisionRef = useRef(0);
  const dirtyRef = useRef(false);
  const dirtyRevisionRef = useRef(dirtyRevision);
  const lastAppliedInitialValues = useRef<typeof initialValues>(undefined);
  const domainAllowsEdit = isEditable(operationType, domainEditable);
  const blocked = !domainAllowsEdit || Boolean(error) || loading || saving || saveBlocked;
  const commands = useEditCommandAccess(access, blocked, Boolean(onSave), Boolean(onSubmit));
  const [activeCollapseKeys, setActiveCollapseKeys] = useState<string[]>(
    sections.filter((section) => !section.defaultCollapsed).map((section) => section.key),
  );
  const editable = domainAllowsEdit && commands.editable;
  const busy = saving || pending;
  // Spin 不能阻止键盘输入，首查完成前禁止将空详情捕获成草稿。
  const frozen = Boolean(error) || loading || busy;
  const fieldsEditable = editable && !frozen;

  useLayoutEffect(() => {
    // inert 解除后才能聚焦校验错误，避免焦点被冻结中的正文拒绝。
    if (!busy && !loading && !error && pendingErrorFocus.current) {
      form.scrollToField(pendingErrorFocus.current, { focus: true });
      pendingErrorFocus.current = undefined;
    }
  }, [busy, error, form, loading]);

  // 详情以外的引用选项、默认值也可能刷新，编辑期间不能重新灌入表单。
  useEffect(() => {
    if (
      !snapshot?.editing &&
      !loading &&
      !error &&
      initialValues &&
      initialValues !== lastAppliedInitialValues.current
    ) {
      form.setFieldsValue(initialValues);
      lastAppliedInitialValues.current = initialValues;
    }
  }, [form, initialValues, loading, error, snapshot?.editing]);

  useEffect(() => {
    if (!loading && !error) return onFormReady?.(form);
  }, [form, loading, error, onFormReady]);

  useBeforeCloseGuard(closeGuard?.appNumber, closeGuard?.tabKey, dirtyRef);

  useEffect(() => {
    if (dirtyRevisionRef.current !== dirtyRevision) {
      dirtyRevisionRef.current = dirtyRevision;
      revisionRef.current += 1;
      dirtyRef.current = true;
      snapshot?.capture();
    }
  }, [dirtyRevision, snapshot]);

  const prepareValues = async () => {
    let values: Record<string, unknown>;
    try {
      values = await form.validateFields();
    } catch (err) {
      const firstError = (
        err as { errorFields?: Array<{ name: (string | number)[]; errors: string[] }> } | null
      )?.errorFields?.[0];
      if (firstError) {
        feedback.warning(firstError.errors[0] ?? '请检查表单中的必填项');
        // 折叠卡片仍参与校验；先展开出错字段所在卡片，再在解冻后聚焦。
        const field = form.getFieldInstance(firstError.name) as
          | HTMLElement
          | { nativeElement?: HTMLElement }
          | undefined;
        // 自定义引用等控件与 Form.scrollToField 一样，用 Form.Item 注入的实例内字段 ID 定位。
        const element =
          field instanceof HTMLElement
            ? field
            : (field?.nativeElement ??
              document.getElementById(`edit-${formId}_${firstError.name.join('_')}`));
        const section = element?.closest<HTMLElement>('[data-edit-section]')?.dataset.editSection;
        if (section && !activeCollapseKeys.includes(section)) {
          setActiveCollapseKeys((current) => [...current, section]);
        }
        pendingErrorFocus.current = firstError.name;
      } else {
        feedback.fromError(err, '表单校验失败，请检查输入后重试');
      }
      return undefined;
    }
    try {
      return transformValues(values);
    } catch (err) {
      // 此处尚未进入领域 Mutation，本地组装异常必须由本层负责反馈。
      feedback.fromError(err, '表单数据组装失败，请检查输入后重试');
      return undefined;
    }
  };

  const finishSave = (revision: number) => {
    if (revisionRef.current !== revision) return;
    dirtyRef.current = false;
    snapshot?.release();
  };

  const handleCommand = async (command: 'save' | 'submit' | 'validate') => {
    const permission = command === 'submit' ? 'submit' : 'save';
    const execute =
      command === 'validate' ? validation?.onValidated : command === 'save' ? onSave : onSubmit;
    if (!execute || !commands.canExecute(permission) || commandPending.current) return;
    if (beforeCommand?.(command) === false) return;
    commandPending.current = true;
    setPending(true);
    try {
      const values = await prepareValues();
      // 异步校验期间资源可能被撤权，调用命令前再次检查最新状态。
      if (!values || !commands.canExecute(permission)) return;
      const savedRevision = revisionRef.current;
      try {
        const completed = await execute(values);
        if (command !== 'validate' && completed !== false) finishSave(savedRevision);
      } catch (failure) {
        if (command === 'validate') feedback.fromError(failure, '表单校验失败，请检查输入后重试');
        // 进入回调后由领域 Mutation 展示失败，保留脏状态，不二次提示。
      }
    } finally {
      commandPending.current = false;
      setPending(false);
    }
  };

  return (
    <EditPageShell
      sidePanel={sidePanel}
      sidePanelLabel={sidePanelLabel}
      title={title}
      notice={
        notice ??
        (snapshot?.changed && !busy
          ? {
              key: 'edit-version-changed',
              type: 'warning',
              title: title + '已发生变化，请保留当前修改后重新打开核对。',
            }
          : undefined)
      }
      loading={loading}
      error={error}
      onRetry={onRetry}
      actions={
        <PageActionBar
          prefix={access?.prefix}
          declaration={headerActions}
          disabled={busy}
          builtins={[
            ...(editable && onSave
              ? [
                  {
                    key: 'save',
                    label: saveLabel,
                    permission: access?.permissions.save,
                    type: 'primary' as const,
                    loading: busy,
                    disabled: blocked,
                    onClick: () => handleCommand('save'),
                  },
                ]
              : []),
            ...(editable && onSubmit
              ? [
                  {
                    key: 'submit',
                    label: submitLabel,
                    permission: access?.permissions.submit,
                    type: 'primary' as const,
                    loading: busy,
                    disabled: blocked,
                    onClick: () => handleCommand('submit'),
                  },
                ]
              : []),
            ...(editable && onSave && validation
              ? [
                  {
                    key: 'validate',
                    label: validation.label,
                    permission: access?.permissions.save,
                    type: 'default' as const,
                    disabled: blocked,
                    onClick: () => handleCommand('validate'),
                  },
                ]
              : []),
            ...(onExit ? [{ key: 'exit', label: '退出', disabled: busy, onClick: onExit }] : []),
          ]}
        />
      }
    >
      <ConfigProvider componentDisabled={frozen}>
        <Form
          name={`edit-${formId}`}
          form={form}
          disabled={!fieldsEditable}
          inert={frozen}
          layout="vertical"
          className={`sm-edit-form${editable ? '' : ' sm-edit-form--view'}`}
          onValuesChange={(changedValues, allValues) => {
            revisionRef.current += 1;
            dirtyRef.current = true;
            snapshot?.capture();
            onValuesChange?.(changedValues, allValues, form);
          }}
        >
          <EditSectionCollapse
            activeKeys={activeCollapseKeys}
            onActiveKeysChange={setActiveCollapseKeys}
            items={sections.map((section) => ({
              key: section.key,
              label: section.label,
              collapsible: section.collapsible,
              // 默认收起的分区仍须注册字段，保证校验与保存完整。
              forceRender: section.defaultCollapsed,
              notice: section.notice,
              children: section.content(fieldsEditable),
              extra: (expanded: boolean) =>
                expanded ? section.extra?.(fieldsEditable) : undefined,
            }))}
          />
        </Form>
      </ConfigProvider>
    </EditPageShell>
  );
};

export default EditPage;
