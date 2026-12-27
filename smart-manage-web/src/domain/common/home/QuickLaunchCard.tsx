import { useUserStore } from '@/stores/user';
import { useMemo, useState } from 'react';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppstoreOutlined from '@ant-design/icons/AppstoreOutlined';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import SearchOutlined from '@ant-design/icons/SearchOutlined';
import { Button, Card, Empty, Input, Spin, Tree } from 'antd';
import type { TreeDataNode, TreeProps } from 'antd';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { resolveIcon } from '@/domain/common/component/iconResolver';
import { quickLaunchApi, quickLaunchQueryKeys } from '@/domain/sys/base/user/quickLaunchApi';
import type {
  HomeQuickLaunchScope,
  QuickLaunchItemVO,
  QuickLaunchScopeForm,
} from '@/domain/sys/base/user/quickLaunchApi';
import { openMenuItem } from '@/services/navigationService';
import { retainedPageLimitMessage } from '@/stores/workbench';
import './QuickLaunchCard.css';

interface QuickLaunchCardProps {
  scope: HomeQuickLaunchScope;
  appNumber?: string;
}

const menuKey = (menuId: string) => `menu:${menuId}`;

function buildTreeData(options: QuickLaunchItemVO[], keyword: string) {
  const normalizedKeyword = keyword.trim().toLocaleLowerCase();
  const filteredOptions = normalizedKeyword
    ? options.filter((option) =>
        [option.name, option.appName, option.groupName]
          .filter(Boolean)
          .some((text) => text?.toLocaleLowerCase().includes(normalizedKeyword)),
      )
    : options;
  const applicationGroups = new Map<string, Map<string, QuickLaunchItemVO[]>>();
  for (const option of filteredOptions) {
    const groupMap = applicationGroups.get(option.appNumber) ?? new Map();
    const groupName = option.groupName || '应用菜单';
    const group = groupMap.get(groupName) ?? [];
    group.push(option);
    groupMap.set(groupName, group);
    applicationGroups.set(option.appNumber, groupMap);
  }
  const treeData: TreeDataNode[] = [...applicationGroups.entries()].map(
    ([applicationNumber, groupMap]) => {
      return {
        key: `app:${applicationNumber}`,
        title: groupMap.values().next().value?.[0]?.appName || applicationNumber,
        children: [...groupMap.entries()].map(([groupName, groupOptions]) => ({
          key: `group:${applicationNumber}:${groupName}`,
          title: groupName,
          children: groupOptions.map((option) => ({
            key: menuKey(option.menuId),
            title: option.name,
            isLeaf: true,
          })),
        })),
      };
    },
  );
  return { treeData, visibleIds: new Set(filteredOptions.map((option) => option.menuId)) };
}

