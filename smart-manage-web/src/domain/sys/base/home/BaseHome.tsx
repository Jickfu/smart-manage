import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import HomeCountCard from '@/domain/common/home/HomeCountCard';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { serializeListFilters } from '@/domain/common/page/list/listQuery';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import { userApi } from '../user/api';
import { userAccess } from '../user/permissions';
import { userQueryKeys } from '../user/queryKeys';
import { roleApi } from '../role/api';
import { roleAccess } from '../role/permissions';
import { roleQueryKeys } from '../role/queryKeys';
import { orgApi } from '../org/api';
import { orgAccess } from '../org/permissions';
import { orgQueryKeys } from '../org/queryKeys';
import type { OrgTreeNode } from '../org/types';

const enabledUsersForm = {
  pageNum: 1,
  pageSize: 1,
  filters: serializeListFilters([
    { field: 'enabled', type: 'boolean', operator: 'IN', values: [true] },
  ]),
};
const rolesForm = { pageNum: 1, pageSize: 1 };
function countOrganizations(nodes: OrgTreeNode[]): number {
  return nodes.reduce((total, node) => total + 1 + countOrganizations(node.children), 0);
}

export default function BaseHome({ active }: { active: boolean }) {
  const access = usePermissionAccess('sys:base');
  const canViewUsers = access.can(userAccess.permissions.list);
  const canViewOrgs = access.can(orgAccess.permissions.listPage);
  const canViewRoles = access.can(roleAccess.permissions.list);
  // 首页只选择计数，查询缓存仍为原列表数据，维护后按原查询键失效。
  const users = useHomeQuery({
    queryKey: userQueryKeys.list(enabledUsersForm),
    queryFn: () => userApi.listPage(enabledUsersForm),
    enabled: active && canViewUsers,
    select: (page) => Number(page.total),
  });
  const organizations = useHomeQuery({
    queryKey: orgQueryKeys.tree(false),
    queryFn: () => orgApi.tree(false),
    enabled: active && canViewOrgs,
    select: countOrganizations,
  });
  const roles = useHomeQuery({
    queryKey: roleQueryKeys.list(rolesForm),
    queryFn: () => roleApi.listPage(rolesForm),
    enabled: active && canViewRoles,
    select: (page) => Number(page.total),
  });
  const canView = canViewUsers || canViewOrgs || canViewRoles;
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="base" />
      {access.error && (
        <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
      )}
      {!access.error && !access.loading && !canView && <span>无查看权限</span>}
      {!access.error && canView && (
        <HomeCardGrid>
          <HomeCountCard
            title="组织与授权概览"
            items={[
              { label: '启用用户', query: users },
              { label: '未封存组织', query: organizations },
              { label: '已定义角色', query: roles },
            ]}
          />
        </HomeCardGrid>
      )}
    </div>
  );
}
