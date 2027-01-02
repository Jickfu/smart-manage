import type { ApprovalFieldHint } from '@/domain/common/bill/approvalFields';
import type { Plan, Solution } from '../types';

export type Candidate = Pick<
  Solution,
  'id' | 'version' | 'number' | 'application' | 'name' | 'updateTime'
> & {
  lineage: string;
  release: string;
  digest: string;
  status: 'DRAFT' | 'APPROVED' | 'DISCARDED' | 'INSTALLED';
  requestId?: string | null;
  reviewerId?: string | null;
  reviewTime?: string | null;
};

export type Route = {
  flow: string;
  name: string;
  scope: 'ORG' | 'ALL';
  orgId?: string | null;
  includeChildren: boolean;
  priority: number | null;
  condition?: string | null;
  bindingId?: string | null;
  bindingVersion?: number | null;
};
export type LocalRoute = {
  route: Route;
  enabled: boolean;
  publishedVersion: number;
  business: string;
};
export type Sample = {
  business: string;
  orgId?: string | null;
  applicantId?: string | null;
  variables: Record<string, string>;
};

type Fields = Record<string, 'TEXT' | 'NUMBER'>;
export type Flow = {
  code: string;
  business: string;
  restricted: boolean;
  model?: string | null;
  previous: { code: string; version: number; bindings: string[]; model: string }[];
  fields: Fields;
  collections: Record<string, Fields>;
  conditionLabels: Record<string, string>;
  detailLabels: Record<string, string>;
  fieldHints?: Record<string, ApprovalFieldHint>;
  details: string[];
};
export type Mapping = { kind: 'USER' | 'ROLE'; number: string; targetId: string };
export type Reference = Pick<Mapping, 'kind' | 'number'> & {
  locations: string[];
  suggestedId?: string | null;
  suggestedName?: string | null;
  targetName?: string | null;
};
export type Settings = {
  mappings: Mapping[];
  routes: Route[];
  samples: Sample[];
  authorizations: string[];
};

export type Review = {
  candidate?: Candidate | null;
  plan: Plan;
  settings: Settings;
  flows: Flow[];
  references: Reference[];
  bindings: LocalRoute[];
  orgNames: Record<string, string>;
  applicantNames: Record<string, string>;
  details: string[];
  seats: string[];
  trials: { index: number; match: string; notes: string[] }[];
  issues: string[];
  reviewId: string;
  approved: boolean;
};

export type InstallCandidate = Pick<Candidate, 'id' | 'version'> & {
  reviewId: string;
  requestId: string;
};
export type ReviewSource =
  | { id: string; retry?: InstallCandidate }
  | { content: string; digest: string };
export type CandidateRequest = ({ id: string; version: number } | { content: string }) & {
  settings: Settings;
};
