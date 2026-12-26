import { useQuery } from '@tanstack/react-query';
import { Flex, Table, Tabs, Tag, Typography } from 'antd';
import { authorizationQuery } from '../role/authorizationQuery';
import AuthorizationQueryModal from '../role/AuthorizationQueryModal';

interface Props {
  open: boolean;
  permissionId: string | null;
  onClose: () => void;
}

export default function PermissionUsageModal({ open, permissionId, onClose }: Props) {
  if (!open || !permissionId) return null;
  return <Usage key={permissionId} id={permissionId} onClose={onClose} />;
}
function Usage({ id, onClose }: { id: string; onClose: () => void }) {
  const query = useQuery({
    queryKey: ['authorization-query', 'usage', id],
    queryFn: () => authorizationQuery.usage(id),
    meta: { errorPresentation: 'local-initial' },
    gcTime: 0,
  });
  const result = query.data;
  return (
    <AuthorizationQueryModal
      title={result ? '权限引用 · ' + result.name : '权限引用'}
      query={query}
      onClose={onClose}
    >
      {result && (
        <>
          <Flex gap="middle" align="center" wrap>
            <Typography.Text>
              {result.appName} / {result.featureName ?? '应用级权限'}
            </Typography.Text>
            <Typography.Text type="secondary" copyable>
              {result.number}
            </Typography.Text>
            {result.administratorOnly && <Tag color="gold">仅内置管理员，角色授权不生效</Tag>}
          </Flex>
          <Tabs
            items={[
              {
                key: 'roles',
                label: '引用角色（' + result.roles.length + '）',
                children: (
                  <Table
                    rowKey="id"
                    size="small"
                    dataSource={result.roles}
                    pagination={{ hideOnSinglePage: true, pageSize: 10, showSizeChanger: false }}
                    columns={[
                      { title: '角色编码', dataIndex: 'number', ellipsis: true },
                      { title: '角色名称', dataIndex: 'name', ellipsis: true },
                    ]}
                  />
                ),
              },
              {
                key: 'menus',
                label: '引用菜单（' + result.menus.length + '）',
                children: (
                  <Table
                    rowKey="number"
                    size="small"
                    dataSource={result.menus}
                    pagination={{ hideOnSinglePage: true, pageSize: 10, showSizeChanger: false }}
                    columns={[
                      { title: '菜单编码', dataIndex: 'number', ellipsis: true },
                      { title: '菜单名称', dataIndex: 'name', ellipsis: true },
                      {
                        title: '状态',
                        width: 100,
                        render: (_, row) => (row.enabled ? '启用' : '停用'),
                      },
                    ]}
                  />
                ),
              },
            ]}
          />
        </>
      )}
    </AuthorizationQueryModal>
  );
}
