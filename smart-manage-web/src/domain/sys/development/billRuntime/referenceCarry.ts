import type { ConfirmOperation } from '@/domain/common/component/operationConfirmTypes';
import type { FormAccess } from './billFormRules';
import type { BillDefinition, BillField, BillOption } from './types';
import { carriedValue, isEmpty } from './billValues';
import { equalFieldValues } from './fieldRules';

type Path = (string | number)[];
type Row = { values: Record<string, unknown> };
type Write = { path: Path; values: Map<string, unknown> };

export function confirmEntryCarry(
  definition: BillDefinition,
  field: BillField,
  form: FormAccess,
  confirm: ConfirmOperation,
) {
  const tables = definition.entities
    .slice(1)
    .map((table) => ({
      table,
      targets: table.fields.filter(
        (target) =>
          target.rules?.defaultSource === 'REFERENCE' &&
          target.rules.defaultFieldId === field.id &&
          !target.rules.onlyEmpty &&
          !target.access,
      ),
    }))
    .filter((item) => item.targets.length);
  if (!tables.length) return;
  return (records: readonly BillOption[]) => {
    if (!records.length || records[0]?.id === form.getFieldValue(['values', field.key])?.id)
      return true;
    const affected: string[] = [];
    for (const { table, targets } of tables) {
      const rows: Row[] = form.getFieldValue(['entries', table.key]) ?? [];
      for (const target of targets) {
        const value = carriedValue(target, records[0]);
        const count = rows.filter(
          (row) =>
            !isEmpty(row.values[target.key]) &&
            !equalFieldValues(target, row.values[target.key], value),
        ).length;
        if (count) affected.push(table.name + ' / ' + target.name + '（' + count + ' 行）');
      }
    }
    return (
      !affected.length ||
      confirm({
        type: 'warning',
        title: '更新分录字段',
        description: '更换引用将覆盖' + affected.join('、') + '，是否继续？',
        confirmText: '更新',
      })
    );
  };
}

/** 按稳定标识绑定一次，同一轮表单事件只收集变动，全部成功后由事件分派器批量写回。 */
export function referenceCarry(definition: BillDefinition, protectedFields: Set<string>) {
  const fields = new Map(
    definition.entities.flatMap((entity) =>
      entity.fields.map((field) => [field.id, { entity, field }] as const),
    ),
  );
  const bindings = definition.entities.flatMap((receiver) =>
    receiver.fields.flatMap((target) => {
      const rules = target.rules;
      if (rules?.defaultSource !== 'REFERENCE' || protectedFields.has(target.id)) return [];
      const source = fields.get(rules.defaultFieldId ?? '');
      return source
        ? [{ origin: source.entity.key, source: source.field.key, target, receiver: receiver.key }]
        : [];
    }),
  );
  return {
    uses: (entity: string, key: string) =>
      bindings.some((binding) => binding.origin === entity && binding.source === key),
    collect(
      form: FormAccess,
      entity: string,
      path: Path,
      changes: object,
      entryChanges: unknown,
      writes: Map<string, unknown>,
      pending: Write[],
    ) {
      for (const { source, target, origin, receiver } of bindings) {
        // 用户清空的标记随行重排，留在 values 之外，提交和复制均不会带上标记。
        if (receiver === entity && target.rules?.onlyEmpty && Object.hasOwn(changes, target.key)) {
          const clear = isEmpty(form.getFieldValue([...path, target.key]));
          pending.push({
            path: [...path.slice(0, -1), 'cleared'],
            values: new Map([[target.id, clear]]),
          });
          if (clear) writes.set(target.key, null);
        }
        if (entity !== origin || (!writes.has(source) && !Object.hasOwn(changes, source))) continue;
        const option = writes.has(source)
          ? writes.get(source)
          : form.getFieldValue([...path, source]);
        const copied = carriedValue(target, option);
        const carry = (destination: Path, output: Map<string, unknown>) => {
          if (
            target.rules?.onlyEmpty &&
            (!isEmpty(form.getFieldValue([...destination, target.key])) ||
              form.getFieldValue([...destination.slice(0, -1), 'cleared'])?.[target.id])
          )
            return;
          output.set(target.key, copied);
        };
        if (entity === receiver) {
          if (!writes.has(target.key) && !Object.hasOwn(changes, target.key)) carry(path, writes);
        } else {
          const rows: Row[] = form.getFieldValue(['entries', receiver]) ?? [];
          const changesByRow = (entryChanges as Record<string, Row[]> | undefined)?.[receiver];
          rows.forEach((_row, index) => {
            const destination = ['entries', receiver, index, 'values'];
            const output = new Map<string, unknown>();
            const explicit = changesByRow?.[index]?.values;
            if (!explicit || !Object.hasOwn(explicit, target.key)) carry(destination, output);
            if (output.size) pending.push({ path: destination, values: output });
          });
        }
      }
    },
  };
}
