import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { getMenuEntries } from '@/domain/common/registry/menuEntries';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { OperationType } from '@/domain/common/page/types';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { menuApi } from './api';
import { menuAccess } from './permissions';
import { menuQueryKeys } from './queryKeys';
import { cancelInitialMenuReads, menuMutationKeys } from './menuMutationKeys';
import { menuSelectors } from './menuSelectors';
import type { ExternalOpenMode, MenuDetailVO, MenuTargetType } from './types';
import type { PageComponentProps } from '@/domain/common/page/types';

const MENU_LEVEL_CATEGORY = 0;
const MENU_LEVEL_PAGE = 1;
const INTERNAL_PAGE: MenuTargetType = 'INTERNAL_PAGE';
const EXTERNAL_LINK: MenuTargetType = 'EXTERNAL_LINK';

/** 前端提供即时反馈，后端仍负责最终 URL 安全校验。 */
function validateExternalUrl(_: unknown, rawValue: unknown) {
  const value = typeof rawValue === 'string' ? rawValue.trim() : '';
  if (!value) return Promise.reject(new Error('外部链接不能为空'));
  try {
    const url = new URL(value);
    if (!['http:', 'https:'].includes(url.protocol)) {
      return Promise.reject(new Error('外部链接必须使用 HTTP 或 HTTPS 协议'));
    }
    if (url.username || url.password) {
      return Promise.reject(new Error('外部链接不能包含账号密码'));
    }
    return Promise.resolve();
  } catch {
    return Promise.reject(new Error('请输入完整有效的外部链接'));
  }
}

type MenuSelection = Pick<MenuDetailVO, 'app' | 'feature' | 'component' | 'targetType' | 'level'>;

