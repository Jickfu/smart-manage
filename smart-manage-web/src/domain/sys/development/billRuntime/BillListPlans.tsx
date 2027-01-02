import PersonalPlans from './PersonalPlans';
import type { BillListFilter } from './listTypes';
import type { BillVersion } from './types';

interface Props {
  published: BillVersion & { orgId: string };
  filters: BillListFilter[];
  onLoad: (filters: BillListFilter[]) => void;
  valid: () => boolean;
  allowed: (item: BillListFilter) => boolean;
}

export default function BillListPlans({ published, filters, onLoad, valid, allowed }: Props) {
  return (
    <PersonalPlans
      prefix="bill"
      orgId={published.orgId}
      resource={published.objectKey}
      version={published.publishedVersion}
      filters={filters}
      onLoad={onLoad}
      valid={valid}
      disabled={!filters.length}
      allowed={(items) =>
        Array.isArray(items) &&
        items.length <= 20 &&
        items.every(
          (item) =>
            item &&
            Array.isArray(item.values) &&
            item.values.every((value: string) => typeof value === 'string') &&
            allowed(item),
        )
      }
    />
  );
}
