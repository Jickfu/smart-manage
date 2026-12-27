import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { basicDataQueryKeys } from '../basicData/queryKeys';
import { formatBudget, formatError, maxSegments, normalizeSegments } from './numberFormat';
import type { Key } from 'react';
import { Button, Form, Input, InputNumber, Select } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { FormListOperation, FormListFieldData } from 'antd/es/form';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { numberRuleApi } from './api';
import { numberRuleAccess } from './permissions';
import { numberRuleQueryKeys } from './queryKeys';
import { numberScopeLabels } from './types';
import type {
  NumberReference,
  NumberResetPeriod,
  NumberRuleSegment,
  NumberRuleSaveForm,
  NumberRuleVO,
  NumberScopeType,
  NumberSegmentType,
} from './types';
import './NumberRuleEditPage.css';

const resetOptions = [
  { label: '不重置', value: 'NEVER' },
  { label: '每年', value: 'YEAR' },
  { label: '每月', value: 'MONTH' },
  { label: '每天', value: 'DAY' },
];

const segmentTypeOptions = [
  { label: '固定值', value: 'FIXED' },
  { label: '业务变量', value: 'VARIABLE' },
  { label: '日期', value: 'DATE' },
  { label: '顺序号', value: 'SEQUENCE' },
];

const ScopeSelector = ({ disabled }: { disabled?: boolean }) => {
  const form = Form.useFormInstance();
  const selectedReference = Form.useWatch('reference', form) as NumberReference | undefined;
  const scope = Form.useWatch('scopeType', form);
  const allowed = selectedReference?.allowedScopes ?? [];
  // 仅有一个合法值时无需选择，但必须允许用户纠正已不再支持的旧作用域。
  const fixed = allowed.length === 1 && allowed[0] === scope;
  return (
    <Form.Item
      name="scopeType"
      rules={[
        { required: true, message: '请选择流水作用域' },
        { type: 'enum', enum: allowed, message: '当前编号引用不支持原作用域，请重新选择' },
      ]}
      noStyle
    >
      <Select
        className="sm-number-rule-scope"
        variant="underlined"
        disabled={disabled || fixed || undefined}
        options={allowed.map((scope) => ({
          label: numberScopeLabels[scope],
          value: scope,
        }))}
      />
    </Form.Item>
  );
};

interface SegmentEditorProps {
  editable: boolean;
  actionsHost: HTMLDivElement | null;
}

