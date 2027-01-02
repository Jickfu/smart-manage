import { useState } from 'react';
import { Alert, Flex, Tabs, Tag } from 'antd';
import { ResourceChanges } from '../delivery/ResourceChanges';
import { DeliveryReview, ExternalReferences } from './DeliveryReview';
import { DirectoryMenus, DirectorySelection } from './DirectoryDetails';
import { externalReferences, publicationMembers, type MemberScope } from './memberScope';
import type { Detail } from './types';

export function PublicationReview({
  appNumber,
  detail,
  scope,
  include,
  missing,
  busy,
  onInclude,
}: {
  appNumber?: string;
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
  const added = members.filter((item) => !item.previous).length;
  const kept = members.filter((item) => item.previous === item.version).length;
  const updated = members.length - added - kept;
  return (
    <Flex vertical gap="small">
      <div>
        本次交付 {members.length} 项，新增 {added} 项，换版 {updated} 项，沿用 {kept} 项。
      </div>
      {!!scope.newer.length && (
        <Alert
          showIcon
          type="warning"
          title={'未采用新流程版本 ' + scope.newer.join('、') + '，本次仍使用已选版本。'}
        />
      )}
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
                kept={(item) => item.previous === item.version && !item.review}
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
                  children: <ExternalReferences items={outside} />,
                },
              ]
            : []),
          {
            key: 'review',
            label: '未交付项与现场准备',
            children: (
              <DeliveryReview
                scope={scope}
                directory={!!directory}
                workspace={appNumber ? { appNumber, application: detail.application } : undefined}
              />
            ),
          },
        ]}
      />
    </Flex>
  );
}
