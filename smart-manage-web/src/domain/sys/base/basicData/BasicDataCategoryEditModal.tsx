import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { numberRuleQueryKeys } from '@/domain/sys/base/numberRule/queryKeys';
import type { NumberRuleOption } from '@/domain/sys/base/numberRule/types';
import { basicDataApi } from './api';
import { basicDataAccess } from './permissions';
import { basicDataQueryKeys } from './queryKeys';
import type { BasicDataCategorySaveForm, BasicDataDomainNode } from './types';

type RuleValue = Pick<NumberRuleOption, 'ruleKey' | 'name'> & {
  pattern?: string;
  disabled?: boolean;
};

interface Props {
  open: boolean;
  categoryId: string | null;
  domain?: BasicDataDomainNode;
  readOnly: boolean;
  onClose: () => void;
  onSaved: () => Promise<void>;
}

const BasicDataCategoryEditModal = ({
  open,
  categoryId,
  domain,
  readOnly,
  onClose,
  onSaved,
}: Props) => {
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: basicDataQueryKeys.category(categoryId),
    queryFn: () => basicDataApi.categoryDetail(categoryId!),
    enabled: Boolean(open && categoryId),
    staleTime: 0,
  });
  const numberRulesQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: numberRuleQueryKeys.options('CATEGORY'),
    queryFn: basicDataApi.numberRuleOptions,
    enabled: open && !readOnly,
    staleTime: 0,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const rules = numberRulesQuery.data;
  const ruleSelector = useMemo(
    () =>
      defineRefSelector<RuleValue>({
        selectorKey: [...numberRuleQueryKeys.options('CATEGORY'), numberRulesQuery.dataUpdatedAt],
        modalTitle: '选择节点编号规则',
        fieldNames: { key: 'ruleKey', label: 'name' },
        displayRender: (rule) => (rule.disabled ? `${rule.name}（已停用）` : rule.name),
        columns: [
          { title: '名称', dataIndex: 'name', width: 180 },
          { title: '规则键', dataIndex: 'ruleKey', width: 220 },
          { title: '编号格式', dataIndex: 'pattern' },
        ],
        fetchFn: async ({ keyword, pageNum, pageSize }) => {
          const query = keyword?.trim().toLowerCase();
          const matches = (rules ?? []).filter(
            (rule) =>
              !query ||
              [rule.ruleKey, rule.name, rule.pattern].some((value) =>
                value.toLowerCase().includes(query),
              ),
          );
          const start = (pageNum - 1) * pageSize;
          return { records: matches.slice(start, start + pageSize), total: matches.length };
        },
      }),
    [rules, numberRulesQuery.dataUpdatedAt],
  );
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '编码',
        dataIndex: 'number',
        type: 'text',
        disabled: Boolean(categoryId),
        tooltip: '分类编码供业务和开放接口引用，创建后不可修改。',
        rules: [
          { required: true, whitespace: true, message: '编码不能为空' },
          { max: 64, message: '编码不能超过64个字符' },
        ],
      },
      {
        label: '名称',
        dataIndex: 'name',
        type: 'text',
        rules: [
          { required: true, whitespace: true, message: '名称不能为空' },
          { max: 128, message: '名称不能超过128个字符' },
        ],
      },
      {
        label: '所属领域',
        dataIndex: 'domainName',
        type: 'readonly',
      },
      {
        label: '节点编号模式',
        dataIndex: 'numberMode',
        type: 'select',
        options: [
          { label: '留空自动生成，可修改', value: 'AUTO_DEFAULT' },
          { label: '自动生成并锁定', value: 'AUTO_LOCKED' },
          { label: '人工填写', value: 'MANUAL' },
        ],
        rules: [{ required: true, message: '请选择节点编号模式' }],
      },
      {
        label: '节点编号规则',
        dataIndex: 'numberRule',
        type: 'ref-selector',
        refSelector: ruleSelector,
        fullWidth: true,
        placeholder: '请选择已启用的分类编号规则',
        rules: [
          { required: true, message: '请选择节点编号规则' },
          ({ getFieldValue }) => ({
            validator: async (_, rule: RuleValue | null) => {
              if (
                rule &&
                !rules?.some((option) => option.ruleKey === rule.ruleKey) &&
                (getFieldValue('numberMode') !== 'MANUAL' || rule.ruleKey !== detail?.numberRuleKey)
              ) {
                throw new Error('自动编号需选择已启用的编号规则');
              }
            },
          }),
        ],
      },
      { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
    ],
    [categoryId, detail, rules, ruleSelector],
  );
  const initialValues = useMemo(
    () => ({
      domainName: detail?.domainName ?? domain?.name,
      number: detail?.number ?? '',
      name: detail?.name ?? '',
      numberMode: detail?.numberMode ?? 'AUTO_DEFAULT',
      // 人工模式允许继续绑定已停用的规则，不能被启用候选或最新默认值替换。
      numberRule: detail
        ? {
            ruleKey: detail.numberRuleKey,
            name: detail.numberRuleName,
            disabled: !detail.numberRuleEnabled,
          }
        : (rules?.find((rule) => rule.defaultRule) ?? null),
      description: detail?.description ?? '',
    }),
    [domain?.name, detail, rules],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const domainId = detail?.domainId ?? domain?.id;
      if (!domainId) throw new Error('请重新选择所属领域');
      const form: BasicDataCategorySaveForm = {
        id: categoryId ?? undefined,
        version: detail?.version,
        domainId,
        number: detail?.number ?? String(values.number).trim(),
        name: String(values.name).trim(),
        numberMode: values.numberMode as BasicDataCategorySaveForm['numberMode'],
        numberRuleKey: (values.numberRule as RuleValue).ruleKey,
        description: values.description ? String(values.description).trim() : undefined,
      };
      await basicDataApi.saveCategory(form);
    },
    onSuccess: onSaved,
    successMessage: categoryId ? '分类保存成功' : '分类新增成功',
  });

  return (
    <ModalEditPage
      title="基础资料分类"
      open={open}
      readOnly={readOnly}
      onClose={onClose}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      onSave={saveMutation.mutateAsync}
      saving={saveMutation.isPending}
      loading={isInitialQueryPending(detailQuery, numberRulesQuery)}
      error={
        (getBlockingQueryError(detailQuery) ??
          (readOnly ? null : getBlockingQueryError(numberRulesQuery))) as Error | null
      }
      onRetry={() =>
        Promise.all([
          detailQuery.isEnabled && detailQuery.refetch(),
          numberRulesQuery.isEnabled && numberRulesQuery.refetch(),
        ])
      }
      access={basicDataAccess}
    />
  );
};

export default BasicDataCategoryEditModal;
