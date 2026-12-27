import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { basicDataApi } from './api';
import { basicDataAccess } from './permissions';
import { basicDataQueryKeys } from './queryKeys';
import type { BasicDataSaveForm } from './types';
import { useBasicDataRefSelector } from './refSelector';

const BasicDataEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, billId, operationType, context } = props;
  const access = usePermissionAccess(basicDataAccess.prefix);
  const canView = access.can(basicDataAccess.permissions.detail);
  const canSave = access.can(basicDataAccess.permissions.save);
  const client = useQueryClient();
  const feedback = useOperationFeedback();
  const [savedWithoutDetail, setSavedWithoutDetail] = useState(false);
  const { isAddNew, afterSave, exit } = useEditSavePostCommit(props, basicDataQueryKeys.all);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    // 新增页使用临时页签标识隔离查询状态，避免复用 detail(undefined) 的历史错误缓存。
    queryKey: basicDataQueryKeys.detail(isAddNew ? tabKey : billId),
    queryFn: () => basicDataApi.detail(billId!),
    enabled: Boolean(!isAddNew && billId && canView),
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const categoryId = isAddNew ? context?.categoryId : detail?.category.id;
  const categoryQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: isAddNew
      ? basicDataQueryKeys.createNewData(categoryId)
      : basicDataQueryKeys.category(categoryId),
    queryFn: () =>
      isAddNew ? basicDataApi.createNewData(categoryId!) : basicDataApi.categoryDetail(categoryId!),
    enabled: Boolean(categoryId && (isAddNew ? canSave : canView)),
  });
  const parentRefSelector = useBasicDataRefSelector(categoryQuery.data, billId);
  const numberMode = categoryQuery.data?.numberMode ?? 'AUTO_DEFAULT';
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '编码',
        dataIndex: 'number',
        type: 'text',
        disabled: numberMode === 'AUTO_LOCKED',
        placeholder:
          numberMode === 'AUTO_DEFAULT'
            ? '留空则保存时自动生成'
            : numberMode === 'AUTO_LOCKED'
              ? '保存时自动生成'
              : undefined,
        rules: [
          {
            required: numberMode === 'MANUAL' || (!isAddNew && numberMode !== 'AUTO_LOCKED'),
            whitespace: true,
            message: '编码不能为空',
          },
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
        label: '所属分类',
        dataIndex: 'category',
        type: 'ref-selector',
        disabled: true,
        refSelector: {
          selectorKey: ['sys-base-basic-data-category', categoryId],
          modalTitle: '所属分类',
          fetchFn: async () => ({ records: [], total: 0 }),
          displayRender: (record) => String(record.name ?? ''),
          fieldNames: { key: 'id', label: 'name' },
          columns: [
            { title: '编码', dataIndex: 'number', width: 160 },
            { title: '名称', dataIndex: 'name' },
          ],
        },
      },
      {
        label: '上级基础资料',
        dataIndex: 'parent',
        type: 'ref-selector',
        refSelector: parentRefSelector,
        placeholder: '不选择则为一级资料',
      },
      {
        label: '排序',
        dataIndex: 'sort',
        type: 'number',
        precision: 0,
        tooltip: '同级资料按排序值从小到大排列，排序相同按编码排列。',
      },
      { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
    ],
    [categoryId, isAddNew, numberMode, parentRefSelector],
  );
  const initialValues = useMemo(
    () => ({
      number: detail?.number ?? '',
      name: detail?.name ?? '',
      category: categoryQuery.data ?? null,
      parent: detail?.parent ?? null,
      sort: detail?.sort ?? 0,
      description: detail?.description ?? '',
    }),
    [categoryQuery.data, detail],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      if (!categoryId) throw new Error('未指定基础资料分类');
      const form: BasicDataSaveForm = {
        id: billId,
        version: detail?.version,
        categoryId,
        parentId: (values.parent as { id?: string } | null)?.id,
        number:
          numberMode !== 'AUTO_LOCKED' && values.number ? String(values.number).trim() : undefined,
        name: String(values.name).trim(),
        description: values.description ? String(values.description).trim() : undefined,
        sort: Number(values.sort ?? 0),
      };
      return basicDataApi.save(form);
    },
    onSuccess: async (savedId) => {
      if (isAddNew && !canView) {
        // 保存和详情授权相互独立，无详情权限时先卸载表单，避免晋升到无权读取的页签。
        setSavedWithoutDetail(true);
        await refreshEditQueries(client, [basicDataQueryKeys.all]);
        feedback.success('新增成功');
        return;
      }
      await afterSave(savedId);
    },
  });
  useEffect(() => {
    if (savedWithoutDetail) void exit();
  }, [exit, savedWithoutDetail]);
  if (savedWithoutDetail) return null;
  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ??
    (denied ? new Error(isAddNew ? '没有新增基础资料的权限' : '没有查看基础资料的权限') : null);

  return (
    <EditPage
      snapshot={snapshot}
      access={basicDataAccess}
      title="基础资料"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={canSave ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      loading={access.loading || isInitialQueryPending(detailQuery, categoryQuery)}
      error={
        (accessError ??
          (isAddNew && !categoryId ? new Error('请先选择基础资料分类') : null) ??
          (!isAddNew ? getBlockingQueryError(detailQuery) : null) ??
          getBlockingQueryError(categoryQuery)) as Error | null
      }
      onRetry={() =>
        accessError
          ? access.refetch()
          : Promise.all([
              detailQuery.isEnabled && detailQuery.refetch(),
              categoryQuery.isEnabled && categoryQuery.refetch(),
            ])
      }
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default BasicDataEditPage;
