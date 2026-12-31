import { useMemo, useState } from 'react';
import { Alert, Flex, Input, Select, Table, Tabs, Typography } from 'antd';
import { assignmentOptions, useEffectivePermissions } from './useEffectivePermissions';
import AuthorizationQueryModal from '../role/AuthorizationQueryModal';
import { dataScopeActionLabel } from '../role/dataScopeLabels';
import { describeScopes, sourceLabel, type UserPermissions } from '../role/authorizationQuery';

interface Props {
  userId: string;
  orgId?: string;
  onClose: () => void;
}

export default function UserEffectivePermissionModal({
  userId,
  orgId: initialOrgId,
  onClose,
}: Props) {
  const [orgId, setOrgId] = useState(initialOrgId);
  const query = useEffectivePermissions(userId, orgId);
  const user = query.data;
  const current = user?.assignments.find((item) => item.orgId === user.orgId);
  return (
    <AuthorizationQueryModal
      title={user ? '有效权限 · ' + user.name : '有效权限'}
      onClose={onClose}
      query={query}
    >
      {user && (
        <Flex vertical gap="middle">
          {!!user.assignments.length && (
            <Flex gap="small" align="center">
              <Typography.Text>任职组织</Typography.Text>
              <Select
                aria-label="任职组织"
                className="sm-authorization-org"
                value={user.orgId}
                onChange={setOrgId}
                options={assignmentOptions(user)}
              />
            </Flex>
          )}
          {!user.enabled ? (
            <Alert type="warning" showIcon title="账号已禁用，授权暂不生效" />
          ) : !current ? (
            <Alert type="info" showIcon title="没有任职，不继承角色和组织数据范围" />
          ) : !current.enabled || current.archived ? (
            <Alert type="warning" showIcon title="该组织已停用或封存，保留的手工角色暂不生效" />
          ) : user.administrator ? (
            <Alert type="info" showIcon title="内置管理员通过独立身份拥有全部功能权限与数据范围" />
          ) : null}
          {current && !user.administrator && <PermissionTables key={current.orgId} user={user} />}
        </Flex>
      )}
    </AuthorizationQueryModal>
  );
}

function PermissionTables({ user }: { user: UserPermissions }) {
  const [keyword, setKeyword] = useState('');
  const scopeRecords = useMemo(() => describeScopes(user), [user]);
  const filtered = user.permissions.filter((permission) =>
    [
      permission.appName,
      permission.featureName,
      permission.name,
      permission.number,
      permission.roleNames,
    ].some((value) => value?.toLowerCase().includes(keyword.trim().toLowerCase())),
  );
  const pagination = { hideOnSinglePage: true, pageSize: 9, showSizeChanger: false };
  return (
    <Tabs
      items={[
        {
          key: 'permissions',
          label: '功能权限（' + user.permissions.length + '）',
          children: (
            <Flex vertical gap="small">
              <Input.Search
                placeholder="搜索权限、编码、应用、功能或角色"
                allowClear
                onSearch={setKeyword}
                className="sm-authorization-permission-search"
              />
              <Table
                size="small"
                rowKey="id"
                dataSource={filtered}
                pagination={pagination}
                columns={[
                  { title: '应用', dataIndex: 'appName', width: 115, ellipsis: true },
                  {
                    title: '功能',
                    dataIndex: 'featureName',
                    width: 125,
                    ellipsis: true,
                    render: (value) => value ?? '应用级权限',
                  },
                  { title: '权限', dataIndex: 'name', ellipsis: true },
                  { title: '权限编码', dataIndex: 'number', ellipsis: true },
                  { title: '来源角色', dataIndex: 'roleNames', ellipsis: true },
                ]}
              />
            </Flex>
          ),
        },
        {
          key: 'roles',
          label: '角色来源（' + user.roles.length + '）',
          children: (
            <Table
              size="small"
              rowKey="id"
              dataSource={user.roles}
              pagination={pagination}
              columns={[
                { title: '角色编码', dataIndex: 'number', ellipsis: true },
                { title: '角色名称', dataIndex: 'name', ellipsis: true },
                { title: '来源', ellipsis: true, render: (_, row) => sourceLabel(row) },
                {
                  title: '状态',
                  width: 130,
                  render: (_, row) => (row.effective ? '生效' : '暂不生效'),
                },
              ]}
            />
          ),
        },
        {
          key: 'scopes',
          label: '数据范围',
          children: (
            <Flex vertical gap="small">
              <Typography.Text type="secondary">
                同一资源和操作取各角色范围的并集。还需具备对应功能权限。未启用资源及已取消范围控制的操作仅保留原配置。
              </Typography.Text>
              <Table
                size="small"
                rowKey="key"
                dataSource={scopeRecords}
                pagination={pagination}
                scroll={{ x: 940 }}
                columns={[
                  { title: '资源名称', dataIndex: 'resource', ellipsis: true },
                  { title: '资源编码', dataIndex: 'resourceType', ellipsis: true, width: 210 },
                  {
                    title: '操作',
                    dataIndex: 'action',
                    ellipsis: true,
                    width: 100,
                    render: dataScopeActionLabel,
                  },
                  { title: '角色', dataIndex: 'role', ellipsis: true },
                  { title: '规则来源', dataIndex: 'source', ellipsis: true, width: 110 },
                  { title: '范围', dataIndex: 'scope', ellipsis: true },
                  {
                    title: '状态',
                    width: 96,
                    render: (_, row) => (row.inactive ? '暂不生效' : '可用'),
                  },
                ]}
              />
            </Flex>
          ),
        },
      ]}
    />
  );
}
