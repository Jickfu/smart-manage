import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Flex, Input, Select, Table, Typography } from 'antd';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { openUserRoleAssignment } from '../user/openUserRoleAssignment';
import { userAccess } from '../user/permissions';
import {
  authorizationQuery,
  sourceLabel,
  type MemberSource,
  type RoleMember,
} from './authorizationQuery';
import AuthorizationQueryModal from './AuthorizationQueryModal';

interface Props {
  roleId: string;
  appNumber: string;
  onClose: () => void;
}
function status(row: RoleMember) {
  if (!row.enabled) return '账号禁用';
  if (row.archived) return '组织封存';
  if (!row.orgEnabled) return '组织停用';
  return row.administrator ? '管理员独立授权' : '生效';
}
export default function RoleMembersModal({ roleId, appNumber, onClose }: Props) {
  const { can } = usePermissionAccess(userAccess.prefix);
  const [keyword, setKeyword] = useState('');
  const [source, setSource] = useState<MemberSource>();
  const [pageNum, setPageNum] = useState(1);
  const form = { roleId, keyword, source, pageNum, pageSize: 10 };
  const query = useQuery({
    queryKey: ['authorization-query', 'members', form],
    queryFn: () => authorizationQuery.members(form),
    meta: { errorPresentation: 'local-initial' },
    gcTime: 0,
  });
  const result = query.data;
  return (
    <AuthorizationQueryModal
      title={result ? '角色成员 · ' + result.name : '角色成员'}
      query={query}
      onClose={onClose}
    >
      <Flex vertical gap="middle">
        <Flex align="center" gap="small" wrap>
          <Typography.Text>
            手工分配 {result?.manualCount} 人
            {result?.defaultRole && '，默认继承 ' + result.inheritedCount + ' 人（可能重叠）'}
          </Typography.Text>
          <Select
            className="sm-authorization-member-source"
            aria-label="成员来源"
            value={source ?? 'ALL'}
            options={[
              { label: '全部来源', value: 'ALL' },
              { label: '手工分配', value: 'MANUAL' },
              { label: '默认继承', value: 'INHERITED' },
            ]}
            onChange={(value) => {
              setSource(value === 'ALL' ? undefined : (value as MemberSource));
              setPageNum(1);
            }}
          />
          <Input.Search
            className="sm-authorization-member-search"
            defaultValue={keyword}
            placeholder="搜索姓名、用户名或组织"
            allowClear
            onSearch={(value) => {
              setKeyword(value.trim());
              setPageNum(1);
            }}
          />
        </Flex>
        <Table<RoleMember>
          size="small"
          rowKey={(row) => row.userId + '-' + row.orgId}
          dataSource={result?.page.records}
          pagination={{
            current: pageNum,
            total: result?.page.total,
            pageSize: 10,
            showSizeChanger: false,
            onChange: setPageNum,
            showTotal: (total) => '共 ' + total + ' 条任职',
          }}
          columns={[
            { title: '姓名', dataIndex: 'name', ellipsis: true, width: 108 },
            { title: '用户名', dataIndex: 'username', ellipsis: true, width: 124 },
            { title: '任职组织', dataIndex: 'orgName', ellipsis: true },
            { title: '角色来源', ellipsis: true, width: 168, render: (_, row) => sourceLabel(row) },
            { title: '状态', ellipsis: true, width: 126, render: (_, row) => status(row) },
            ...(can(userAccess.permissions.assignRoles)
              ? [
                  {
                    title: '操作',
                    width: 96,
                    render: (_: unknown, row: RoleMember) => (
                      <Button
                        type="link"
                        size="small"
                        onClick={() => {
                          openUserRoleAssignment(appNumber, row.userId, row.orgId);
                          onClose();
                        }}
                      >
                        分配角色
                      </Button>
                    ),
                  },
                ]
              : []),
          ]}
        />
      </Flex>
    </AuthorizationQueryModal>
  );
}
