import { useState } from 'react';
import { Button, Descriptions, Empty, Flex, Segmented, Table } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import AppSidebar from '@/domain/common/component/AppSidebar';
import type { MenuVO } from '@/types/api';
import { menuDifferences, peers, visibleMenus, type MenuItem } from './menuCompilation';

function previewTree(items: MenuItem[]): MenuVO {
  const visible = visibleMenus(items);
  function node(row: MenuItem): MenuVO {
    return {
      ...row.menu,
      id: row.menu.number,
      icon: row.menu.icon ?? '',
      routes: row.menu.level === 0 ? peers(visible, row.menu.number).map(node) : [],
    };
  }
  return { id: 'root', name: '预览', icon: '', level: 0, routes: peers(visible).map(node) };
}

/** 管理员预览只渲染导航，点击显示目标信息，不执行页面脚本，也不加载外部链接。 */
export default function WorkspaceMenuPreview({
  items,
  live,
  close,
}: {
  items: MenuItem[];
  live: MenuItem[];
  close: () => void;
}) {
  const [view, setView] = useState('draft');
  const [selected, setSelected] = useState<MenuVO>();
  const tree = view === 'changes' ? undefined : previewTree(view === 'draft' ? items : live);
  return (
    <AppModal
      open
      title="菜单预览"
      width={740}
      bodyMode="fixed"
      onCancel={close}
      footer={<Button onClick={close}>关闭</Button>}
    >
      <Flex vertical gap={12} className="sm-app-modal-content">
        <Segmented
          value={view}
          onChange={(value) => {
            setView(value);
            setSelected(undefined);
          }}
          options={[
            { value: 'draft', label: '当前编排' },
            { value: 'live', label: '已应用菜单' },
            { value: 'changes', label: '变更明细' },
          ]}
        />
        {view === 'changes' ? (
          <Table
            rowKey="number"
            size="small"
            dataSource={menuDifferences(live, items)}
            pagination={false}
            scroll={{ x: 672 }}
            locale={{ emptyText: '与已应用菜单一致' }}
            columns={[
              { title: '编码', dataIndex: 'number', width: 180, ellipsis: true },
              { title: '名称', dataIndex: 'name', width: 150, ellipsis: true },
              { title: '变更', dataIndex: 'summary', ellipsis: true },
            ]}
          />
        ) : !tree?.routes?.length ? (
          <Empty description="暂无可预览的菜单，请检查页面及所属分组是否启用" />
        ) : (
          <Flex className="sm-navigation-preview" gap={16}>
            <AppSidebar menuTree={tree} loading={false} onItemClick={setSelected} />
            <Flex vertical gap={12} flex={1}>
              <span>管理员视图，业务用户按页面及上级权限显示。</span>
              {selected ? (
                <Descriptions
                  size="small"
                  column={1}
                  items={[
                    { key: 'number', label: '编码', children: selected.number },
                    { key: 'name', label: '名称', children: selected.name },
                    {
                      key: 'target',
                      label: '目标',
                      children: selected.component ?? selected.externalUrl ?? '—',
                    },
                    {
                      key: 'openMode',
                      label: '打开方式',
                      children:
                        selected.externalOpenMode === 'NEW_TAB'
                          ? '新标签页'
                          : selected.externalOpenMode === 'IFRAME'
                            ? '内嵌页'
                            : '工作台页面',
                    },
                  ]}
                />
              ) : (
                <Empty description="选择页面查看目标，不执行实际跳转" />
              )}
            </Flex>
          </Flex>
        )}
      </Flex>
    </AppModal>
  );
}
