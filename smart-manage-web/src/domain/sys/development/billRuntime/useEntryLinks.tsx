import { Form, Select } from 'antd';
import type { FormListFieldData } from 'antd/es/form';
import { belongs } from './billValues';
import { generateUUID } from '@/utils';
import { fraction, plain, scaled } from '../formula/decimal';
import type { BillDefinition, BillEntity, BillRow } from './types';

type FormRow = Pick<BillRow, 'clientKey' | 'id' | 'parentRowId' | 'parentRowKey'> & {
  values?: Record<string, unknown>;
};
type Entries = Record<string, FormRow[]>;

function identity(row: FormRow | undefined) {
  if (row?.id) return 'id:' + row.id;
  if (row?.clientKey) return 'key:' + row.clientKey;
}
export function allocationHint(rows: FormRow[], key: string, expected: unknown) {
  const target = String(expected ?? '');
  const items = rows.map((row) => String(row.values?.[key] ?? ''));
  const positive = (value: string) =>
    value.length <= 64 && /^\d+(?:\.\d+)?$/.test(value) && /[1-9]/.test(value);
  if (items.some((value) => !positive(value))) return '请核对子行数量，数量须大于零';
  // 合计和差额用同一精度的定点整数计算，避免高精度小数误报超量。
  const valid = positive(target);
  const digits = Math.max(valid ? fraction(target) : 0, ...items.map(fraction));
  const total = items.reduce((sum, value) => sum + scaled(value, digits), 0n);
  const label = '已分配 ' + plain(total, digits);
  if (!valid) return label + ' · 请核对父行数量，数量须大于零';
  const remaining = scaled(target, digits) - total;
  const status =
    remaining > 0n
      ? '待分配 ' + plain(remaining, digits)
      : remaining < 0n
        ? '超出 ' + plain(-remaining, digits)
        : '已分配完毕';
  return label + ' / ' + target + ' · ' + status;
}

/** 当前父行只控制显示。每条子行保留自己的完整 Form.List 路径和未提交校验结果。 */
export function useEntryLinks(
  definition: BillDefinition,
  entity: BillEntity,
  rows: FormListFieldData[],
) {
  const form = Form.useFormInstance();
  const parent = definition.entities.find((section) => section.id === entity.parentEntryId);
  const children = definition.entities.filter((section) => section.parentEntryId === entity.id);
  const related = !!parent || children.length > 0;
  const key = parent?.key ?? entity.key;
  const path = ['__activeEntry', key];
  const active = Form.useWatch(path, { form, preserve: true }) as string | undefined;
  const watched = Form.useWatch((store) => (related ? store.entries : undefined), {
    form,
    preserve: true,
  }) as Entries | undefined;
  const entries: Entries = watched ?? form.getFieldValue('entries') ?? {};
  const parents = entries[key] ?? [];
  const owner = parents.find((row) => identity(row) === active) ?? parents[0];
  const current = entries[entity.key] ?? [];
  const visible = parent ? rows.filter((row) => belongs(current[row.name], owner)) : rows;
  const quantity = entity.fields.find(
    (field) => field.id === entity.quantityFieldId && field.access !== 'HIDDEN',
  );
  const expected = parent?.fields.find(
    (field) => field.id === entity.parentQuantityFieldId && field.access !== 'HIDDEN',
  );
  const label = parent?.fields.find((field) => field.type === 'TEXT' && field.access !== 'HIDDEN');
  const options = parents.map((row, index) => {
    const title = label && row.values?.[label.key];
    return {
      value: identity(row),
      label: '第' + (index + 1) + '行' + (title ? ' · ' + String(title).slice(0, 36) : ''),
    };
  });
  return {
    related,
    parent,
    visible,
    hasChildren: children.length > 0,
    canAdd: !parent || !!identity(owner),
    // 记录每条子行对应的选中父行序号，跨父行混排行不能按子表位置推算归属。
    childrenOf(selected: FormListFieldData[]) {
      return children.map((child) => {
        const plans = entries[child.key] ?? [];
        const matches = plans.flatMap((plan, rowIndex) => {
          const parentOffset = selected.findIndex((row) => belongs(plan, current[row.name]));
          return parentOffset < 0 ? [] : [{ rowIndex, parentOffset }];
        });
        return { child, matches, length: plans.length };
      });
    },
    activate(row: FormListFieldData) {
      if (children.length) form.setFieldValue(path, identity(current[row.name]));
    },
    links(): Pick<BillRow, 'clientKey' | 'parentRowKey' | 'parentRowId'> {
      if (!related) return {};
      return {
        clientKey: generateUUID(),
        ...(parent
          ? owner?.id
            ? { parentRowId: owner.id }
            : { parentRowKey: owner?.clientKey }
          : {}),
      };
    },
    selector: parent && (
      <div className="sm-bill-entry-parent">
        <span>{parent.name}</span>
        <Select
          aria-label={entity.name + '所属父行'}
          disabled={!parents.length}
          placeholder="请先新增父行"
          value={identity(owner)}
          options={options}
          onChange={(value) => form.setFieldValue(path, value)}
        />
        {quantity && expected && owner && (
          <span>
            {allocationHint(
              current.filter((row) => belongs(row, owner)),
              quantity.key,
              owner.values?.[expected.key],
            )}
          </span>
        )}
        {owner && <span>{visible.length} 行</span>}
      </div>
    ),
  };
}
