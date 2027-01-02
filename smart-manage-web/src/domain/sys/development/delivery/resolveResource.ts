import { billConversionApi } from '../billConversion/api';
import { appWorkspaceApi } from '../appWorkspace/api';
import type { WorkspaceResource } from '../appWorkspace/types';

/** 关键词只是缩小候选范围。资源按应用、类型和完整业务键复核，禁止按同名或上次行号定位。 */
export async function resolveResource(
  application: string,
  kind: 'RULE' | 'BILL' | 'REPORT' | 'FLOW',
  key: string,
  version?: number,
  signal?: AbortSignal,
): Promise<WorkspaceResource> {
  signal?.throwIfAborted();
  const local = await locate(application, kind, key, version, signal);
  if (local) return local;
  // 工作台按源单所属应用收录规则。方案里可能只含设计目标，代码源单来自另一个应用。
  if (kind === 'RULE') {
    const pageSize = 100;
    for (let pageNum = 1; ; pageNum++) {
      const page = await billConversionApi.listPage({ keyword: key, pageNum, pageSize });
      signal?.throwIfAborted();
      const rule = page.records.find((row) => row.number === key);
      if (rule) {
        const source = rule.sourceKey.split('.').slice(0, 2).join('.');
        if (source !== application) {
          const row = await locate(source, kind, key, version, signal);
          if (row?.resourceId === rule.id) return row;
        }
        break;
      }
      if (!page.records.length || pageSize * pageNum >= page.total) break;
    }
  }
  throw new Error('资源不存在或当前无权查看，请刷新后重新核对');
}

async function locate(
  application: string,
  kind: 'RULE' | 'BILL' | 'REPORT' | 'FLOW',
  key: string,
  version?: number,
  signal?: AbortSignal,
) {
  const pageSize = 100;
  for (let pageNum = 1; ; pageNum++) {
    const page = await appWorkspaceApi.listPage(
      { application, kind, keyword: key, pageNum, pageSize },
      signal,
    );
    signal?.throwIfAborted();
    const match = page.records.find(
      (row) => row.application === application && row.kind === kind && row.number === key,
    );
    if (match) {
      if (
        version !== undefined &&
        version !== null &&
        Number(match.publishedVersion ?? 0) !== version
      )
        throw new Error('资源已换版，请返回原任务重新核对');
      return match;
    }
    if (!page.records.length || pageSize * pageNum >= page.total) break;
  }
}
