import type { ReadinessRequest, ReadinessResult } from './readiness';
import type { InitializationPlan } from './initialization';
import type { ImportRequest } from '../billExchange/types';
import { uploadExchangeFile } from '../billExchange/api';
import type {
  FormulaDraft,
  FormulaExample,
  FormulaResult,
  FormulaSignature,
  FormulaVersion,
} from '../formula/types';
import type { AppSaveForm } from '../../base/app/types';
import type { MenuCompilation, MenuDraftCommand, SaveMenuDraft } from './menuCompilation';
import { basePath, post } from './workspaceRequest';
import type { PageData } from '@/types/api';
import type { Comparison, Versions, WorkspaceExtensions } from './insightTypes';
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

import type {
  ReportCatalog,
  ReportDesign,
  SaveReport,
  HomeDesign,
  HomeLayout,
} from '../report/types';

export const appWorkspaceApi = {
  reportCatalog: (application: string, signal: AbortSignal) =>
    post<ReportCatalog>('reportCatalog', { application }, signal),
  report: (application: string, id: string, signal: AbortSignal) =>
    post<ReportDesign>('report', { application, id }, signal),
  saveReport: (model: SaveReport) => post<ReportDesign>('saveReport', model),
  publishReport: (application: string, id: string, version: number) =>
    post<ReportDesign>('publishReport', { application, id, version }),
  homeLayout: (application: string, signal: AbortSignal) =>
    post<HomeDesign>('homeLayout', { application }, signal),
  saveHomeLayout: (application: string, version: number, definition: HomeLayout) =>
    post<HomeDesign>('saveHomeLayout', { application, version, definition }),
  publishHomeLayout: (application: string, version: number) =>
    post<HomeDesign>('publishHomeLayout', { application, version }),
  initialization: (application: string, signal: AbortSignal) =>
    post<InitializationPlan>('initialization', { application }, signal),
  checkInitialization: (application: string, form: ImportRequest) =>
    uploadExchangeFile(basePath + 'checkInitialization', form, application),
  initialize: (application: string, form: ImportRequest) =>
    uploadExchangeFile(basePath + 'initialize', form, application),
  formulaCatalog: (signal: AbortSignal) => post<FormulaSignature[]>('formulaCatalog', {}, signal),
  formulas: (signal: AbortSignal) => post<FormulaVersion[]>('formulas', {}, signal),
  saveFormula: (form: FormulaDraft) => post<FormulaVersion>('saveFormula', form),
  publishFormula: ({ id, version }: FormulaVersion) =>
    post<FormulaVersion>('publishFormula', { id, version }),
  simulateFormula: (form: { draft: FormulaDraft } | { key: string; tests: FormulaExample[] }) =>
    post<FormulaResult[]>('simulateFormula', form),
  readiness: (form: ReadinessRequest, signal: AbortSignal) =>
    post<ReadinessResult>('readiness', form, signal),
  createApp: (form: AppSaveForm) => post<string>('createApp', form),
  changeStatus: (form: Pick<WorkspaceApplication, 'id' | 'version' | 'enabled'>) =>
    post<boolean>('changeStatus', form),
  menus: (application: string, signal: AbortSignal) =>
    post<MenuCompilation>('menus', { application }, signal),
  saveMenus: (form: SaveMenuDraft) => post<void>('saveMenus', form),
  applyMenus: (form: MenuDraftCommand) => post<void>('applyMenus', form),
  discardMenus: (form: MenuDraftCommand) => post<void>('discardMenus', form),
  catalog: (signal: AbortSignal) => post<WorkspaceApplication[]>('catalog', {}, signal),
  groups: (application: string, signal: AbortSignal) =>
    post<WorkspaceGroup[]>('groups', { application }, signal),
  listPage: (params: ResourceQuery, signal?: AbortSignal) =>
    post<PageData<WorkspaceResource>>('listPage', params, signal),
  compare: (resource: ResourceKey, versions: Versions, signal: AbortSignal) =>
    post<Comparison>('compare', { resource, ...versions }, signal),
  extensions: (application: string, draft: boolean, signal: AbortSignal) =>
    post<WorkspaceExtensions>('extensions', { application, draft }, signal),
  relations: (key: ResourceKey, signal: AbortSignal) =>
    post<WorkspaceRelation[]>('relations', key, signal),
  saveGroup: (params: SaveGroup) => post<WorkspaceGroup>('saveGroup', params),
  deleteGroup: (params: { application: string; id: string; version: number }) =>
    post<void>('deleteGroup', params),
  move: (params: MoveResource) => post<void>('move', params),
};
