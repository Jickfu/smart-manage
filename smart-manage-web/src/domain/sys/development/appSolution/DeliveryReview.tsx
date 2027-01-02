import { useQuery } from '@tanstack/react-query';
import { Collapse, Flex, Table, Typography } from 'antd';
import { ALL } from '../appWorkspace/groups';
import { useWorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import { appSolutionKeys } from './queryKeys';
import { inventory, workspaceExclusions } from './useComposition';
import { Preparation } from '../delivery/Preparation';
import { resourceName } from '../delivery/resources';
import { externalReferences, type MemberScope, type Omission } from './memberScope';

export function ExternalReferences({ items }: { items: ReturnType<typeof externalReferences> }) {
  return (
    <Table
      size="small"
      rowKey="key"
      pagination={{ pageSize: 20, showSizeChanger: false, hideOnSinglePage: true }}
      scroll={{ x: 900 }}
      dataSource={items}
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
  );
}

function OmittedResources({ items }: { items: Omission[] }) {
  return (
    <Table
      size="small"
      rowKey={(item) => item.kind + ':' + item.key}
      pagination={{ pageSize: 20, showSizeChanger: false, hideOnSinglePage: true }}
      scroll={{ x: 820 }}
      dataSource={items}
      columns={[
        { title: '类型', width: 100, render: (_, item) => resourceName(item) },
        { title: '名称', dataIndex: 'name', width: 180, ellipsis: true },
        { title: '编码', dataIndex: 'key', width: 210, ellipsis: true },
        { title: '未交付原因', dataIndex: 'reason' },
      ]}
    />
  );
}

type ReviewProps = {
  scope: MemberScope;
  directory: boolean;
  excluded?: Omission[];
  editing?: boolean;
};

type Workspace = { appNumber: string; application: string };

export function DeliveryReview({ workspace, ...props }: ReviewProps & { workspace?: Workspace }) {
  return workspace ? (
    <SavedReview {...props} workspace={workspace} />
  ) : (
    <ReviewContents {...props} />
  );
}

/** 续发和确认发布时按当前工作台权限补列目录外资源。只作提示，不修改用户已确认的成员版本。 */
function SavedReview({ workspace, ...props }: ReviewProps & { workspace: Workspace }) {
  const access = useWorkspaceAccess(workspace.appNumber);
  const kinds = access.kinds.filter((kind) => kind !== 'SOLUTION').join(',');
  const allowed = !!kinds && !access.loading && !access.error;
  const query = useQuery({
    queryKey: [...appSolutionKeys.catalog(), 'omissions', workspace.application, ...access.scope],
    queryFn: ({ signal }) => inventory(workspace.application, ALL, kinds, signal),
    enabled: allowed,
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  // 目录中已列为选中或未交付的成员都不重复展示，含同一流程的多个版本。
  const available = new Set(
    [...props.scope.rows, ...props.scope.omitted].map((item) => item.kind + ':' + item.key),
  );
  const reviewed = allowed && query.isSuccess;
  const extra = reviewed ? workspaceExclusions(query.data, available) : [];
  let note = '仅核对方案目录，未核对工作台中的纯草稿和代码对象。';
  if (access.loading || (allowed && query.isFetching)) note = '正在核对工作台可见资源…';
  else if (reviewed) note = '另按当前工作台可见范围核对纯草稿和代码对象。';
  return (
    <Flex vertical gap="small">
      <Typography.Text type="secondary">{note}</Typography.Text>
      <ReviewContents {...props} excluded={extra} />
    </Flex>
  );
}

function ReviewContents({ scope, directory, excluded = [], editing = false }: ReviewProps) {
  const outside = editing ? externalReferences(scope) : [];
  const omitted = [...excluded, ...scope.omitted];
  const sections = [
    ...(outside.length
      ? [
          {
            key: 'outside',
            label: '包外依赖（' + outside.length + '）',
            children: <ExternalReferences items={outside} />,
          },
        ]
      : []),
    ...(omitted.length
      ? [
          {
            key: 'omitted',
            label: '未交付项（' + omitted.length + '）',
            children: <OmittedResources items={omitted} />,
          },
        ]
      : []),
    {
      key: 'prepare',
      label: '现场准备事项',
      children: <Preparation items={scope.rows} directory={directory} />,
    },
  ];
  return (
    <Flex vertical gap="small">
      <Collapse size="small" defaultActiveKey={editing ? [] : ['prepare']} items={sections} />
    </Flex>
  );
}
