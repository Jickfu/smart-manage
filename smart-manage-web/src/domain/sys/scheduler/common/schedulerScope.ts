export interface SchedulerCatalogNode {
  key: string;
  title: string;
  children: SchedulerCatalogNode[];
}

export interface SchedulerScope {
  domainId?: string;
  appId?: string;
}

export interface ExecutionScope extends SchedulerScope {
  jobId?: string;
}

/** 节点携带当前领域和应用身份；执行列表选中应用时以应用 ID 为筛选依据。 */
export function parseSchedulerScope(key: string): SchedulerScope {
  const [type, domainId, appId] = key.split(':');
  if (type === 'domain' && domainId) return { domainId };
  if (type === 'app' && domainId && appId) return { domainId, appId };
  return {};
}

/** 应用改属后沿用已选应用 ID，树的高亮和列表查询一起切换到新领域。目录未就绪时不放宽筛选。 */
export function resolveSchedulerScopeKey(key: string, domains?: SchedulerCatalogNode[]): string {
  if (!key.startsWith('app:') || !domains) return key;
  const { appId } = parseSchedulerScope(key);
  if (!appId) return key;
  for (const domain of domains) {
    const current = domain.children.find((app) => app.key.endsWith(`:${appId}`));
    if (current) return current.key;
  }
  return key;
}

/** 任务可能更换所属应用，精确查历史只传任务 ID，不叠加当前归属。 */
export function parseExecutionScope(key: string): ExecutionScope {
  if (key.startsWith('job:')) return { jobId: key.slice(4) };
  return parseSchedulerScope(key);
}
