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
  id: string;
  businessType: string;
  orgName?: string;
  definitionName: string;
  publishedVersion: number;
  enabled: boolean;
  version: number;
}

export interface BindingDetail extends Omit<BindingForm, 'definitionId' | 'orgId'> {
  id: string;
  definition: Pick<Definition, 'id' | 'name' | 'businessType'>;
  org?: { id: string; name: string } | null;
  publishedVersion: number;
  enabled: boolean;
  version: number;
}
