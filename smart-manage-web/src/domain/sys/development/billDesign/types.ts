import type { BillDefinition, BillField, ObjectKind } from '../billRuntime/types';
import type { WorkspaceOrigin } from '../appWorkspace/useWorkspaceGroup';
import type { Fill } from '../delivery/evolution';

export interface BillDesignSummary {
  objectKind?: ObjectKind;
  objectKey: string;
  name: string;
  version: number;
  publishedVersion: number;
}

export interface BillDesignDetail extends BillDesignSummary {
  schemaVersion?: number;
  fills?: Fill[] | null;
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
  commands?: (Pick<BillPlugin, 'key' | 'name' | 'parameters'> & {
    writable: string[];
    events: ('command.execute' | 'command.service')[];
    preparation?: boolean;
  })[];
}

export type Draft = WorkspaceOrigin & {
  fills?: Fill[] | null;
  installed?: BillDefinition | null;
  version?: number;
  publishedVersion?: number;
  definition: BillDefinition;
};
export type Revision = { objectKey: string; version: number };

export interface FieldGrant {
  fieldId: string;
  readers: string[];
  writers: string[];
}

export interface AccessField extends FieldGrant {
  entityName: string;
  key: string;
  name: string;
  managed: boolean;
}

export interface FieldAccess extends Revision {
  publishedVersion: number;
  fields: AccessField[];
  roles: { id: string; number: string; name: string }[];
}

export type SaveFieldAccess = Revision & { publishedVersion: number; fields: FieldGrant[] };
