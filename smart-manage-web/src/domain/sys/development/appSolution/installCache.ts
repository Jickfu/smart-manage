import type { QueryClient } from '@tanstack/react-query';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { appSaveKeys, refreshAppQueries } from '@/domain/sys/base/app/appMutationKeys';
import { billConversionKeys } from '../billConversion/queryKeys';
import { publicationKeys } from '../billDesign/publicationKeys';
import { billDesignKeys } from '../billDesign/queryKeys';
import { appSolutionKeys } from './queryKeys';
import type { Run } from './types';

export async function refreshInstallation(client: QueryClient, run: Run) {
  if (run.status === 'FAILED') return refreshEditQueries(client, [appSolutionKeys.view('history')]);
  // 核对同版可能是另一个会话已完成安装。菜单、角色授权和快速发起都应读取目标环境当前目录。
  await refreshAppQueries(client, [
    appSolutionKeys.lists(),
    appSolutionKeys.catalog(),
    billDesignKeys.all,
    billConversionKeys.all,
    ...appSaveKeys,
    ...publicationKeys(run.items.filter((item) => item.kind === 'BILL')),
    ['current-user-permissions'],
    // 设计与适用方案共用流程前缀，刷新已打开的页面且避免平台导入可选领域。
    ...(run.items.some((item) => item.kind === 'FLOW') ? [['workflow', 'process']] : []),
  ]);
}
