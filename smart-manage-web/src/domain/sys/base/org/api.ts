import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  OrgDetailVO,
  OrgImpactVO,
  OrgListForm,
  OrgListVO,
  OrgParentListForm,
  OrgOptionVO,
  OrgSaveForm,
  OrgStateAction,
  OrgStateForm,
  OrgTreeNode,
} from './types';

const stateUrls = {
  enable: ['/sys/base/org/previewEnable', '/sys/base/org/enable'],
  disable: ['/sys/base/org/previewDisable', '/sys/base/org/disable'],
  archive: ['/sys/base/org/previewArchive', '/sys/base/org/archive'],
  unarchive: ['/sys/base/org/previewUnarchive', '/sys/base/org/unarchive'],
} as const;

export const orgApi = {
  options: () =>
    request
      .get<Result<OrgOptionVO[]>>('/sys/base/org/options')
      .then((response) => response.data.data),
  tree: (showArchived = false) =>
    request
      .get<Result<OrgTreeNode[]>>('/sys/base/org/tree', { params: { showArchived } })
      .then((response) => response.data.data),
  listPage: (form: OrgListForm) =>
    request
      .post<Result<PageData<OrgListVO>>>('/sys/base/org/listPage', form)
      .then((response) => response.data.data),
  parentListPage: (form: OrgParentListForm) =>
    request
      .post<Result<PageData<OrgListVO>>>('/sys/base/org/parentListPage', form)
      .then((response) => response.data.data),
  detail: (id: string) =>
    request
      .post<Result<OrgDetailVO>>('/sys/base/org/detail', { id })
      .then((response) => response.data.data),
  save: (form: OrgSaveForm) =>
    request.post<Result<string>>('/sys/base/org/save', form).then((response) => response.data.data),
  previewSave: (form: OrgSaveForm) =>
    request
      .post<Result<OrgImpactVO>>('/sys/base/org/previewSave', form)
      .then((response) => response.data.data),
  previewState: (action: OrgStateAction, form: OrgStateForm) =>
    request
      .post<Result<OrgImpactVO>>(stateUrls[action][0], form)
      .then((response) => response.data.data),
  changeState: (action: OrgStateAction, form: OrgStateForm) =>
    request.post<Result<string>>(stateUrls[action][1], form).then((response) => response.data.data),
};