const SegmentEditor = ({ editable, actionsHost }: SegmentEditorProps) => {
  const [selectedRowKeys, setSelectedRowKeys] = useState<Key[]>([]);
  const form = Form.useFormInstance();
  const reference = Form.useWatch('reference', form) as NumberReference | undefined;
  const variableOptions = (type: 'VARIABLE' | 'DATE') =>
    reference?.variables
      .filter((variable) => variable.segmentType === type)
      .map((variable) => ({ label: variable.name, value: variable.key })) ?? [];

  return (
    <Form.List
      name="segments"
      rules={[
        {
          validator: async (_, value: NumberRuleSegment[]) => {
            const problem = formatError(
              value,
              form.getFieldValue('reference'),
              form.getFieldValue('resetPeriod'),
              form.getFieldValue('startValue'),
            );
            if (problem) throw new Error(problem);
          },
        },
      ]}
    >
      {(fields, operations) => {
        const columns: ColumnsType<(typeof fields)[number]> = [
          { title: '顺序', width: 54, render: (_, __, index) => index + 1 },
          {
            title: <RequiredDetailColumnTitle>值类型</RequiredDetailColumnTitle>,
            width: 130,
            render: (_, field) => (
              <Form.Item
                name={[field.name, 'segmentType']}
                rules={[{ required: true, message: '请选择值类型' }]}
              >
                <Select
                  variant="borderless"
                  disabled={!editable}
                  options={segmentTypeOptions}
                  onChange={() => {
                    // 类型变化时隐藏输入的旧值不能重新混入新类型。
                    for (const key of ['value', 'format', 'length'])
                      form.setFieldValue(['segments', field.name, key], undefined);
                  }}
                />
              </Form.Item>
            ),
          },
          {
            title: '值/来源',
            render: (_, field) => (
              <Form.Item noStyle shouldUpdate>
                {() => {
                  const type = form.getFieldValue(['segments', field.name, 'segmentType']) as
                    | NumberSegmentType
                    | undefined;
                  if (type === 'VARIABLE' || type === 'DATE') {
                    return (
                      <Form.Item
                        name={[field.name, 'value']}
                        rules={[{ required: true, message: '请选择值或来源' }]}
                      >
                        <Select
                          variant="borderless"
                          disabled={!editable}
                          placeholder="选择受控业务变量"
                          options={variableOptions(type)}
                        />
                      </Form.Item>
                    );
                  }
                  if (type === 'FIXED') {
                    return (
                      <Form.Item
                        name={[field.name, 'value']}
                        rules={[{ required: true, whitespace: true, message: '请输入固定值' }]}
                      >
                        <Input
                          variant="borderless"
                          disabled={!editable}
                          maxLength={200}
                          placeholder="固定文本"
                        />
                      </Form.Item>
                    );
                  }
                  return <Input variant="borderless" disabled placeholder="由流水计数器生成" />;
                }}
              </Form.Item>
            ),
          },
          {
            title: '格式/长度',
            width: 150,
            render: (_, field) => (
              <Form.Item noStyle shouldUpdate>
                {() => {
                  const type = form.getFieldValue(['segments', field.name, 'segmentType']) as
                    | NumberSegmentType
                    | undefined;
                  if (type === 'DATE') {
                    return (
                      <Form.Item
                        name={[field.name, 'format']}
                        rules={[{ required: true, message: '请选择日期格式' }]}
                      >
                        <Select
                          variant="borderless"
                          disabled={!editable}
                          options={[
                            { label: 'yyyy', value: 'yyyy' },
                            { label: 'yyyyMM', value: 'yyyyMM' },
                            { label: 'yyyyMMdd', value: 'yyyyMMdd' },
                          ]}
                        />
                      </Form.Item>
                    );
                  }
                  if (type === 'SEQUENCE') {
                    return (
                      <Form.Item
                        name={[field.name, 'length']}
                        rules={[{ required: true, message: '请输入流水号位数' }]}
                      >
                        <InputNumber
                          variant="borderless"
                          disabled={!editable}
                          min={1}
                          max={18}
                          precision={0}
                        />
                      </Form.Item>
                    );
                  }
                  return <Input variant="borderless" disabled />;
                }}
              </Form.Item>
            ),
          },
          {
            title: '段后分隔符',
            width: 130,
            render: (_, field) => (
              <Form.Item name={[field.name, 'separator']}>
                <Input
                  variant="borderless"
                  disabled={!editable}
                  maxLength={10}
                  placeholder="可留空"
                />
              </Form.Item>
            ),
          },
        ];
        return (
          <div className="sm-number-rule-segments">
            {/* 标题栏操作沿用同一次 Form.List 渲染的行键和顺序，插入、删除或移动后重新定位。 */}
            {editable &&
              actionsHost &&
              createPortal(
                <SegmentActions
                  fields={fields}
                  operations={operations}
                  selectedRowKeys={selectedRowKeys}
                  clearSelection={() => setSelectedRowKeys([])}
                />,
                actionsHost,
              )}
            <EditableDetailTable
              editable={editable}
              showIndexColumn={false}
              rowKey="key"
              columns={columns}
              dataSource={fields}
              tableLayout="fixed"
              scroll={{ x: 800 }}
              selectedRowKeys={selectedRowKeys}
              onSelectedRowKeysChange={setSelectedRowKeys}
            />
            <PreviewSection />
          </div>
        );
      }}
    </Form.List>
  );
};

interface SegmentActionsProps {
  selectedRowKeys: Key[];
  clearSelection: () => void;
  fields: FormListFieldData[];
  operations: FormListOperation;
}

const SegmentActions = ({
  fields,
  operations,
  selectedRowKeys,
  clearSelection,
}: SegmentActionsProps) => {
  const form = Form.useFormInstance();
  const selectedIndexes = fields
    .filter((field) => selectedRowKeys.includes(field.key))
    .map((field) => field.name);
  const selectedIndex = selectedIndexes.length === 1 ? selectedIndexes[0] : undefined;
  return (
    <div className="sm-number-rule-segment-actions">
      <EditSectionActionButton
        disabled={fields.length >= maxSegments}
        onClick={() => {
          const segments = (form.getFieldValue('segments') ?? []) as NumberRuleSegment[];
          const sequenceIndex = segments.findIndex((segment) => segment.segmentType === 'SEQUENCE');
          operations.add(
            { segmentType: 'FIXED', value: '', separator: segments.length ? '-' : '' },
            sequenceIndex < 0 ? segments.length : sequenceIndex,
          );
        }}
      >
        添加格式段
      </EditSectionActionButton>
      <EditSectionActionButton
        disabled={selectedIndex === undefined || selectedIndex === 0}
        onClick={() => {
          if (selectedIndex !== undefined) operations.move(selectedIndex, selectedIndex - 1);
        }}
      >
        上移
      </EditSectionActionButton>
      <EditSectionActionButton
        disabled={selectedIndex === undefined || selectedIndex === fields.length - 1}
        onClick={() => {
          if (selectedIndex !== undefined) operations.move(selectedIndex, selectedIndex + 1);
        }}
      >
        下移
      </EditSectionActionButton>
      <EditSectionActionButton
        danger
        disabled={!selectedIndexes.length}
        onClick={() => {
          operations.remove(selectedIndexes);
          clearSelection();
        }}
      >
        删除
      </EditSectionActionButton>
    </div>
  );
};

