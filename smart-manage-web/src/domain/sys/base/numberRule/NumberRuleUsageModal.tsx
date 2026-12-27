import { useQuery } from '@tanstack/react-query';
import { Button, Descriptions, Spin, Table } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { findMenuEntry } from '@/pages/workbench/menuNavigation';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { basicDataAccess } from '../basicData/permissions';
import { getUserMenusByAppNumber } from '../menu/api';
import { menuQueryKeys } from '../menu/queryKeys';
import { numberRuleApi } from './api';
import { numberRuleQueryKeys } from './queryKeys';
import type { NumberRuleUsage, NumberRuleVO } from './types';
import './NumberRuleUsageModal.css';

interface Props {
  rule: NumberRuleVO;
  appNumber: string;
  onClose: () => void;
}

const modeLabels = {
  MANUAL: '人工填写',
  AUTO_DEFAULT: '留空自动生成',
  AUTO_LOCKED: '自动生成并锁定',
};

function UsageSummary({ usage, preset }: { usage: NumberRuleUsage; preset: boolean }) {
  // 手工分类保留绑定，允许停用规则，但仍须先换绑才能删除。
  const disableBlocks = [
    usage.defaultRule && '默认规则',
    usage.automaticCount > 0 && '自动编号分类引用',
  ].filter(Boolean);
  const deleteBlocks = [
    ...disableBlocks,
    usage.manualCount > 0 && '手工编号分类引用',
    preset && '系统预置',
    usage.hasCounter && '已产生流水',
  ].filter(Boolean);
  return (
    <Descriptions
      size="small"
      column={2}
      items={[
        { key: 'reference', label: '编号引用', children: usage.referenceName },
        { key: 'default', label: '默认规则', children: usage.defaultRule ? '是' : '否' },
        { key: 'auto', label: '自动编号分类', children: usage.automaticCount },
        { key: 'manual', label: '手工编号分类', children: usage.manualCount },
        { key: 'counter', label: '已产生流水', children: usage.hasCounter ? '是' : '否' },
        { key: 'preset', label: '系统预置', children: preset ? '是' : '否' },
        { key: 'disable', label: '停用限制', span: 2, children: disableBlocks.join('、') || '无' },
        { key: 'delete', label: '删除限制', span: 2, children: deleteBlocks.join('、') || '无' },
      ]}
    />
  );
}

export default function NumberRuleUsageModal({ rule, appNumber, onClose }: Props) {
  const basicAuth = usePermissionAccess(basicDataAccess.prefix);
  const query = useQuery({
    queryKey: numberRuleQueryKeys.usage(rule.id),
    queryFn: () => numberRuleApi.usage(rule.id),
    meta: { errorPresentation: 'local-initial' },
    staleTime: 0,
    gcTime: 0,
  });
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    enabled: false,
  });
  const entry = menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], 'basic_data') : null;
  const componentKey = componentKeys.basicData;
  const canLocate =
    entry?.targetType === 'INTERNAL_PAGE' && entry.component?.trim() === componentKey;
  const locate = (categoryId: string) => {
    const store = useWorkbenchStore.getState();
    const tab = {
      key: createListTabKey(componentKey),
      componentKey,
      pageType: 'LIST' as const,
      closable: true,
      context: { categoryId, revision: generateUUID() },
    };
    const result = store.addContentTab(appNumber, {
      ...tab,
      label: getRegisteredTabTitle(componentKey, tab.pageType),
    });
    if (result === 'activated') store.replaceContentTab(appNumber, tab.key, tab);
    if (result !== 'capacity-exceeded') onClose();
  };
  const error = getBlockingQueryError(query);
  const usage = query.data;
  return (
    <AppModal
      open
      title={`引用情况 · ${rule.name}`}
      onCancel={onClose}
      width={740}
      footer={<Button onClick={onClose}>关闭</Button>}
    >
      <div className="sm-number-rule-usage">
        {error ? (
          <RequestErrorState error={error} onRetry={() => void query.refetch()} />
        ) : !usage ? (
          <Spin />
        ) : (
          <>
            <UsageSummary usage={usage} preset={rule.systemPreset} />
            {usage.categoriesVisible &&
              basicAuth.can(basicDataAccess.permissions.list) &&
              usage.categories.length > 0 && (
                <Table
                  size="small"
                  rowKey="id"
                  dataSource={usage.categories}
                  pagination={{ hideOnSinglePage: true, pageSize: 6, showSizeChanger: false }}
                  columns={[
                    {
                      title: '分类编码',
                      dataIndex: 'number',
                      ellipsis: true,
                      render: (value, category) =>
                        canLocate ? (
                          <Button
                            type="link"
                            size="small"
                            title="定位到基础资料"
                            onClick={() => locate(category.id)}
                          >
                            {value}
                          </Button>
                        ) : (
                          value
                        ),
                    },
                    { title: '分类名称', dataIndex: 'name', ellipsis: true },
                    {
                      title: '节点编号模式',
                      width: 158,
                      ellipsis: true,
                      render: (_, category) => modeLabels[category.numberMode],
                    },
                    {
                      title: '状态',
                      width: 80,
                      ellipsis: true,
                      render: (_, category) => (category.enabled ? '启用' : '禁用'),
                    },
                  ]}
                />
              )}
          </>
        )}
      </div>
    </AppModal>
  );
}
