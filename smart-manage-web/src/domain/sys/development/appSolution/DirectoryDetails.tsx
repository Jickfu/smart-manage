import { Alert, Checkbox, Flex, Table, Tag } from 'antd';
import type { Directory, DirectoryPlan } from './types';

/** 只展示发布时冻结的目录。当前环境的角色授权、个人设置和外链不属于制品。 */
export function DirectorySelection({
  directory,
  members,
  missing,
  include,
  disabled,
  onChange,
}: {
  directory: Directory;
  members: string[];
  missing: string[];
  include: boolean;
  disabled: boolean;
  onChange: (value: boolean) => void;
}) {
  if (directory.issue) {
    return <Alert showIcon type={directory.owned ? 'error' : 'info'} title={directory.issue} />;
  }
  return (
    <Flex vertical gap="small">
      <Checkbox
        checked={include}
        disabled={disabled || directory.owned}
        onChange={(event) => onChange(event.target.checked)}
      >
        携带应用与菜单（{directory.name}）
      </Checkbox>
      {include && (
        <>
          <Alert
            type="info"
            showIcon
            title="每个应用仅一份方案可管理目录，发布后须保留目录"
            description="携带已应用的设计单据、基础资料和报表入口及其分组。代码页面、外链及角色授权留在现场。标记包外的对象必须先安装。"
          />
          {!!directory.homeVersion && (
            <Alert
              showIcon
              type={missing.length ? 'warning' : 'info'}
              title={'应用首页 V' + directory.homeVersion + ' 随目录交付'}
              description={
                missing.length
                  ? '请先在方案成员中加入首页引用的报表并保存：' + missing.join('、')
                  : directory.homeReports?.join('、') || '首页未配置卡片'
              }
            />
          )}
          <Table
            size="small"
            rowKey="number"
            pagination={{ pageSize: 30, showSizeChanger: false, hideOnSinglePage: true }}
            scroll={{ x: 775 }}
            dataSource={directory.menus}
            columns={[
              { title: '菜单名称', dataIndex: 'name', ellipsis: true },
              { title: '编码', dataIndex: 'number', width: 140, ellipsis: true },
              {
                title: '上级编码',
                dataIndex: 'parent',
                width: 126,
                ellipsis: true,
                render: (parent) => parent || '根级',
              },
              { title: '入口权限', dataIndex: 'permission', width: 236, ellipsis: true },
              {
                title: '范围',
                dataIndex: 'objectKey',
                width: 75,
                ellipsis: true,
                render: (key) =>
                  !key ? '分组' : members.includes(key) ? '包内' : <Tag color="gold">包外</Tag>,
              },
              {
                title: '启用',
                dataIndex: 'enabled',
                width: 54,
                ellipsis: true,
                render: (enabled) => (enabled ? '是' : '否'),
              },
            ]}
          />
        </>
      )}
    </Flex>
  );
}

export function DirectoryChanges({ plan }: { plan: DirectoryPlan }) {
  return (
    <Flex vertical gap="small">
      <Alert
        type="info"
        showIcon
        title={
          plan.create
            ? plan.activate
              ? '新建应用，正式安装时一并上线和切换审批'
              : '新建应用，安装后仍需在应用开发中上线'
            : '升级保留目标环境的本地设置和角色授权'
        }
        description="上次来源与上次落地分别记录原始内容和实际安装结果。若双方都移动同一入口且位置不同，须先处理归属冲突。"
      />
      <Table
        size="small"
        rowKey={(row) => JSON.stringify([row.number, row.property])}
        pagination={{ pageSize: 30, showSizeChanger: false, hideOnSinglePage: true }}
        scroll={{ x: 1160 }}
        dataSource={plan.changes}
        locale={{ emptyText: '应用与菜单没有变化' }}
        columns={[
          { title: '名称', dataIndex: 'name', width: 135, fixed: 'start', ellipsis: true },
          { title: '编码', dataIndex: 'number', width: 130, fixed: 'start', ellipsis: true },
          { title: '属性', dataIndex: 'property', width: 95, ellipsis: true },
          { title: '上次来源', dataIndex: 'source', width: 132, ellipsis: true },
          { title: '上次落地', dataIndex: 'baseline', width: 132, ellipsis: true },
          { title: '目标现状', dataIndex: 'current', width: 132, ellipsis: true },
          { title: '来源候选', dataIndex: 'incoming', width: 132, ellipsis: true },
          { title: '计划写入', dataIndex: 'result', ellipsis: true },
          {
            title: '处理',
            dataIndex: 'decision',
            fixed: 'end',
            width: 96,
            ellipsis: true,
            render: (decision) => (
              <Tag
                color={decision === '归属冲突' ? 'red' : decision === '保留现场' ? 'gold' : 'blue'}
              >
                {decision}
              </Tag>
            ),
          },
        ]}
      />
    </Flex>
  );
}
