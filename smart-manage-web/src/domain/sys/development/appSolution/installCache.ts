import type { QueryClient } from '@tanstack/react-query';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { refreshResources } from '../delivery/refreshResources';
import { appSolutionKeys } from './queryKeys';
import type { Run } from './types';

export async function refreshInstallation(client: QueryClient, run: Run) {
  if (run.status === 'FAILED') return refreshEditQueries(client, [appSolutionKeys.view('history')]);
  await refreshResources(client, run.items);
}