const PreviewSection = () => {
  const form = Form.useFormInstance();
  const reference = Form.useWatch('reference', form) as NumberReference | undefined;
  const segments = Form.useWatch('segments', form) as NumberRuleSegment[] | undefined;
  const resetPeriod = Form.useWatch('resetPeriod', form) as NumberResetPeriod;
  const startValue = Form.useWatch('startValue', form) as number;
  const scopeType = Form.useWatch('scopeType', form);
  const { variableCount, used, available } = formatBudget(segments ?? [], startValue);
  const problem = segments && formatError(segments, reference, resetPeriod, startValue);
  const budget = variableCount
    ? `首号变量共可用 ${available} 个字符${variableCount > 1 ? '（共 ' + variableCount + ' 段）' : ''}`
    : `首号长度 ${used} / 64`;
  // 预览仅适用于发起请求时的格式。输入变动时卸载旧观察者，迟到的响应不会覆盖新结果。
  return (
    <NumberPreview
      key={JSON.stringify([reference?.referenceKey, segments, resetPeriod, startValue, scopeType])}
      budget={budget}
      problem={problem}
    />
  );
};

const NumberPreview = ({ budget, problem }: { budget: string; problem?: string }) => {
  const form = Form.useFormInstance();
  const feedback = useOperationFeedback();
  const { can } = usePermissionAccess(numberRuleAccess.prefix);
  const previewMutation = useMutation({
    mutationFn: async () => {
      const values = await form.validateFields(
        ['reference', 'scopeType', 'resetPeriod', 'segments', 'startValue'],
        { recursive: true },
      );
      const reference = values.reference as NumberReference;
      const segments = normalizeSegments(values.segments as NumberRuleSegment[]);
      return numberRuleApi.preview(
        reference.referenceKey,
        values.resetPeriod as NumberResetPeriod,
        segments,
        Number(values.startValue),
      );
    },
  });
  const onPreviewError = (error: Error) => {
    const validationError = error as {
      errorFields?: { name: (string | number)[]; errors: string[] }[];
    };
    const firstError = validationError.errorFields?.[0];
    if (!firstError) {
      feedback.fromError(error, '编号预览失败');
      return;
    }
    void feedback.warning(firstError.errors[0] || '请完善编号格式后再生成预览');
    form.scrollToField(firstError.name, { focus: true });
  };
  const preview = can(numberRuleAccess.permissions.preview) ? previewMutation.data : undefined;
  return (
    <div className="sm-number-rule-preview">
      <div className="sm-number-rule-preview-content">
        <span className="sm-number-rule-preview-label">格式预览</span>
        <code title={preview} className={preview ? '' : 'sm-number-rule-preview-placeholder'}>
          {preview || '示例编号'}
        </code>
        <span
          className={problem ? 'sm-number-rule-preview-problem' : 'sm-number-rule-preview-hint'}
        >
          {problem || budget + ' · 预览不占用流水'}
        </span>
      </div>
      <Button
        type="primary"
        disabled={!can(numberRuleAccess.permissions.preview) || Boolean(problem)}
        loading={previewMutation.isPending}
        onClick={() => previewMutation.mutate(undefined, { onError: onPreviewError })}
      >
        生成预览
      </Button>
    </div>
  );
};

