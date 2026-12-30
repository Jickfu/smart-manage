import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import EditOutlined from '@ant-design/icons/EditOutlined';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import { Button, Flex, Input, Tooltip } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { appWorkspaceApi } from './api';
import { ALL, groupTree, UNGROUPED } from './groups';
import type { GroupOperation } from './GroupDialog';
import type { WorkspaceGroup } from './types';
import type { WorkspaceAccess } from './useWorkspaceAccess';

interface WorkspaceGroupsProps {
  application: string;
  groups: WorkspaceGroup[];
  search: { value: string; onChange: (value: string) => void };
  selected: string;
  access: WorkspaceAccess;
  select: (key: string) => void;
  edit: (command: GroupOperation) => void;
  deleted: (key: string) => Promise<void>;
}

export default function WorkspaceGroups({
  application,
  groups,
  search,
  selected,
  access,
  select,
  edit,
  deleted,
}: WorkspaceGroupsProps) {
  const keyword = search.value;
  const current = groups.find((group) => group.id === selected);
  const confirm = useOperationConfirm();
  const remove = useCommandMutation({
    mutationFn: appWorkspaceApi.deleteGroup,
    successMessage: '删除成功',
    onSuccess: () => deleted(current?.parentId ?? ALL),
  });
  function deleteGroup() {
    if (!current) return;
    void confirm({
      type: 'delete',
      title: '删除分组',
      description: '确定删除分组“' + current.name + '”吗？',
      onConfirm: () =>
        remove.mutateAsync({ application, id: current.id, version: current.version }),
    });
  }
  return (
    <ListTreePanel
      header={
        <Flex vertical gap={6}>
          <Flex justify="space-between" align="center">
            <span>功能分组</span>
            <Flex>
              {access.saveGroup && (
                <>
                  <Tooltip title="新增分组">
                    <Button
                      type="text"
                      size="small"
                      aria-label="新增分组"
                      icon={<PlusOutlined />}
                      onClick={() => edit({ type: 'add', parentId: current?.id })}
                    />
                  </Tooltip>
                  <Tooltip title="修改分组">
                    <Button
                      type="text"
                      size="small"
                      aria-label="修改分组"
                      icon={<EditOutlined />}
                      disabled={!current}
                      onClick={() => current && edit({ type: 'edit', group: current })}
                    />
                  </Tooltip>
                </>
              )}
              {access.deleteGroup && (
                <Tooltip title="删除分组">
                  <Button
                    type="text"
                    size="small"
                    danger
                    aria-label="删除分组"
                    icon={<DeleteOutlined />}
                    disabled={!current}
                    onClick={deleteGroup}
                  />
                </Tooltip>
              )}
            </Flex>
          </Flex>
          <Input
            value={keyword}
            onChange={(event) => search.onChange(event.target.value)}
            allowClear
            placeholder="搜索分组编码或名称"
          />
        </Flex>
      }
    >
      <ListTree
        blockNode
        virtual={false}
        defaultExpandAll
        searchKeyword={keyword}
        selectedKeys={[selected]}
        onSelect={(keys) => select(String(keys[0]))}
        treeData={[
          { key: ALL, title: '全部' },
          { key: UNGROUPED, title: '未分组' },
          ...groupTree(groups, keyword),
        ]}
      />
    </ListTreePanel>
  );
}
