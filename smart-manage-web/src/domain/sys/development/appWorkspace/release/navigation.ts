import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import type { ReleaseMode } from './types';

export function openReleasePlan(
  appNumber: string,
  application: string,
  mode: ReleaseMode,
  appName: string,
  resource?: string,
) {
  return useWorkbenchStore.getState().openAddNewTab(appNumber, componentKeys.appReleasePlan, {
    application,
    mode,
    appName,
    ...(resource ? { resource } : {}),
  });
}
