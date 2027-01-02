import type { BillObjectDetail } from '../billObject/types';
import type { FormulaDefinition } from '../formula/types';
import type { BillOption, BillValues } from '../billRuntime/types';

export interface Endpoint {
  objectKey: string;
  version: number;
}
export interface Target {
  scope: string;
  fieldId: string;
}
export type Literal = string | boolean | string[];
export interface Value {
  kind: 'HEADER' | 'FIELD' | 'PARAMETER' | 'LITERAL' | 'NULL' | 'FUNCTION' | 'CONDITION';
  key?: string;
  scope?: string;
  fieldId?: string;
  propertyId?: string;
  literal?: Literal;
  arguments?: Value[];
  formula?: FormulaDefinition;
  branches?: Array<{ condition: Filter; value: Value }>;
  otherwise?: Value;
}
export interface Condition {
  left: Value;
  operator: string;
  right?: Literal;
}
export interface Filter {
  logic: 'ALL' | 'ANY';
  conditions: Condition[];
}
export interface Aggregate {
  sourceEntryId: string;
  mode: 'SUM' | 'FIRST' | 'COUNT';
  filter?: Filter;
  skipNull: boolean;
}
export interface Entry {
  targetEntryId: string;
  mode: 'EMPTY' | 'EACH';
  sourceEntryId?: string;
  sourceQuantityFieldId?: string | null;
  targetQuantityFieldId?: string | null;
  filter?: Filter;
}
export interface Mapping {
  target: Target;
  value?: Value;
  onNull: 'OMIT' | 'NULL' | 'ERROR';
  aggregate?: Aggregate;
}
export interface Plugin {
  key: string;
  enabled: boolean;
  bindings: Record<string, string>;
}
export interface Probe {
  name: string;
  type: string;
  value: Value;
}
export interface Writeback {
  sourceFieldId?: string;
  targetFieldId?: string;
}
export interface Grouping {
  headFields: string[];
  lineFields: string[];
  parameters: string[];
  reductions: Record<string, string>;
  append: boolean;
}
export interface Rule {
  grouping?: Grouping;
  schemaVersion: 1;
  source: Endpoint;
  target: Endpoint;
  bizDate: Value;
  condition?: Filter;
  entries: Entry[];
  mappings: Mapping[];
  plugins: Plugin[];
  allowRepeat?: boolean;
  writebacks?: Writeback[];
}
export interface PluginSpec {
  key: string;
  name: string;
  stage: 'BEFORE' | 'AFTER' | 'AFTER_LINK';
  kind: string;
  safe: boolean;
  parameters: Record<string, string>;
  writes: string[];
}
export interface Route {
  sourceKey: string;
  targetKey: string;
}
export interface RuleSummary extends Route {
  id: string;
  number: string;
  name: string;
  version: number;
  publishedVersion: number;
  changed: boolean;
  sourceVersion: number;
  targetVersion: number;
}
export interface RuleDetail extends RuleSummary {
  released?: RuleFilePreview | null;
  rule: Rule;
  sourceSnapshot: BillObjectDetail;
  targetSnapshot: BillObjectDetail;
}
export interface ListQuery {
  pageNum: number;
  pageSize: number;
  keyword?: string;
  sourceKey?: string;
  targetKey?: string;
  domain?: string;
  app?: string;
}
export interface RulePage {
  total: number;
  records: RuleSummary[];
  routes: Route[];
}
export interface RuleSave {
  workspaceGroupId?: string;
  id?: string;
  version?: number;
  number: string;
  name: string;
  rule: Rule;
}
export type RuleFile = Pick<RuleSave, 'number' | 'name' | 'rule'>;
export type RuleFilePreview = RuleFile & { source: BillObjectDetail; target: BillObjectDetail };
export interface Issue {
  scope: string;
  fieldId?: string | null;
  row?: number | null;
  message: string;
}
export interface SourceQuery extends Endpoint {
  expectedOrgId: string;
  pageNum: number;
  pageSize: number;
  number?: string;
}
export interface SourceItem {
  id: string;
  number: string;
  bizDate: string;
  billStatus: string;
  version: number;
}
export interface SimulationRequest {
  rule: Rule;
  probes: Probe[];
  sourceId: string;
  sourceVersion: number;
  expectedOrgId: string;
  businessDate: string;
}
export interface CandidateData {
  values: BillValues;
  references: Record<string, BillOption[]>;
}
export interface Trace {
  scope: string;
  fieldId: string;
  row: number | null;
  sourceRowIds: string[];
  description: string;
  value: Literal | null;
}
export interface Simulation {
  status: 'PASSED' | 'PARTIAL' | 'NOT_APPLICABLE' | 'FAILED';
  issues: Issue[];
  skipped: string[];
  traces: Trace[];
  bizDate?: string | null;
  head?: CandidateData | null;
  entries: Record<string, CandidateData[]>;
}
export interface SettingsProps {
  expectedOrgId: string;
  value: Rule;
  onChange: (rule: Rule) => void;
  source: BillObjectDetail;
  target: BillObjectDetail;
  catalog: PluginSpec[];
  probes: Probe[];
  onProbesChange: (probes: Probe[]) => void;
  disabled: boolean;
  issues: Issue[];
  focus?: Issue;
}
