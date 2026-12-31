import { useState, useMemo } from 'react';
import { Input } from 'antd';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { masterTree, ALL_NODES } from './masterTree';
import type { MasterDataNode } from './types';

export default function MasterTreePanel({
  nodes,
  selected,
  onSelect,
  footer,
}: {
  nodes: MasterDataNode[];
  selected: string;
  onSelect: (key: string) => void;
  footer: React.ReactNode;
}) {
  const [search, setSearch] = useState('');
  const tree = useMemo(() => masterTree(nodes, search), [nodes, search]);
  return (
    <ListTreePanel
      header={
        <Input
          allowClear
          value={search}
          placeholder="搜索树节点编码或名称"
          onChange={(event) => setSearch(event.target.value)}
        />
      }
      footer={footer}
    >
      <ListTree
        blockNode
        defaultExpandAll
        searchKeyword={search}
        treeData={tree}
        selectedKeys={[selected]}
        onSelect={(keys) => onSelect(String(keys[0] ?? ALL_NODES))}
      />
    </ListTreePanel>
  );
}
