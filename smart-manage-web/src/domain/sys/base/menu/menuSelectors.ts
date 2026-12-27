import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { appReferenceFields } from '../app/refSelector/useAppRefSelector';
import { menuApi } from './api';
import type { MenuFeatureVO, MenuReferenceVO } from './types';

const referenceFields = {
  displayRender: (record: MenuReferenceVO) => record.name,
  fieldNames: { key: 'id', label: 'name' },
  columns: [
    { title: '编码', dataIndex: 'number', width: 200 },
    { title: '名称', dataIndex: 'name' },
  ],
};

/** 菜单保存权限只读取当前范围的分页候选，打开详情不申请各管理列表的权限。 */
export function menuSelectors(
  billId: string | undefined,
  appId: string | undefined,
  featureId: string | undefined,
  appLevel: boolean,
) {
  return {
    app: defineRefSelector<MenuReferenceVO>({
      ...appReferenceFields,
      selectorKey: 'sys-menu-app',
      fetchFn: menuApi.appOptions,
    }),
    feature: defineRefSelector<MenuFeatureVO>({
      ...referenceFields,
      selectorKey: ['sys-menu-feature', appId],
      modalTitle: '选择功能',
      fetchFn: (params) => menuApi.featureOptions({ ...params, appId: appId! }),
    }),
    parent: defineRefSelector<MenuReferenceVO>({
      ...referenceFields,
      selectorKey: ['sys-menu-parent', appId, billId],
      modalTitle: '选择父分组',
      fetchFn: (params) => menuApi.parentOptions({ ...params, appId: appId!, excludeId: billId }),
    }),
    permission: defineRefSelector<MenuReferenceVO>({
      ...referenceFields,
      selectorKey: ['sys-perm-menu', appId, featureId, appLevel],
      modalTitle: '选择权限',
      fetchFn: (params) =>
        menuApi.permissionOptions({
          ...params,
          appId: appId!,
          ...(appLevel ? { appLevel: true } : { featureId: featureId! }),
        }),
    }),
  };
}
