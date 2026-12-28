import { useQuery } from '@tanstack/react-query';
import RefSelector from '@/domain/common/component/RefSelector';
import { billApi } from './api';
import { isMultiple, isEmpty, referenceLabel } from './billValues';
import type { BillField, BillVersion } from './types';

export type BillOption = { id: string; name: string; number?: string };
interface Props {
  id?: string;
  field: BillField;
  published?: BillVersion;
  title?: string;
  disabled?: boolean;
  placeholder?: string;
  filterValue?: unknown;
  scope?: 'LIST';
  multiple?: boolean;
  value?: BillOption | BillOption[] | null;
  onChange?: (value: BillOption | BillOption[] | null) => void;
}

export default function BillReferenceInput({
  field,
  published,
  scope,
  value,
  filterValue,
  title,
  disabled,
  multiple = isMultiple(field),
  ...input
}: Props) {
  const depends = !scope && !!field.rules?.filter?.fieldId;
  const blocked = depends && isEmpty(filterValue);
  // 键中保留联动来源，旧请求完成后只能更新其自身缓存。保留失效选值，由用户决定替换。
  const selectorKey = ['bill-reference', published, field.id, field.category, scope, filterValue];
  const selected = Array.isArray(value) ? value : value ? [value] : [];
  const ids = selected.map((item) => item.id);
  const resolve = useQuery({
    queryKey: [...selectorKey, 'labels', ids],
    enabled:
      !!published &&
      !disabled &&
      !blocked &&
      ids.length > 0 &&
      (depends || selected.some((item) => item.id === item.name)),
    queryFn: () =>
      billApi.referenceOptions(published!, field.id, {
        scope,
        filterValue,
        ids,
        pageNum: 1,
        pageSize: 100,
      }),
    meta: { errorPresentation: 'local' },
  });
  const current = resolve.data?.records;
  const invalid =
    depends &&
    !disabled &&
    ids.length > 0 &&
    (blocked || (current && current.length !== ids.length));
  return (
    <>
      <RefSelector<BillOption>
        {...input}
        value={value}
        disabled={disabled || (blocked && !ids.length)}
        mode={multiple ? 'multiple' : 'default'}
        modalTitle={'选择' + (title || field.name)}
        selectorKey={selectorKey}
        fieldNames={{ key: 'id', label: 'name' }}
        columns={[
          { title: '编码', dataIndex: 'number', width: 160 },
          { title: '名称', dataIndex: 'name' },
        ]}
        displayRender={(item) =>
          referenceLabel(field, current?.find((option) => option.id === item.id) ?? item)
        }
        fetchFn={async ({ pageNum, pageSize, keyword }) =>
          blocked
            ? { records: [], total: 0 }
            : published
              ? billApi.referenceOptions(published, field.id, {
                  pageNum,
                  pageSize,
                  keyword,
                  scope,
                  filterValue,
                })
              : { records: [{ id: 'preview', number: '001', name: '示例' + field.name }], total: 1 }
        }
      />
      {invalid && <span role="alert">当前选择已不符合筛选条件，请重新选择</span>}
      {resolve.isError && <span role="alert">暂时无法核对当前选择</span>}
    </>
  );
}
