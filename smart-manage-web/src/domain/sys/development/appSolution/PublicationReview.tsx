import { useState } from 'react';
import { Alert, Flex, Table, Tabs, Tag } from 'antd';
import { ResourceChanges } from '../delivery/ResourceChanges';
import { DirectoryMenus, DirectorySelection } from './DirectoryDetails';
import { externalReferences, publicationMembers, type MemberScope } from './memberScope';
import type { Detail } from './types';

export function PublicationReview({
  detail,
  scope,
  include,
  missing,
  busy,
  onInclude,
}: {
  detail: Detail;
  scope: MemberScope;
  include: boolean;
  missing: string[];
  busy: boolean;
  onInclude: (value: boolean) => void;
}) {
  const [tab, setTab] = useState('members');
  const directory = include && !detail.directory?.issue ? detail.directory : undefined;
  const members = publicationMembers(scope, detail, directory);
  const outside = externalReferences(scope, directory);
  return (
    <Flex vertical gap="small">
      {!!detail.flows?.length && (
        <Alert
          showIcon
          type="info"
          title={
            '接收方须先映射并核准流程 ' +
            detail.flows.map(({ key, version }) => key + ' · V' + version).join('、')
          }
        />
      )}
      {detail.directory && (
        <DirectorySelection
          directory={detail.directory}
          missing={missing}
          include={include}
          onChange={(next) => {
            onInclude(next);
            setTab(next ? 'directory' : 'members');
          }}
          disabled={busy}
        />
      )}
      <Tabs
        activeKey={tab}
        onChange={setTab}
        items={[
          {
            key: 'members',
            label: '成员版本（' + members.length + '）',
            children: (
              <ResourceChanges
                items={members}
                executed={false}
                columns={[
                  {
                    title: '上次交付',
                    dataIndex: 'previous',
                    width: 96,
                    render: (version) => (version ? 'V' + version : '—'),
                  },
                  {
                    title: '本次交付',
                    dataIndex: 'version',
                    width: 96,
                    render: (version) => 'V' + version,
                  },
                  {
                    title: '变化',
                    width: 80,
                    render: (_value, item) => {
                      if (!item.previous) return <Tag color="success">新增</Tag>;
                      if (item.previous === item.version) return '沿用';
                      return <Tag color="processing">换版</Tag>;
                    },
                  },
                ]}
              />
            ),
          },
          ...(directory
            ? [
                {
                  key: 'directory',
                  label: '应用与菜单（' + directory.menus.length + '）',
                  children: (
                    <DirectoryMenus
                      directory={directory}
                      members={[...detail.bills, ...detail.reports]}
                    />
                  ),
                },
              ]
            : []),
          ...(outside.length
            ? [
                {
                  key: 'external',
                  label: '包外依赖（' + outside.length + '）',
                  children: (
                    <Table
                      size="small"
                      rowKey="key"
                      pagination={false}
                      scroll={{ x: 900 }}
                      dataSource={outside}
                      columns={[
                        {
                          title: '名称',
                          dataIndex: 'name',
                          width: 148,
                          ellipsis: true,
                          render: (name) => name ?? '—',
                        },
                        { title: '编码', dataIndex: 'key', width: 210, ellipsis: true },
                        { title: '引用位置', dataIndex: 'usedBy' },
                        { title: '准备事项', dataIndex: 'preparation', width: 260 },
                      ]}
                    />
                  ),
                },
              ]
            : []),
        ]}
      />
    </Flex>
  );
}
