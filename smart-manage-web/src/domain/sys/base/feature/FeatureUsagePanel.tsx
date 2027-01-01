import { useState, type ReactNode } from 'react';
import { useQuery, type UseQueryResult } from '@tanstack/react-query';
import { Button, ConfigProvider, Spin, Table, Tabs, Typography, type TabsProps } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { publishedPage } from '@/domain/common/registry/componentRegistry';
import { menuApi } from '../menu/api';
import { menuAccess } from '../menu/permissions';
import { menuQueryKeys } from '../menu/queryKeys';
import { permissionApi } from '../permission/api';
import { permissionAccess } from '../permission/permissions';
import { permissionQueryKeys } from '../permission/queryKeys';
import { featureApi } from './api';
import { FeatureDataObjectTable } from './FeatureDataObjectTable';
import { featureMenus, registeredPages } from './featureUsage';
import { featureQueryKeys } from './queryKeys';
import type { FeatureVO } from './types';
import { useFeatureNavigation } from './useFeatureNavigation';

const pagination = { hideOnSinglePage: true, pageSize: 5, showSizeChanger: false };
const pageLabels = { LIST: '列表', CUSTOM: '自定义', EDIT: '编辑' };

interface Props {
  feature: FeatureVO;
  appNumber: string;
  canReadDataObjects: boolean;
  editing: boolean;
  onClose: () => void;
}

// 关系查询失败时在本分区重试，不阻断功能配置的查看和保存。
function section(query: UseQueryResult, content: ReactNode) {
  const error = getBlockingQueryError(query);
  if (error) return <RequestErrorState error={error} onRetry={() => void query.refetch()} />;
  return query.isPending ? <Spin size="small" /> : content;
}

function DataObjects({ featureId }: { featureId: string }) {
  const query = useQuery({
    queryKey: featureQueryKeys.dataObjects(featureId),
    queryFn: () => featureApi.dataObjects(featureId),
    meta: { errorPresentation: 'local-initial' },
  });
  return section(query, <FeatureDataObjectTable entries={query.data ?? []} />);
}

export function FeatureUsagePanel({
  feature,
  appNumber,
  canReadDataObjects,
  editing,
  onClose,
}: Props) {
  const menuAuth = usePermissionAccess(menuAccess.prefix);
  const permissionAuth = usePermissionAccess(permissionAccess.prefix);
  const canReadMenus = menuAuth.can(menuAccess.permissions.list);
  const canReadPermissions = permissionAuth.can(permissionAccess.permissions.list);
  const navigate = useFeatureNavigation(appNumber, feature, onClose);
  const [pageNum, setPageNum] = useState(1);
  const scope = { featureId: feature.id };
  const menuQuery = useQuery({
    queryKey: menuQueryKeys.treeList(scope),
    queryFn: () => menuApi.listTree(scope),
    enabled: canReadMenus,
    meta: { errorPresentation: 'local-initial' },
  });
  const permissionForm = { ...scope, pageNum, pageSize: pagination.pageSize };
  const permissionQuery = useQuery({
    queryKey: permissionQueryKeys.list(permissionForm),
    queryFn: () => permissionApi.listPage(permissionForm),
    enabled: canReadPermissions,
    meta: { errorPresentation: 'local-initial' },
  });
  if (canReadPermissions && permissionQuery.isSuccess) {
    // 其他页签删除或调整权限归属后，末页可能消失，回退到实际最后一页。
    const lastPage = Math.max(1, Math.ceil(permissionQuery.data.total / pagination.pageSize));
    if (pageNum > lastPage) setPageNum(lastPage);
  }
  if (menuAuth.loading || permissionAuth.loading) return <Spin size="small" />;
  const published = publishedPage(feature);
  const pages = registeredPages(feature.featureKey, published);
  const items: TabsProps['items'] = [];
  const jump = (target: 'menu' | 'permission', label: string) => {
    const onClick = navigate(target);
    return (
      onClick && (
        <Button
          type="link"
          size="small"
          disabled={editing}
          onClick={onClick}
          title={editing ? '请先保存或取消功能修改' : undefined}
        >
          {label}
        </Button>
      )
    );
  };
  if (canReadMenus) {
    const menus = featureMenus(menuQuery.data ?? [], feature.featureKey, published);
    const errorCount = menus.filter((menu) => menu.issue).length;
    items.push({
      key: 'menus',
      label: menuQuery.isSuccess
        ? '关联菜单（' + menus.length + '）' + (errorCount ? ' · 异常 ' + errorCount : '')
        : '关联菜单',
      children: section(
        menuQuery,
        <>
          {jump('menu', '定位到菜单管理')}
          <Table
            rowKey="id"
            size="small"
            dataSource={menus}
            pagination={pagination}
            locale={{ emptyText: '该功能未关联菜单' }}
            columns={[
              { title: '分组', dataIndex: 'groupName', ellipsis: true },
              { title: '菜单', dataIndex: 'name', ellipsis: true },
              { title: '目标', dataIndex: 'target', ellipsis: true },
              { title: '状态', dataIndex: 'state', width: 94 },
              {
                title: '目标检查',
                width: 160,
                render: (_, menu) =>
                  menu.issue ? (
                    <Typography.Text type="danger">{menu.issue}</Typography.Text>
                  ) : (
                    '正常'
                  ),
              },
            ]}
          />
        </>,
      ),
    });
  }
  if (canReadPermissions) {
    const data = permissionQuery.data;
    items.push({
      key: 'permissions',
      label:
        data && !getBlockingQueryError(permissionQuery)
          ? '关联权限（' + data.total + '）'
          : '关联权限',
      children: section(
        permissionQuery,
        <>
          {jump('permission', '定位到权限定义')}
          <Table
            rowKey="id"
            size="small"
            dataSource={data?.records}
            locale={{ emptyText: '该功能未关联权限' }}
            pagination={{
              ...pagination,
              current: pageNum,
              total: data?.total,
              onChange: setPageNum,
            }}
            columns={[
              { title: '编码', dataIndex: 'number', ellipsis: true },
              { title: '权限名称', dataIndex: 'name', ellipsis: true },
              {
                title: '授权范围',
                width: 128,
                render: (_, row) => (row.administratorOnly ? '仅管理员' : '可分配角色'),
              },
            ]}
          />
        </>,
      ),
    });
  }
  items.push({
    key: 'pages',
    label: '注册页面（' + pages.length + '）',
    children: (
      <Table
        rowKey="componentKey"
        size="small"
        dataSource={pages}
        pagination={pagination}
        locale={{ emptyText: '该功能未注册桌面页面' }}
        columns={[
          { title: '页面', dataIndex: 'title', ellipsis: true },
          { title: '组件键', dataIndex: 'componentKey', ellipsis: true },
          { title: '类型', width: 94, render: (_, row) => pageLabels[row.pageType] },
          { title: '可作菜单入口', width: 126, render: (_, row) => (row.menuEntry ? '是' : '否') },
        ]}
      />
    ),
  });
  if (canReadDataObjects) {
    items.push({
      key: 'objects',
      label: '关联数据对象',
      children: <DataObjects featureId={feature.id} />,
    });
  }
  // 只读表单也允许翻页、重试和按授权定位。此区域不包含任何写入命令。
  return (
    <ConfigProvider componentDisabled={false}>
      <Tabs items={items} size="small" />
    </ConfigProvider>
  );
}
