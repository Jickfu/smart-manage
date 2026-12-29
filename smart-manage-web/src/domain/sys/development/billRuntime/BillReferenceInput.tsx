import { useContext, useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import RefSelector from '@/domain/common/component/RefSelector';
import { useUserStore } from '@/stores/user';
import { billApi } from './api';
import { sampleReference } from './billSample';
import { isMultiple, isEmpty, referenceLabel, referencePropertyLabel } from './billValues';
import { ReferenceResolutionContext } from './referenceResolution';
import type { BillField, BillOption, BillVersion } from './types';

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
  onResolved?: (option: BillOption) => void;
}

function referenceColumns(field: BillField) {
  const target = field.objectRef;
  // 名称字段也可作为带出属性，已单独选为列时沿用业务标题，不再重复显示“名称”。
  const showName =
    !target ||
    (target.nameFieldId &&
      !target.properties.some((property) => property.id === 'field:' + target.nameFieldId));
  return [
    // 业务对象可能只有单号一列，用单号吸收剩余宽度。其他引用始终有名称列。
    { title: target ? '单据编号' : '编码', dataIndex: 'number', width: target ? undefined : 160 },
    ...(showName ? [{ title: '名称', dataIndex: 'name', width: target ? 180 : undefined }] : []),
    ...(target?.properties ?? []).map(({ id, name }) => ({
      title: name,
      dataIndex: id,
      width: 160,
      render: (_text: unknown, item: BillOption) =>
        referencePropertyLabel(field, id, item.properties?.[id]),
    })),
  ];
}

export default function BillReferenceInput({
  field,
  published,
  scope,
  value,
  filterValue,
  title,
  disabled,
  onResolved,
  onChange,
  multiple = isMultiple(field),
  ...input
}: Props) {
  const depends = !scope && !!field.rules?.filter?.fieldId;
  const blocked = depends && isEmpty(filterValue);
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const resolution = useContext(ReferenceResolutionContext);
  // 键中保留联动来源，旧请求完成后只能更新其自身缓存。保留失效选值，由用户决定替换。
  const selectorKey = [
    'bill-reference',
    orgId,
    published,
    field.id,
    field.target,
    field.objectRef,
    field.category,
    scope,
    filterValue,
  ];
  const selected = Array.isArray(value) ? value : value ? [value] : [];
  const ids = selected.map((item) => item.id);
  // 固定引用只有 ID，当前组织默认值也可能缺少编码。历史单据的回显由详情接口负责。
  const incomplete = selected.some(
    (item) =>
      !item.name ||
      (!item.number && (item.name === item.id || (onResolved && field.target !== 'BILL'))),
  );
  const check =
    !!resolution?.resolve &&
    !scope &&
    !blocked &&
    !!ids.length &&
    ((depends && !disabled) || (incomplete && (!disabled || !!onResolved)));
  const resolve = useQuery({
    queryKey: [...selectorKey, 'labels', ids],
    enabled: check,
    queryFn: () => resolution!.resolve!(field.id, filterValue, ids),
    meta: { errorPresentation: 'local' },
  });
  const current =
    !published && incomplete && ids[0] === 'preview'
      ? [sampleReference(field)]
      : check && !resolve.isError
        ? resolve.data
        : undefined;
  const resolved = incomplete && !multiple && !resolve.isFetching ? current?.[0] : undefined;
  useEffect(() => {
    if (resolved) onResolved?.(resolved);
  }, [resolved, onResolved]);
  const invalid =
    !disabled && ids.length > 0 && (blocked || (current && current.length !== ids.length));
  const error = check && resolve.isError;
  // 候选已不可见时禁用缓存中的名称和属性，保留标识以便主动清除或改选。
  const visible = selected.map((item) => {
    if (error) return { id: item.id, name: '引用加载失败' };
    if (current)
      return current.find((option) => option.id === item.id) ?? { id: item.id, name: '引用已失效' };
    if (blocked && !disabled) return { id: item.id, name: '引用已失效' };
    if (!item.name && check) return { id: item.id, name: '加载中…' };
    return item;
  });
  return (
    <>
      <RefSelector<BillOption>
        {...input}
        value={multiple ? visible : (visible[0] ?? null)}
        onChange={(next) => {
          // 单选确认原标识不算值改变。不能将失效占位或同一记录的最新属性覆盖到手填快照。
          if (multiple || Array.isArray(next) || next?.id !== ids[0]) onChange?.(next);
        }}
        disabled={disabled || (blocked && !ids.length)}
        mode={multiple ? 'multiple' : 'default'}
        modalTitle={'选择' + (title || field.name)}
        selectorKey={selectorKey}
        fieldNames={{ key: 'id', label: 'name' }}
        columns={referenceColumns(field)}
        displayRender={(item) => referenceLabel(field, item)}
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
              : { records: [sampleReference(field)], total: 1 }
        }
      />
      {invalid && <span role="alert">当前选择已失效或不符合筛选条件，请重新选择</span>}
      {error && <span role="alert">暂时无法核对当前选择</span>}
    </>
  );
}
