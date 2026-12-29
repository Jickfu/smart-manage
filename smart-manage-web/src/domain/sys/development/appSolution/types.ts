import type { BillDefinition } from '../billRuntime/types';

export type Solution = {
  id: string;
  version: number;
  number: string;
  name: string;
  application: string;
  latest?: string | null;
  updateTime: string;
};

export type Release = {
  release: string;
  description?: string | null;
  digest: string;
  createTime: string;
};

export type Members = { bills: string[]; rules: string[] };
export type Detail = Solution & Members & { releases: Release[] };
export type Save = Pick<Solution, 'name' | 'application' | 'number'> &
  Members & { id?: string; version?: number };
export type Publish = Pick<Solution, 'id' | 'version'> &
  Pick<Release, 'release' | 'description'> & { versions: Record<string, number> };

export type Member = {
  key: string;
  name: string;
  version: number;
  source?: string | null;
  target?: string | null;
  changed: boolean;
};
export type Catalog = { bills: Member[]; rules: Member[] };

export type Step = {
  kind: 'BILL' | 'RULE';
  key: string;
  name: string;
  action: 'CREATE' | 'UPDATE' | 'KEEP';
  sourceVersion: number;
  previousVersion: number;
  version: number;
  changes: string[];
};

type PackageSummary = Pick<Solution, 'number' | 'name' | 'application'> &
  Pick<Release, 'release' | 'digest'> & { items: Step[] };
export type Plan = PackageSummary & {
  planId: string;
  lineage: string;
  description?: string | null;
  previous?: string | null;
  issues: string[];
  definitions: BillDefinition[];
};
export type Installed = PackageSummary & { updateTime: string };
export type Run = PackageSummary & {
  requestId: string;
  status: 'SUCCESS' | 'FAILED' | 'UNCHANGED';
  message: string;
  createTime: string;
};
export type Install = { content: string; planId: string; requestId: string };
export type ListParams = { pageNum: number; pageSize: number; keyword?: string };
export type View = 'list' | 'installed' | 'history';
