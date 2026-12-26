import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { Form } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { orgApi } from './api';
import { confirmOrgImpact } from './OrgImpact';
import { orgAccess } from './permissions';
import { orgQueryKeys } from './queryKeys';
import { useOrgRefSelector } from './refSelector/useOrgRefSelector';
import type { OrgRefRecord } from './refSelector/useOrgRefSelector';
import type { OrgSaveForm, OrgType } from './types';

interface Props {
  open: boolean;
  orgId: string | null;
  defaultParent?: OrgRefRecord;
  readOnly: boolean;
  onClose: () => void;
  onSaved: (structureChanged: boolean) => Promise<void>;
}

const OrgEditModal = ({ open, orgId, defaultParent, readOnly, onClose, onSaved }: Props) => {
  const [form] = Form.useForm();
  const confirm = useOperationConfirm();
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: orgQueryKeys.detail(orgId),
    queryFn: () => orgApi.detail(orgId!),
    enabled: Boolean(open && orgId),
    staleTime: 0,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const locked = readOnly || Boolean(detailQuery.data?.archived);
  const parent = Form.useWatch<OrgRefRecord | null>('parentOrg', form);
  const childType = Form.useWatch<OrgType>('orgType', form) ?? detail?.orgType ?? 'DEPARTMENT';
  // 原始引用只带 ID、名称和编码，新选上级同时带回组织类型。
  const parentType =
    parent?.orgType ?? (parent && parent.id === detail?.parent?.id ? detail.parentType : undefined);
  const hasParent = Boolean(parent);
  const parentRefSelector = useOrgRefSelector(orgId ?? undefined, open && !locked, childType);
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '编码',
        dataIndex: 'number',
        type: 'text',
        rules: [
          { required: true, whitespace: true, message: '编码不能为空' },
          { max: 100, message: '编码不能超过100个字符' },
          { pattern: /^[^/]+$/, message: '编码不能包含 /' },
        ],
      },
      {
        label: '名称',
        dataIndex: 'name',
        type: 'text',
        rules: [
          { required: true, whitespace: true, message: '名称不能为空' },
          { max: 100, message: '名称不能超过100个字符' },
          { pattern: /^[^/]+$/, message: '名称不能包含 /' },
        ],
      },
      {
        label: '上级组织',
        dataIndex: 'parentOrg',
        type: 'ref-selector',
        disabled: childType === 'GROUP',
        refSelector: parentRefSelector,
        placeholder: '不选择表示顶级组织',
      },
      {
        label: '组织类型',
        dataIndex: 'orgType',
        type: 'select',
        tooltip: '集团只能位于顶级，改为集团前请先清空上级。部门下只能设置部门。',
        options: [
          ...(!hasParent ? [{ label: '集团', value: 'GROUP' }] : []),
          ...(parentType !== 'DEPARTMENT' ? [{ label: '公司', value: 'COMPANY' }] : []),
          { label: '部门', value: 'DEPARTMENT' },
        ],
        rules: [{ required: true, message: '组织类型不能为空' }],
      },
      {
        label: '排序',
        dataIndex: 'sort',
        type: 'number',
        rules: [
          { required: true, message: '排序不能为空' },
          { type: 'integer', min: 0, max: 999999, message: '排序必须是0至999999的整数' },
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
    [childType, hasParent, parentType, parentRefSelector],
  );
  const initialValues = useMemo(() => {
    return {
      number: detail?.number ?? '',
      name: detail?.name ?? '',
      // 编辑时保留根组织的空上级，只有新增才使用树节点作为默认上级。
      parentOrg: orgId ? (detail?.parent ?? null) : (defaultParent ?? null),
      orgType: detail?.orgType ?? ('DEPARTMENT' as OrgType),
      sort: detail?.sort ?? 99,
      description: detail?.description ?? '',
    };
  }, [defaultParent, detail, orgId]);
  // 编辑时只有路径和层级变更需要额外确认，并同步登录用户的任职信息。
  const changesStructure = (payload: OrgSaveForm) =>
    Boolean(
      detail &&
      (payload.parentId !== (detail.parent?.id ?? undefined) ||
        payload.number !== detail.number ||
        payload.name !== detail.name ||
        payload.orgType !== detail.orgType),
    );
  const saveMutation = useCommandMutation({
    mutationFn: orgApi.save,
    onSuccess: (_, payload) => onSaved(changesStructure(payload)),
    successMessage: orgId ? '组织保存成功' : '组织新增成功',
  });
  const preview = useCommandMutation({ mutationFn: orgApi.previewSave });
  const save = async (values: Record<string, unknown>) => {
    const payload: OrgSaveForm = {
      id: orgId ?? undefined,
      version: detail?.version,
      number: String(values.number).trim(),
      name: String(values.name).trim(),
      parentId: (values.parentOrg as OrgRefRecord | null)?.id,
      orgType: String(values.orgType) as OrgType,
      sort: Number(values.sort),
      description: values.description ? String(values.description).trim() : undefined,
    };
    if (changesStructure(payload)) {
      const impact = await preview.mutateAsync(payload);
      const parentChanged = payload.parentId !== (detail?.parent?.id ?? undefined);
      if (!(await confirmOrgImpact(confirm, 'save', impact, { parentChanged }))) return;
      // 在预览与提交之间，目标上级可能已移至另一分支。保留预览中的版本供服务端核对。
      const targetParentVersion = impact.items[0]?.targetParentVersion;
      await saveMutation.mutateAsync({ ...payload, targetParentVersion });
      return;
    }
    await saveMutation.mutateAsync(payload);
  };

  return (
    <ModalEditPage
      title="组织"
      form={form}
      readOnly={locked}
      open={open}
      onClose={onClose}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      onSave={save}
      saving={saveMutation.isPending || preview.isPending}
      loading={isInitialQueryPending(detailQuery)}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
      access={orgAccess}
    />
  );
};

export default OrgEditModal;
