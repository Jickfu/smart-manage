import { useMemo, useState } from 'react';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import type { SchedulerCatalogNode } from './schedulerScope';
import './SchedulerScopeTree.css';

interface SchedulerScopeTreeProps {
  title: string;
  nodes?: SchedulerCatalogNode[];
  selectedKey: string;
  onSelect: (key: string) => void;
}

function revealSelectedJob(element: HTMLSpanElement | null) {
  // 以标题起点定位，避免长任务名把左树的层级箭头横向滚出视野。
  element?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
}

/** 共用领域、应用两层导航，仅执行记录目录包含任务层。 */
export function SchedulerScopeTree({
  title,
  nodes,
  selectedKey,
  onSelect,
}: SchedulerScopeTreeProps) {
  const jobKey = selectedKey.startsWith('job:') ? selectedKey : undefined;
  const { treeData, expandedKeys, appKey } = useMemo(() => {
    const domains = nodes ?? [];
    const expandedKeys = ['all', ...domains.map((domain) => domain.key)];
    let children = domains;
    let appKey: string | undefined;
    if (nodes && jobKey) {
      appKey = domains
        .flatMap((domain) => domain.children)
        .find((item) => item.children.some((job) => job.key === jobKey))?.key;
      if (!appKey) {
        // 任务被删除后仍可查询其历史，保留可见的筛选范围直到用户切换目录。
        children = [
          {
            key: jobKey,
            title: `任务 ID ${jobKey.slice(4)}（不在当前目录）`,
            children: [],
          },
          ...domains,
        ];
      }
    }
    return { treeData: [{ key: 'all', title, children }], expandedKeys, appKey };
  }, [nodes, jobKey, title]);
  // 同一任务改属后才重新展开其新路径。普通刷新和手动选择均保留用户展开状态。
  const [path, setPath] = useState({ jobKey, appKey, revision: 0 });
  // 点击上级标题只切换筛选，不能把刚定位的分支收起。手动收起仍由 ListTree 处理。
  const expandedApp = jobKey ? appKey : path.appKey;
  if (path.jobKey !== jobKey || path.appKey !== expandedApp) {
    setPath({
      jobKey,
      appKey: expandedApp,
      revision: path.jobKey === jobKey ? path.revision + 1 : path.revision,
    });
  }
  return (
    <ListTreePanel>
      <ListTree
        key={path.revision}
        virtual={false}
        showLine={false}
        blockNode
        treeData={treeData}
        selectedKeys={[selectedKey]}
        defaultExpandedKeys={expandedApp ? [...expandedKeys, expandedApp] : expandedKeys}
        titleRender={(node) =>
          node.key === jobKey ? (
            <>
              <span ref={revealSelectedJob} className="sm-scheduler-job-anchor" />
              {String(node.title)}
            </>
          ) : (
            String(node.title)
          )
        }
        onSelect={(keys) => onSelect(String(keys[0] ?? 'all'))}
      />
    </ListTreePanel>
  );
}
