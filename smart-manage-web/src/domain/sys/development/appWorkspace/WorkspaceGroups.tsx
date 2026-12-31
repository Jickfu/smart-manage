import { Button, Flex, Input } from 'antd';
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
                  <Button
                    type="link"
                    size="small"
                    aria-label="新增分组"
                    onClick={() => edit({ type: 'add', parentId: current?.id })}
                  >
                    新增
                  </Button>

                  <Button
                    type="link"
                    size="small"
                    aria-label="修改分组"
                    disabled={!current}
                    onClick={() => current && edit({ type: 'edit', group: current })}
                  >
                    修改
                  </Button>
                </>
              )}
              {access.deleteGroup && (
                <Button
                  type="link"
                  size="small"
                  danger
                  aria-label="删除分组"
                  disabled={!current}
                  onClick={deleteGroup}
                >
                  删除
                </Button>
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
