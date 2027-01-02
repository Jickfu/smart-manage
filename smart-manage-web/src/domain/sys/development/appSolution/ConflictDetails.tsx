import { Button, Table } from 'antd';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { billApplication } from './members';
import { canInspect } from './conflictAccess';
import { useWorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import { resolveResource } from '../delivery/resolveResource';
import { resourceName } from '../delivery/resources';
import type { SolutionConflict } from './types';

export type Repair = {
  item: SolutionConflict;
  id?: string;
};

export type ConflictControls = {
  appNumber: string;
  onRepair: (repair: Repair) => void;
};

const actions = {
  DRAFT: '先备份已存草稿。恢复正式版后另行保存，再重新预检。要保留修改请交来源方合并续发。',
  OWNERSHIP: '请核对已有资源的归属。禁止接管同码资源。',
  BASELINE: '核对本地正式版与上次安装记录。恢复草稿不能修正正式基线。',
  RESOURCE: '核对资源定义、依赖及本地环境，处理后重新预检。',
  PUBLICATION: '按发布要求核对结构、数据和依赖，处理后重新预检。',
  NUMBERING: '核对对象编号方式并绑定目标环境的编号规则。',
  DEPENDENCY: '核对包外资源和来源版本。需要随包更新时请联系来源方重新发布。',
};

/** 只用预检返回的业务键重新定位。冲突摘要不提供设计器数据或保存权限。 */
export function ConflictDetails({
  application,
  items,
  controls,
}: {
  application: string;
  items: SolutionConflict[];
  controls: ConflictControls;
}) {
  const access = useWorkspaceAccess(controls.appNumber);
  const locate = useCommandMutation({
    gcTime: 0,
    mutationFn: async (item: SolutionConflict) =>
      item.kind === 'PRINT' || item.kind === 'HOME'
        ? undefined
        : resolveResource(
            item.kind === 'REPORT' ? billApplication(item.key) : application,
            item.kind,
            item.key,
            item.localVersion ?? undefined,
          ),
  });
  function inspect(item: SolutionConflict) {
    locate.mutate(item, {
      onSuccess: (row) => {
        if (!canInspect(access, item)) return;
        if (row && (!access.detail(row) || row.status === 'CODE')) return;
        if (row && row.kind !== 'REPORT') access.navigation.open(row);
        else controls.onRepair({ item, id: row?.resourceId });
      },
    });
  }
  return (
    <Table<SolutionConflict>
      size="small"
      pagination={false}
      rowKey={(item) => [item.kind, item.key, item.code, item.reason].join('/')}
      scroll={{ x: 895, y: 252 }}
      dataSource={items}
      columns={[
        { title: '类型', width: 92, render: (_value, item) => resourceName(item) },
        { title: '资源编码', width: 170, dataIndex: 'key' },
        {
          title: '来源版本',
          width: 88,
          render: (_value, item) => (item.sourceVersion ? 'V' + item.sourceVersion : '—'),
        },
        {
          title: '本地版本',
          width: 88,
          render: (_value, item) => (item.localVersion ? 'V' + item.localVersion : '—'),
        },
        {
          title: '阻断原因与处理建议',
          render: (_value, item) => (
            <>
              <div>{item.reason}</div>
              <div>{actions[item.code]}</div>
            </>
          ),
        },
        {
          title: '操作',
          width: 100,
          render: (_value, item) =>
            canInspect(access, item) ? (
              <Button
                type="link"
                size="small"
                disabled={locate.isPending}
                onClick={() => inspect(item)}
              >
                {item.code === 'DRAFT' ? '核对草稿' : '查看资源'}
              </Button>
            ) : (
              '—'
            ),
        },
      ]}
    />
  );
}
