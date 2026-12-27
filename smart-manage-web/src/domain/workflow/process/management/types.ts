import type { Definition, WorkflowAudit } from '../design/types';

export interface BindingForm {
  name: string;
  definitionId: string;
  releaseId: string;
  orgId?: string;
  includeChildren: boolean;
  priority: number;
  condition: string;
}
export interface Binding extends BindingForm, WorkflowAudit {
  automationAuthorized?: boolean | null;
  id: string;
  businessType: string;
  orgName?: string;
  definitionName: string;
  publishedVersion: number;
  enabled: boolean;
  version: number;
}

export type BindingSnapshot = Omit<Binding, keyof WorkflowAudit | 'id' | 'version'>;

export interface BindingChange {
  id: string;
  revision: number;
  operation: 'CREATE' | 'EDIT' | 'ENABLE' | 'DISABLE';
  actorId: string;
  actorName?: string;
  changeTime: string;
  before?: BindingSnapshot | null;
  after: BindingSnapshot;
}

export interface BindingDetail extends Omit<BindingForm, 'definitionId' | 'orgId'> {
  automationAuthorized?: boolean | null;
  boundBusiness?: Definition['boundBusiness'];
  id: string;
  definition: Pick<Definition, 'id' | 'name' | 'businessType'>;
  org?: { id: string; name: string } | null;
  publishedVersion: number;
  enabled: boolean;
  version: number;
}