const QuickLaunchCard = ({ scope, appNumber }: QuickLaunchCardProps) => {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const hasOrganization = useUserStore((state) => Boolean(state.userInfo?.currentOrgId));
  const [managerOpen, setManagerOpen] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [selectedMenuIds, setSelectedMenuIds] = useState<string[] | null>(null);
  const scopeForm = useMemo<QuickLaunchScopeForm>(
    () => ({ scope, ...(appNumber ? { appNumber } : {}) }),
    [appNumber, scope],
  );
  const listQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: quickLaunchQueryKeys.list(scopeForm),
    queryFn: () => quickLaunchApi.list(scopeForm),
  });
  const configurationQuery = useQuery({
    meta: { errorPresentation: 'local' },
    queryKey: quickLaunchQueryKeys.configuration(scopeForm),
    queryFn: () => quickLaunchApi.configuration(scopeForm),
    enabled: managerOpen && hasOrganization,
  });
  const saveMutation = useMutation({
    mutationFn: (menuIds: string[]) =>
      quickLaunchApi.save({
        ...scopeForm,
        menuIds,
      }),
    onSuccess: async () => {
      setManagerOpen(false);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: quickLaunchQueryKeys.list(scopeForm) }),
        queryClient.invalidateQueries({
          queryKey: quickLaunchQueryKeys.configuration(scopeForm),
          refetchType: 'none',
        }),
      ]);
      feedback.success('快速发起已更新');
    },
    onError: (error) => feedback.fromError(error, '快速发起保存失败'),
  });

  const { treeData, visibleIds } = useMemo(
    () => buildTreeData(configurationQuery.data?.options ?? [], keyword),
    [configurationQuery.data?.options, keyword],
  );
  const listError = getBlockingQueryError(listQuery);
  // 保存会整体替换配置。重开时缓存仍可能是上次编辑前的选择，待读取完成再开放勾选和提交。
  const configurationError = configurationQuery.error;
  const configurationLoading =
    configurationQuery.isPending || configurationQuery.fetchStatus !== 'idle';
  const currentIds = selectedMenuIds ?? configurationQuery.data?.selectedMenuIds ?? [];
  const canSave =
    hasOrganization &&
    configurationQuery.isSuccess &&
    !configurationLoading &&
    !saveMutation.isPending;

  const handleCheck: TreeProps['onCheck'] = (nextCheckedKeys) => {
    const keys = Array.isArray(nextCheckedKeys) ? nextCheckedKeys : nextCheckedKeys.checked;
    // 树仅回传本次筛选命中的节点。原有入口保留相对顺序，新勾选的入口追加到末尾。
    const checked = new Set(keys.map(String));
    const next = new Set(
      currentIds.filter((menuId) => !visibleIds.has(menuId) || checked.has(menuKey(menuId))),
    );
    for (const menuId of visibleIds) {
      if (checked.has(menuKey(menuId))) next.add(menuId);
    }
    setSelectedMenuIds([...next]);
  };

  const handleLaunch = async (item: QuickLaunchItemVO) => {
    try {
      const result = await openMenuItem(item.appNumber, {
        id: item.menuId,
        number: item.menuNumber,
        name: item.name,
        icon: item.icon ?? '',
        level: 1,
        routes: [],
        component: item.component,
        targetType: item.targetType,
        externalUrl: item.externalUrl,
        externalOpenMode: item.externalOpenMode,
      });
      if (result.status === 'failed') feedback.fromError(result.error, '快捷入口打开失败');
      if (result.status === 'capacity-exceeded') {
        feedback.warning(retainedPageLimitMessage());
      }
    } catch (error) {
      feedback.fromError(error, '快捷入口打开失败');
    }
  };

  return (
    <>
      <Card className="sm-home-card sm-quick-launch-card" title="快速发起" variant="borderless">
        {listError ? (
          <RequestErrorState error={listError} onRetry={() => void listQuery.refetch()} />
        ) : (
          <Spin spinning={listQuery.isPending}>
            <div className="sm-quick-launch-scroll">
              <div className="sm-quick-launch-grid">
                {(listQuery.data ?? []).map((item) => (
                  <button
                    key={item.menuId}
                    type="button"
                    className="sm-quick-launch-item"
                    title={`${item.appName} · ${item.name}`}
                    onClick={() => void handleLaunch(item)}
                  >
                    <span className="sm-quick-launch-icon">
                      {resolveIcon(item.icon, <AppstoreOutlined />)}
                    </span>
                    <span className="sm-quick-launch-name">{item.name}</span>
                  </button>
                ))}
                {hasOrganization && (
                  <button
                    type="button"
                    className="sm-quick-launch-item sm-quick-launch-item--add"
                    title="管理快速发起"
                    onClick={() => {
                      setKeyword('');
                      setSelectedMenuIds(null);
                      setManagerOpen(true);
                    }}
                  >
                    <span className="sm-quick-launch-icon">
                      <PlusOutlined />
                    </span>
                    <span className="sm-quick-launch-name">添加</span>
                  </button>
                )}
              </div>
            </div>
          </Spin>
        )}
      </Card>
      <AppModal
        title="快速发起管理"
        open={managerOpen}
        width={560}
        closeDisabled={saveMutation.isPending}
        onCancel={() => setManagerOpen(false)}
        headerExtra={
          <Input
            className="sm-quick-launch-search"
            allowClear
            disabled={saveMutation.isPending}
            prefix={<SearchOutlined />}
            placeholder="搜索应用或菜单"
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
          />
        }
        footer={
          <>
            <Button disabled={saveMutation.isPending} onClick={() => setManagerOpen(false)}>
              取消
            </Button>
            <Button
              type="primary"
              loading={saveMutation.isPending}
              disabled={!canSave}
              onClick={() => {
                if (canSave) saveMutation.mutate(currentIds);
              }}
            >
              确定
            </Button>
          </>
        }
      >
        <div className="sm-quick-launch-manager-content">
          <Spin spinning={configurationLoading}>
            {configurationError && (
              <RequestErrorState
                error={configurationQuery.error}
                onRetry={() => void configurationQuery.refetch()}
              />
            )}
            {!configurationError &&
              !configurationLoading &&
              (treeData.length ? (
                <Tree
                  className="sm-quick-launch-tree"
                  blockNode
                  checkable
                  defaultExpandAll
                  selectable={false}
                  checkedKeys={currentIds.filter((menuId) => visibleIds.has(menuId)).map(menuKey)}
                  disabled={saveMutation.isPending}
                  treeData={treeData}
                  onCheck={handleCheck}
                />
              ) : (
                <Empty description={keyword ? '没有匹配的菜单' : '当前范围内暂无可用菜单'} />
              ))}
          </Spin>
        </div>
      </AppModal>
    </>
  );
};

export default QuickLaunchCard;
