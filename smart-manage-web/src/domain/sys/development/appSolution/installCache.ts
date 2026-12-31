import type { QueryClient } from '@tanstack/react-query';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { appSaveKeys } from '@/domain/sys/base/app/appMutationKeys';
import { featureMutationKeys } from '@/domain/sys/base/feature/featureMutationKeys';
import { cancelInitialMenuReads, menuMutationKeys } from '@/domain/sys/base/menu/menuMutationKeys';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { workspaceRoot } from '../appWorkspace/queryKeys';
import { billConversionKeys } from '../billConversion/queryKeys';
import { billPushKeys } from '../billConversion/runtime/queryKeys';
import { billDesignKeys } from '../billDesign/queryKeys';
import { billObjectKeys } from '../billObject/queryKeys';
import { billQueryKeys, masterDataRefreshKeys } from '../billRuntime/queryKeys';
import { appSolutionKeys } from './queryKeys';
import type { Run } from './types';

export async function refreshInstallation(client: QueryClient, run: Run) {
  if (run.status === 'FAILED') return refreshEditQueries(client, [appSolutionKeys.view('history')]);
  // 核对同版可能是另一个会话已完成安装。菜单、角色授权和快速发起都应读取目标环境当前目录。
  const keys = [
    appSolutionKeys.lists(),
    appSolutionKeys.catalog(),
    workspaceRoot,
    billDesignKeys.all,
    billConversionKeys.all,
    billPushKeys.allOptions(),
    billObjectKeys.all,
    ...appSaveKeys,
    ...featureMutationKeys,
    ...menuMutationKeys(),
    menuQueryKeys.catalog(),
    ['current-user-permissions'],
    // 设计与适用方案共用流程前缀，刷新已打开的页面且避免平台导入可选领域。
    ...(run.items.some((item) => item.kind === 'FLOW') ? [['workflow', 'process']] : []),
    // 包外单据的版本可能未变，仍需清除引用资料的树和候选投影。
    ...(run.items.some((item) => item.objectKind === 'MASTER_DATA') ? masterDataRefreshKeys() : []),
    ...run.items
      .filter((item) => item.kind === 'BILL')
      .map((item) => billQueryKeys.definition(item.key)),
  ];
  await cancelInitialMenuReads(client, keys);
  await refreshEditQueries(client, keys);
}