const NumberRuleEditPage = (props: PageComponentProps) => {
  const [actionsHost, setActionsHost] = useState<HTMLDivElement | null>(null);
  const [savedWithoutDetail, setSavedWithoutDetail] = useState(false);
  const access = usePermissionAccess(numberRuleAccess.prefix);
  const canSave = access.can(numberRuleAccess.permissions.save);
  const canView = access.can(numberRuleAccess.permissions.detail);
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const refreshKeys = [numberRuleQueryKeys.all, basicDataQueryKeys.categories()];
  const { isAddNew, afterSave, exit } = useEditSavePostCommit(props, () => refreshKeys);
  const { appNumber, tabKey, operationType, billId, context } = props;
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: numberRuleQueryKeys.detail(billId),
    queryFn: () => numberRuleApi.detail(billId!),
    enabled: Boolean(billId && canView),
  });
  const referencesQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: numberRuleQueryKeys.references(),
    queryFn: numberRuleApi.references,
    enabled: access.can(numberRuleAccess.permissions.list),
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const references = useMemo(() => referencesQuery.data ?? [], [referencesQuery.data]);
  const referenceSelector = useMemo(
    () =>
      defineRefSelector<NumberReference>({
        selectorKey: numberRuleQueryKeys.references(),
        modalTitle: '选择编号引用',
        fieldNames: { key: 'referenceKey', label: 'name' },
        displayRender: (reference) => `${reference.featureName} / ${reference.name}`,
        columns: [
          { title: '所属领域', dataIndex: 'domainName', width: 140 },
          { title: '所属应用', dataIndex: 'appName', width: 160 },
          { title: '功能', dataIndex: 'featureName', width: 180 },
          { title: '编号引用', dataIndex: 'name' },
        ],
        fetchFn: async ({ pageNum, pageSize, keyword }) => {
          const normalizedKeyword = keyword?.trim().toLowerCase();
          const matchedReferences = normalizedKeyword
            ? references.filter((reference) =>
                [
                  reference.referenceKey,
                  reference.name,
                  reference.featureName,
                  reference.appName,
                  reference.domainName,
                ].some((value) => value.toLowerCase().includes(normalizedKeyword)),
              )
            : references;
          const startIndex = (pageNum - 1) * pageSize;
          return {
            records: matchedReferences.slice(startIndex, startIndex + pageSize),
            total: matchedReferences.length,
          };
        },
      }),
    [references],
  );
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '编号引用',
        dataIndex: 'reference',
        type: 'ref-selector',
        disabled: Boolean(detail),
        placeholder: '请选择编号引用',
        refSelector: referenceSelector,
        rules: [{ required: true, message: '请选择编号引用' }],
      },
      {
        label: '规则键',
        dataIndex: 'ruleKey',
        type: 'text',
        disabled: Boolean(detail),
        rules: [
          { required: true, whitespace: true, message: '规则键不能为空' },
          { max: 200, message: '规则键不能超过200个字符' },
        ],
      },
      {
        label: '名称',
        dataIndex: 'name',
        type: 'text',
        rules: [
          { required: true, whitespace: true, message: '名称不能为空' },
          { max: 100, message: '名称不能超过100个字符' },
        ],
      },
      {
        label: '流水作用域',
        dataIndex: 'scopeTypeEditor',
        type: 'custom',
        content: <ScopeSelector disabled={detail?.systemPreset} />,
      },
      {
        label: '重置周期',
        dataIndex: 'resetPeriod',
        type: 'select',
        options: resetOptions,
        rules: [{ required: true, message: '请选择重置周期' }],
      },
      {
        label: '起始流水值',
        dataIndex: 'startValue',
        type: 'number',
        min: 1,
        max: 2147483647,
        precision: 0,
        tooltip: '仅新分段使用此起始值。调整起始值不会重置已有流水。',
        rules: [
          {
            required: true,
            type: 'integer',
            min: 1,
            max: 2147483647,
            message: '起始流水值应为1至2147483647之间的整数',
          },
        ],
      },
      {
        label: '描述',
        dataIndex: 'description',
        type: 'textarea',
        fullWidth: true,
        rules: [{ max: 500, message: '描述不能超过500个字符' }],
      },
    ],
    [detail, referenceSelector],
  );
  const initialValues = useMemo(() => {
    // 规则绑定稳定引用；新增时优先使用当前左树选中的范围。
    const reference = detail
      ? references.find((candidate) => candidate.referenceKey === detail.referenceKey)
      : references.find(
          (candidate) =>
            (!context?.featureId || candidate.featureId === context.featureId) &&
            (!context?.appId || candidate.appId === context.appId) &&
            (!context?.domainId || candidate.domainId === context.domainId),
        );
    return {
      reference,
      ruleKey: detail?.ruleKey ?? '',
      name: detail?.name ?? '',
      scopeType: detail?.scopeType ?? reference?.allowedScopes[0],
      resetPeriod: detail?.resetPeriod ?? 'NEVER',
      startValue: detail?.startValue ?? 1,
      segments: detail?.segments ?? [
        { sort: 1, segmentType: 'FIXED', value: '', separator: '-' },
        { sort: 2, segmentType: 'SEQUENCE', length: 5, separator: '' },
      ],
      description: detail?.description ?? '',
    };
  }, [detail, references, context]);
  const saveMutation = useCommandMutation({
    mutationFn: numberRuleApi.save,
    onSuccess: async (savedId) => {
      if (isAddNew && !canView) {
        // 单独授权新增时不打开无权读取的详情，卸载后再关闭页签。
        setSavedWithoutDetail(true);
        await refreshEditQueries(queryClient, refreshKeys);
        feedback.success('新增成功');
        return;
      }
      await afterSave(savedId);
    },
  });
  useEffect(() => {
    if (savedWithoutDetail) void exit();
  }, [savedWithoutDetail, exit]);
  if (savedWithoutDetail) return null;
  const denied =
    !access.loading &&
    (!access.can(numberRuleAccess.permissions.list) || !(isAddNew ? canSave : canView));
  const accessError = access.error ?? (denied ? new Error('没有访问此编号规则的权限') : null);
  const unavailable =
    detail && referencesQuery.isSuccess && !initialValues.reference
      ? new Error('当前编号引用不可用，请核对编号引用注册')
      : null;
  return (
    <EditPage
      snapshot={snapshot}
      access={numberRuleAccess}
      title="编号规则"
      sections={[
        editFormSection('basic', '基本信息', fields),
        {
          key: 'segments',
          label: '编号格式',
          content: (editable) => <SegmentEditor editable={editable} actionsHost={actionsHost} />,
          extra: (editable) => (editable ? <div ref={setActionsHost} /> : null),
        },
      ]}
      initialValues={initialValues}
      operationType={canSave ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      loading={access.loading || isInitialQueryPending(detailQuery, referencesQuery)}
      error={
        accessError ??
        getBlockingQueryError(detailQuery) ??
        getBlockingQueryError(referencesQuery) ??
        unavailable
      }
      onRetry={() =>
        accessError
          ? access.refetch()
          : Promise.all([
              detailQuery.isEnabled && detailQuery.refetch(),
              referencesQuery.isEnabled && referencesQuery.refetch(),
            ])
      }
      onValuesChange={(changed, values, form) => {
        if (!Object.hasOwn(changed, 'reference')) return;
        const reference = values.reference as NumberReference | undefined;
        if (!reference?.allowedScopes.includes(values.scopeType as NumberScopeType))
          form.setFieldValue('scopeType', reference?.allowedScopes[0]);
        // 切换引用时只清理已不支持的来源，保留通用日期与其他格式。
        (values.segments as NumberRuleSegment[] | undefined)?.forEach((segment, index) => {
          if (
            (segment.segmentType === 'VARIABLE' || segment.segmentType === 'DATE') &&
            !reference?.variables.some(
              (variable) =>
                variable.segmentType === segment.segmentType && variable.key === segment.value,
            )
          ) {
            form.setFieldValue(['segments', index, 'value'], undefined);
          }
        });
      }}
      onSave={async (values) => {
        const reference = values.reference as NumberReference;
        const form: NumberRuleSaveForm = {
          id: billId,
          version: detail?.version,
          referenceKey: reference.referenceKey,
          ruleKey: String(values.ruleKey).trim(),
          name: String(values.name).trim(),
          scopeType: values.scopeType as NumberScopeType,
          resetPeriod: values.resetPeriod as NumberResetPeriod,
          startValue: Number(values.startValue),
          segments: normalizeSegments(values.segments as NumberRuleSegment[]),
          description: values.description ? String(values.description).trim() : undefined,
        };
        if (
          detail &&
          (detail.scopeType !== form.scopeType ||
            detail.resetPeriod !== form.resetPeriod ||
            detail.startValue !== form.startValue ||
            JSON.stringify(normalizeSegments(detail.segments)) !== JSON.stringify(form.segments))
        ) {
          // 分类改绑、业务取号不会改变规则版本。确认影响时重读使用情况，保留原编辑快照和版本。
          let current: NumberRuleVO;
          try {
            current = await numberRuleApi.detail(detail.id);
          } catch (error) {
            feedback.fromError(error, '读取规则使用情况失败，请稍后重试');
            return false;
          }
          if (current.version !== detail.version) {
            void feedback.warning('编号规则已被其他用户修改，请刷新后重试');
            return false;
          }
          if (current.hasCounter || Number(current.usageCount) > 0) {
            const confirmed = await confirmOperation({
              type: 'warning',
              title: '确认调整编号规则？',
              description: `${current.name} 当前有 ${current.usageCount} 处引用，${current.hasCounter ? '已产生流水' : '尚未产生流水'}。修改后仅影响新编号，已有流水不会因修改起始值而重置。请核对新格式和分段，避免与历史编号重复。`,
              confirmText: '保存',
            });
            if (!confirmed) return false;
          }
        }
        await saveMutation.mutateAsync(form);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default NumberRuleEditPage;