/** 菜单编辑页，应用、功能、权限和页面目标按作用域联动。 */
const MenuEditPage = (props: PageComponentProps) => {
  const queryClient = useQueryClient();
  const feedback = useOperationFeedback();
  const access = usePermissionAccess(menuAccess.prefix);
  const canView = access.can(menuAccess.permissions.detail);
  const canSave = access.can(menuAccess.permissions.save);
  const { isAddNew, afterSave, exit } = useEditSavePostCommit(props, (id) =>
    menuMutationKeys([id]),
  );
  const [savedWithoutDetail, setSavedWithoutDetail] = useState(false);
  const { appNumber, tabKey, operationType, billId } = props;

  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: menuQueryKeys.detail(billId),
    queryFn: () => menuApi.detail(billId!),
    enabled: !!billId && canView,
  });

  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const [selection, setSelection] = useState<MenuSelection>();
  const current = snapshot.editing && selection ? selection : detail;
  const selectedAppId = current?.app?.id;
  const selectedFeatureId = current?.feature?.id;
  const selectedLevel = current?.level;
  const selectedTargetType = current?.targetType;
  const selectors = menuSelectors(
    billId,
    selectedAppId,
    selectedFeatureId,
    selectedLevel === MENU_LEVEL_CATEGORY,
  );
  const entries = current?.feature?.featureKey ? getMenuEntries(current.feature.featureKey) : [];
  const internal = selectedLevel === MENU_LEVEL_PAGE && selectedTargetType === INTERNAL_PAGE;
  const targetProblem =
    internal && selectedFeatureId && !entries.length
      ? '当前功能没有可独立打开的已注册页面，请核对功能和页面注册。'
      : internal &&
          current?.component &&
          !entries.some((entry) => entry.componentKey === current.component)
        ? `原组件“${current.component}”不属于当前功能的可用页面，请重新选择。`
        : undefined;
  const initialValues = useMemo(() => {
    if (!detail) {
      return { sort: 99 };
    }
    return {
      number: detail.number ?? '',
      name: detail.name ?? '',
      level: detail.level ?? undefined,
      app: detail.app ?? null,
      feature: detail.feature ?? null,
      parent: detail.parent ?? null,
      permission: detail.permission ?? null,
      path: detail.path ?? '',
      component: detail.component ?? '',
      targetType: detail.targetType ?? undefined,
      externalUrl: detail.externalUrl ?? '',
      externalOpenMode: detail.externalOpenMode ?? undefined,
      icon: detail.icon ?? '',
      description: detail.description ?? '',
      sort: detail.sort ?? undefined,
    };
  }, [detail]);

  const fields: EditField[] = [
    {
      label: '名称',
      dataIndex: 'name',
      type: 'text',
      rules: [
        { required: true, whitespace: true, message: '名称不能为空' },
        { max: 255, message: '名称不能超过255个字符' },
      ],
    },
    {
      label: '编码',
      dataIndex: 'number',
      type: 'text',
      disabled: !isAddNew,
      placeholder: '例如：user 或 base_management',
      rules: [
        { required: true, message: '编码不能为空' },
        { max: 255, message: '编码不能超过255个字符' },
        {
          pattern: /^[a-z][a-z0-9]*(?:_[a-z0-9]+)*$/,
          message: '编码必须为小写字母、数字和下划线，且以小写字母开头',
        },
      ],
    },
    {
      label: '层级',
      dataIndex: 'level',
      type: 'select',
      options: [
        { label: '分组', value: MENU_LEVEL_CATEGORY },
        { label: '页面', value: MENU_LEVEL_PAGE },
      ],
      rules: [{ required: true, message: '层级不能为空' }],
    },
    {
      label: '所属应用',
      dataIndex: 'app',
      type: 'ref-selector',
      rules: [{ required: true, message: '所属应用不能为空' }],
      refSelector: selectors.app,
    },
    ...(selectedLevel === MENU_LEVEL_PAGE
      ? [
          {
            label: '所属功能',
            dataIndex: 'feature',
            type: 'ref-selector' as const,
            disabled: !selectedAppId,
            placeholder: selectedAppId ? '请选择所属功能' : '请先选择所属应用',
            rules: [{ required: true, message: '页面菜单的所属功能不能为空' }],
            refSelector: selectors.feature,
          },
          {
            label: '父分组（可选）',
            dataIndex: 'parent',
            type: 'ref-selector' as const,
            disabled: !selectedAppId,
            placeholder: selectedAppId ? '留空则显示在应用根级' : '请先选择所属应用',
            refSelector: selectors.parent,
          },
        ]
      : []),
    {
      label: '权限',
      dataIndex: 'permission',
      type: 'ref-selector',
      disabled: !selectedAppId || (selectedLevel !== MENU_LEVEL_CATEGORY && !selectedFeatureId),
      placeholder:
        selectedLevel === MENU_LEVEL_CATEGORY
          ? '请选择应用级权限'
          : selectedFeatureId
            ? '请选择功能权限'
            : '请先选择所属功能',
      rules: [{ required: true, message: '权限不能为空' }],
      refSelector: selectors.permission,
    },
    ...(selectedLevel === MENU_LEVEL_PAGE
      ? [
          {
            label: '页面目标',
            dataIndex: 'targetType',
            type: 'select' as const,
            options: [
              { label: '内部页面', value: INTERNAL_PAGE },
              { label: '外部链接', value: EXTERNAL_LINK },
            ],
            rules: [{ required: true, message: '页面目标不能为空' }],
          },
        ]
      : []),
    ...(internal
      ? [
          {
            label: '目标页面',
            dataIndex: 'component',
            type: 'select' as const,
            placeholder: selectedFeatureId ? '请选择目标页面' : '请先选择所属功能',
            disabled: !entries.length,
            options: entries.map((entry) => ({
              label: entries.some((other) => other !== entry && other.title === entry.title)
                ? `${entry.title}（${entry.componentKey}）`
                : entry.title,
              value: entry.componentKey,
            })),
            rules: [
              { required: true, message: '请选择目标页面' },
              { max: 512, message: '组件不能超过512个字符' },
              {
                type: 'enum' as const,
                enum: entries.map((entry) => entry.componentKey),
                message: '请选择当前功能的可用页面',
              },
            ],
          },
          {
            label: '路径',
            dataIndex: 'path',
            type: 'text' as const,
            disabled: true,
            rules: [
              { required: true, whitespace: true, message: '请重新选择目标页面以带出路径' },
              { max: 512, message: '路径不能超过512个字符' },
            ],
          },
        ]
      : []),
    ...(selectedLevel === MENU_LEVEL_PAGE && selectedTargetType === EXTERNAL_LINK
      ? [
          {
            label: '外部链接',
            dataIndex: 'externalUrl',
            type: 'text' as const,
            placeholder: '例如：https://x.com/home',
            fullWidth: true,
            rules: [
              { required: true, validator: validateExternalUrl },
              { max: 2048, message: '外部链接不能超过2048个字符' },
            ],
          },
          {
            label: '打开方式',
            dataIndex: 'externalOpenMode',
            type: 'select' as const,
            options: [
              { label: '新浏览器标签页', value: 'NEW_TAB' },
              { label: '工作台内嵌页（iframe）', value: 'IFRAME' },
            ],
            rules: [{ required: true, message: '打开方式不能为空' }],
          },
        ]
      : []),
    {
      label: '图标',
      dataIndex: 'icon',
      type: 'icon-selector',
      rules: [{ max: 255, message: '图标不能超过255个字符' }],
    },
    {
      label: '排序',
      dataIndex: 'sort',
      type: 'number',
      precision: 0,
      min: -2147483648,
      max: 2147483647,
    },
    {
      label: '描述',
      dataIndex: 'description',
      type: 'textarea',
      fullWidth: true,
      rules: [{ max: 512, message: '描述不能超过512个字符' }],
    },
  ];

  const handleSave = async (values: Record<string, unknown>) => {
    const name = (values.name as string).trim();
    const app = values.app as { id: string } | null;
    const feature = values.feature as { id: string } | null;
    const parent = values.parent as { id: string; number?: string; name?: string } | null;
    const permission = values.permission as { id: string } | null;

    if (!app?.id) throw new Error('所属应用不能为空');

    return menuApi.save({
      id: billId ?? undefined,
      version: detail?.version,
      name,
      number: (values.number as string).trim(),
      level: values.level as number,
      appId: app.id,
      featureId: feature?.id,
      parentId: parent?.id ?? undefined,
      permissionId: permission?.id ?? undefined,
      path: (values.path as string | undefined)?.trim() || undefined,
      component: (values.component as string | undefined)?.trim() || undefined,
      targetType: values.targetType as MenuTargetType | undefined,
      externalUrl: (values.externalUrl as string | undefined)?.trim() || undefined,
      externalOpenMode: values.externalOpenMode as ExternalOpenMode | undefined,
      icon: (values.icon as string) ?? undefined,
      description: (values.description as string) ?? undefined,
      sort: (values.sort as number) ?? undefined,
    });
  };
  const saveMutation = useCommandMutation({
    mutationFn: handleSave,
    onSuccess: async (savedId) => {
      const keys = menuMutationKeys(isAddNew && !canView ? [] : [savedId]);
      await cancelInitialMenuReads(queryClient, keys);
      if (isAddNew && !canView) {
        // 保存和查看相互独立。先卸载已保存表单释放脏数据保护，不打开无权读取的详情。
        setSavedWithoutDetail(true);
        await refreshEditQueries(queryClient, keys);
        feedback.success('新增成功');
        return;
      }
      await afterSave(savedId);
      setSelection(undefined);
    },
  });
  useEffect(() => {
    if (savedWithoutDetail) void exit();
  }, [exit, savedWithoutDetail]);
  if (savedWithoutDetail) return null;

  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ??
    (denied ? new Error(isAddNew ? '没有新增菜单的权限' : '没有查看菜单的权限') : null);
  const basic = editFormSection('basic', '基本信息', fields);
  if (targetProblem) {
    basic.notice = { key: 'menu-entry-unavailable', type: 'warning', title: targetProblem };
  }
  return (
    <EditPage
      snapshot={snapshot}
      access={menuAccess}
      title="菜单"
      sections={[basic]}
      initialValues={initialValues}
      operationType={canSave ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      loading={access.loading || isInitialQueryPending(detailQuery)}
      error={accessError ?? getBlockingQueryError(detailQuery)}
      onRetry={() => (accessError ? access.refetch() : detailQuery.refetch())}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onValuesChange={(changed, _, form) => {
        const levelChanged = Object.hasOwn(changed, 'level');
        const appChanged =
          Object.hasOwn(changed, 'app') && form.getFieldValue('app')?.id !== selectedAppId;
        const featureChanged =
          Object.hasOwn(changed, 'feature') &&
          form.getFieldValue('feature')?.id !== selectedFeatureId;
        const targetChanged = Object.hasOwn(changed, 'targetType');
        const componentChanged = Object.hasOwn(changed, 'component');
        if (!(levelChanged || appChanged || featureChanged || targetChanged || componentChanged))
          return;

        if (appChanged || (levelChanged && changed.level === MENU_LEVEL_CATEGORY)) {
          // 跨应用不能沿用原分组和功能，根分组也不能保留页面引用。
          form.setFieldsValue({ parent: null, feature: null });
        }
        if (levelChanged || appChanged || featureChanged) form.setFieldValue('permission', null);
        if (levelChanged) {
          form.setFieldValue(
            'targetType',
            changed.level === MENU_LEVEL_PAGE ? INTERNAL_PAGE : undefined,
          );
        }
        if (levelChanged || targetChanged) {
          form.setFieldsValue({ externalUrl: '', externalOpenMode: undefined });
        }

        // 只有用户主动切换归属或目标时才自动带出唯一候选，加载旧数据不改写未知组件。
        const { app, feature, level, targetType } = form.getFieldsValue(true) as MenuSelection;
        const options =
          targetType === INTERNAL_PAGE && feature?.featureKey
            ? getMenuEntries(feature.featureKey)
            : [];
        const entry = componentChanged
          ? options.find((option) => option.componentKey === changed.component)
          : options.length === 1
            ? options[0]
            : undefined;
        form.setFieldsValue({ component: entry?.componentKey, path: entry?.path ?? '' });
        setSelection({ app, feature, level, targetType, component: entry?.componentKey });
      }}
      onExit={exit}
    />
  );
};

export default MenuEditPage;
