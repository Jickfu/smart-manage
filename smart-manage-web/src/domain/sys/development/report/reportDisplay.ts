import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import type { ReportDefinition } from './types';

export function statusName(value: string) {
  return standardBillStatusCatalog.get(value)?.label ?? value;
}

export function reportGroupName(definition: ReportDefinition, key: string) {
  return definition.grouping === 'STATUS' ? statusName(key) : key;
}

export function totalLabel(definition: ReportDefinition) {
  return definition.unit ? '合计（' + definition.unit + '）' : '合计';
}

export function displayTotal(value?: string | null) {
  return value ?? '—';
}
