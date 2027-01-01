import { numberCatalogKeys, scopeResourceKeys } from '@/domain/sys/base/app/appMutationKeys';
import { featureMutationKeys } from '@/domain/sys/base/feature/featureMutationKeys';
import { menuMutationKeys } from '@/domain/sys/base/menu/menuMutationKeys';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { workspaceRoot } from '../appWorkspace/queryKeys';
import { reportRoot } from '../report/queryKeys';
import { billPushKeys } from '../billConversion/runtime/queryKeys';
import { billObjectKeys } from '../billObject/queryKeys';
import { billQueryKeys, masterDataRefreshKeys } from '../billRuntime/queryKeys';
import type { ObjectKind } from '../billRuntime/types';
import { billDesignKeys } from './queryKeys';

/** 单独发布和方案安装都登记业务资源。设计草稿、角色资料和编号编辑快照由各自页签保留。 */
export function publicationKeys(objects: { key: string; objectKind?: ObjectKind | null }[]) {
  return [
    workspaceRoot,
    reportRoot,
    billObjectKeys.all,
    billDesignKeys.copySources(),
    billPushKeys.allOptions(),
    ...featureMutationKeys,
    ...menuMutationKeys(),
    menuQueryKeys.catalog(),
    ...numberCatalogKeys,
    ...scopeResourceKeys,
    ...objects.map(({ key }) => billQueryKeys.definition(key)),
    // 包外单据的版本可能未变，仍需清除引用资料的树和候选投影。
    ...(objects.some(({ objectKind }) => objectKind === 'MASTER_DATA')
      ? masterDataRefreshKeys()
      : []),
  ] as const;
}
