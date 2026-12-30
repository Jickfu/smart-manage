import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  MoveResource,
  ResourceKey,
  ResourceQuery,
  SaveGroup,
  WorkspaceApplication,
  WorkspaceGroup,
  WorkspaceRelation,
  WorkspaceResource,
} from './types';

const basePath = '/sys/development/app-workspace/';

function post<Response>(operation: string, params: object, signal?: AbortSignal) {
  return request
    .post<Result<Response>>(basePath + operation, params, { signal })
    .then((response) => response.data.data);
}

export const appWorkspaceApi = {
  catalog: (signal: AbortSignal) => post<WorkspaceApplication[]>('catalog', {}, signal),
  groups: (application: string, signal: AbortSignal) =>
    post<WorkspaceGroup[]>('groups', { application }, signal),
  listPage: (params: ResourceQuery, signal?: AbortSignal) =>
    post<PageData<WorkspaceResource>>('listPage', params, signal),
  relations: (key: ResourceKey, signal: AbortSignal) =>
    post<WorkspaceRelation[]>('relations', key, signal),
  saveGroup: (params: SaveGroup) => post<WorkspaceGroup>('saveGroup', params),
  deleteGroup: (params: { application: string; id: string; version: number }) =>
    post<void>('deleteGroup', params),
  move: (params: MoveResource) => post<void>('move', params),
};
