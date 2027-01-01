import type { QueryClient } from '@tanstack/react-query';
import { appSaveKeys, refreshAppQueries } from '@/domain/sys/base/app/appMutationKeys';
import { billConversionKeys } from '../billConversion/queryKeys';
import { publicationKeys } from '../billDesign/publicationKeys';
import { billDesignKeys } from '../billDesign/queryKeys';
import { appSolutionKeys } from '../appSolution/queryKeys';
import type { ResourceType } from './resources';

export async function refreshResources(
  client: QueryClient,
  items: (ResourceType & { key: string })[],
) {
  // 核对同版可能是另一个会话已完成安装。菜单、角色授权和快速发起都应读取目标环境当前目录。
  await refreshAppQueries(client, [
    appSolutionKeys.lists(),
    appSolutionKeys.catalog(),
    billDesignKeys.all,
    billConversionKeys.all,
    ...appSaveKeys,
    ...publicationKeys(items.filter((item) => item.kind === 'BILL')),
    ['current-user-permissions'],
    // 设计与适用方案共用流程前缀，刷新已打开的页面且避免平台导入可选领域。
    ...(items.some((item) => item.kind === 'FLOW') ? [['workflow', 'process']] : []),
  ]);
}
