import type { BillDefinition, BillField } from '../billRuntime/types';

export interface BillDesignSummary {
  objectKey: string;
  name: string;
  version: number;
  publishedVersion: number;
}

export interface BillDesignDetail extends BillDesignSummary {
  definition: BillDefinition;
  installed?: BillDefinition | null;
}

export interface BillPlugin {
  key: string;
  name: string;
  events: string[];
  parameters: { key: string; name: string; types: BillField['type'][] }[];
}

export interface DesignCatalog {
  apps: { domain: string; app: string; name: string }[];
  plugins: BillPlugin[];
}

export type Draft = {
  installed?: BillDefinition | null;
  version?: number;
  publishedVersion?: number;
  definition: BillDefinition;
};
export type Revision = { objectKey: string; version: number };
