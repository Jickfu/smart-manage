import { useMemo, useState } from 'react';
import { Button, Input, Spin, Table, Tree } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getCurrentOrganizations, switchCurrentUserOrganization } from '@/api/user';
import type { CurrentOrganizationVO } from '@/api/user';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import ListTableShell from '@/domain/common/page/list/ListTableShell';
import { userQueryKeys } from '@/domain/sys/base/user/queryKeys';
import { useWorkbenchStore } from '@/stores/workbench';

interface OrganizationTreeNode {
  key: string;
  title: string;
  children: OrganizationTreeNode[];
}

const emptyOrganizations: CurrentOrganizationVO[] = [];

function buildOrganizationTree(organizations: CurrentOrganizationVO[]) {
  const roots: OrganizationTreeNode[] = [];
  for (const organization of organizations) {
    const names = organization.namePath.split('/');
    let siblings = roots;
    let path = '';
    // 同名组织可以共存，任职只返回本人的组织和路径，按唯一编码逐层拼树。
    for (const [index, number] of organization.numberPath.split('/').entries()) {
      path = path ? `${path}/${number}` : number;
      let node = siblings.find((item) => item.key === path);
      if (!node) {
        node = { key: path, title: `${names[index]}（${number}）`, children: [] };
        siblings.push(node);
      }
      siblings = node.children;
    }
  }
  return roots;
}

interface OrganizationSwitchModalProps {
  userId: string;
  currentOrgId?: string;
  onClose: () => void;
}

export default function OrganizationSwitchModal({
  userId,
  currentOrgId,
  onClose,
}: OrganizationSwitchModalProps) {
  const feedback = useOperationFeedback();
  const [selectedPath, setSelectedPath] = useState<string>();
  const [keyword, setKeyword] = useState('');
  const [saving, setSaving] = useState(false);
  // 初次打开跟随服务端当前组织，改变范围后保留明确的空选择。
  const [selection, setSelection] = useState<string | null>();
  const query = useQuery({
    queryKey: userQueryKeys.currentOrganizations(userId),
    queryFn: ({ signal }) => getCurrentOrganizations(signal),
    gcTime: 0,
    refetchOnMount: 'always',
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    retry: false,
    meta: { errorPresentation: 'local' },
  });
  const organizations =
    query.isSuccess && query.isFetchedAfterMount ? query.data : emptyOrganizations;
  const tree = useMemo(() => buildOrganizationTree(organizations), [organizations]);
  const visible = useMemo(() => {
    const normalized = keyword.trim().toLowerCase();
    return organizations.filter(
      (item) =>
        (!selectedPath ||
          item.numberPath === selectedPath ||
          item.numberPath.startsWith(`${selectedPath}/`)) &&
        (!normalized ||
          item.number.toLowerCase().includes(normalized) ||
          item.namePath.toLowerCase().includes(normalized)),
    );
  }, [keyword, selectedPath, organizations]);

  const selected = visible.find((item) =>
    selection === undefined ? item.current : item.id === selection,
  );
  const switchOrganization = async (target = selected) => {
    if (saving || !target) return;
    if (target.current && target.id === currentOrgId) {
      onClose();
      return;
    }
    setSaving(true);
    try {
      if (!(await useWorkbenchStore.getState().checkAllDirty())) {
        setSaving(false);
        return;
      }
      await switchCurrentUserOrganization(target.id);
      // 组织上下文影响应用、菜单和权限，切换成功后按新组织重新加载。
      window.location.reload();
    } catch (error) {
      feedback.fromError(error, '切换组织失败');
      setSaving(false);
    }
  };

  return (
    <AppModal
      title="切换组织"
      open
      className="sm-organization-modal"
      bodyMode="fixed"
      width={900}
      headerExtra={
        <Input.Search
          variant="underlined"
          className="sm-organization-search"
          placeholder="搜索组织"
          value={keyword}
          disabled={saving}
          onChange={(event) => {
            setKeyword(event.target.value);
            setSelection(null);
          }}
        />
      }
      closeDisabled={saving}
      onCancel={onClose}
      footer={
        <>
          <Button disabled={saving} onClick={onClose}>
            取消
          </Button>
          <Button
            type="primary"
            loading={saving}
            disabled={!selected}
            onClick={() => void switchOrganization()}
          >
            确定
          </Button>
        </>
      }
    >
      {query.isError && (
        <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
      )}
      {!query.isError && (query.isPending || !query.isFetchedAfterMount) && <Spin />}
      {query.isSuccess && query.isFetchedAfterMount && (
        <ListTableShell
          total={visible.length}
          selectedCount={selected ? 1 : 0}
          showPagination={false}
          treePanel={
            <div className="sm-organization-tree">
              <Tree
                treeData={tree}
                defaultExpandAll
                blockNode
                disabled={saving}
                selectedKeys={selectedPath ? [selectedPath] : []}
                onSelect={(keys) => {
                  setSelectedPath(keys[0] ? String(keys[0]) : undefined);
                  setSelection(null);
                }}
              />
            </div>
          }
          table={
            <Table
              className="sm-list-table sm-organization-table"
              size="small"
              rowKey="id"
              pagination={false}
              dataSource={visible}
              rowSelection={{
                type: 'radio',
                selectedRowKeys: selected ? [selected.id] : [],
                getCheckboxProps: () => ({ disabled: saving }),
                onChange: (keys) => setSelection(keys[0] ? String(keys[0]) : null),
              }}
              columns={[
                { ellipsis: true, title: '组织编码', dataIndex: 'number', width: 120 },
                { ellipsis: true, title: '组织名称', dataIndex: 'name', width: 140 },
                { ellipsis: true, title: '组织长名称', dataIndex: 'namePath' },
                {
                  ellipsis: true,
                  title: '岗位',
                  dataIndex: 'position',
                  width: 120,
                  render: (value) => value || '-',
                },
              ]}
              onRow={(record) => ({
                onClick: () => {
                  if (!saving) setSelection(record.id);
                },
                onDoubleClick: () => void switchOrganization(record),
              })}
              sticky
              tableLayout="fixed"
              scroll={{ x: 'max-content', y: 1 }}
            />
          }
        />
      )}
    </AppModal>
  );
}
