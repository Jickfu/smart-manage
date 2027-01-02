import { Select } from 'antd';
import type { BillDefinition, BillEntity } from '../billRuntime/types';
import Property from './Property';

function quantities(section: BillEntity) {
  return section.fields
    .filter((field) => field.type === 'INTEGER' || field.type === 'DECIMAL')
    .map((field) => ({ value: field.id, label: field.name }));
}

/** 顺序决定发布建表顺序。布局移动不改变实体所属关系。 */
export default function EntryParentSettings({
  definition,
  entity,
  locked,
  change,
}: {
  definition: BillDefinition;
  entity: BillEntity;
  locked: boolean;
  change: (patch: Partial<BillEntity>) => void;
}) {
  const options = definition.entities
    .slice(
      1,
      definition.entities.findIndex((item) => item.id === entity.id),
    )
    .filter((item) => !item.parentEntryId);
  const parent = options.find((item) => item.id === entity.parentEntryId);
  if (
    (!options.length || definition.entities.some((item) => item.parentEntryId === entity.id)) &&
    !entity.parentEntryId
  )
    return null;
  return (
    <>
      <Property title="父分录">
        <Select
          aria-label="父分录"
          allowClear
          disabled={locked}
          placeholder="独立分录"
          value={entity.parentEntryId ?? undefined}
          options={options.map((item) => ({ value: item.id, label: item.name }))}
          onChange={(parentEntryId?: string) =>
            change({ parentEntryId, parentQuantityFieldId: undefined, quantityFieldId: undefined })
          }
        />
      </Property>
      {parent && (
        <>
          <Property title="父行数量">
            <Select
              aria-label="父行数量"
              allowClear
              placeholder="提交时不核对"
              value={entity.parentQuantityFieldId ?? undefined}
              options={quantities(parent)}
              onChange={(parentQuantityFieldId?: string) =>
                change({ parentQuantityFieldId, quantityFieldId: undefined })
              }
            />
          </Property>
          {entity.parentQuantityFieldId && (
            <Property title="子行数量">
              <Select
                aria-label="子行数量"
                placeholder="按父行求和核对"
                value={entity.quantityFieldId ?? undefined}
                options={quantities(entity)}
                onChange={(quantityFieldId: string) => change({ quantityFieldId })}
              />
            </Property>
          )}
        </>
      )}
    </>
  );
}
