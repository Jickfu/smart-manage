import { useContext, useEffect, useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { BillEventContext } from './billEventContext';
import RefSelector from '@/domain/common/component/RefSelector';
import { useUserStore } from '@/stores/user';
import { billApi } from './api';
import { referenceExamplePage } from './billSample';
import {
  isMultiple,
  isEmpty,
  referenceLabel,
  referenceOption,
  referencePropertyLabel,
} from './billValues';
import { matchesSelection, missingSelectionInput } from './referenceSelection';
import { ReferenceResolutionContext } from './referenceResolution';
import type {
  BillDefinition,
  BillField,
  BillOption,
  BillRow,
  BillVersion,
  MasterDataTree,
} from './types';
import { ALL_NODES, masterTree, useMasterTree, useTreeRange } from './masterTree';

interface Props {
  definition?: BillDefinition;
  id?: string;
  rowIndex?: number;
  field: BillField;
  published?: BillVersion;
  title?: string;
  disabled?: boolean;
  placeholder?: string;
  filterValue?: unknown;
  previous?: BillRow;
  scope?: 'LIST';
  multiple?: boolean;
  value?: BillOption | BillOption[] | null;
  onChange?: (value: BillOption | BillOption[] | null) => void;
  onResolved?: (option: BillOption) => void;
  onConfirm?: (records: readonly BillOption[]) => boolean | Promise<boolean>;
}

function referenceColumns(field: BillField, tree?: MasterDataTree) {
  const target = field.objectRef;
  const master = tree?.objectKind === 'MASTER_DATA';
  const extras: MasterDataTree['columns'] = master ? tree.columns : (target?.properties ?? []);
  // 名称字段也可作为带出属性，已单独选为列时沿用业务标题，不再重复显示“名称”。
  const showName =
    master ||
    !target ||
    (target.nameFieldId &&
      !target.properties.some((property) => property.id === 'field:' + target.nameFieldId));
  return [
    // 业务对象可能只有单号一列，用单号吸收剩余宽度。其他引用始终有名称列。
    {
      title: target && !master ? '单据编号' : '编码',
      dataIndex: 'number',
      width: !target || master ? 160 : undefined,
    },
    ...(showName
      ? [{ title: '名称', dataIndex: 'name', width: target && !master ? 180 : undefined }]
      : []),
    ...extras.map(({ id, name, type, options }) => ({
      title: name,
      dataIndex: id,
      width: 160,
      render: (_text: unknown, item: BillOption) =>
        referencePropertyLabel(field, id, item.properties?.[id], type, options),
    })),
  ];
}

export default function BillReferenceInput({
  definition,
  field,
  rowIndex,
  published,
  scope,
  value,
  filterValue,
  previous,
  title,
  disabled,
  onResolved,
  onChange,
  multiple = isMultiple(field),
  ...input
}: Props) {
  const notify = useContext(BillEventContext);
  const depends =
    !scope &&
    !!(field.rules?.filter?.fieldId || field.rules?.selectionInputs || field.rules?.selection);
  const missing = missingSelectionInput(field, filterValue, !!scope);
  const source =
    missing &&
    definition?.entities.flatMap((entity) => entity.fields).find((item) => item.id === missing);
  const prompt = missing
    ? (scope ? '请先设置唯一查询值 · ' : '请先填写') + (source ? source.name : '关联字段')
    : undefined;
  const blocked = !!missing || (depends && isEmpty(filterValue));
  const userId = useUserStore((state) => state.userInfo?.id);
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const resolution = useContext(ReferenceResolutionContext);
  // 单据体可能有大量引用单元格，只在打开选择弹框时读取该来源字段可用的树和列。
  const examples = published ? undefined : resolution?.examples?.get(field.id);
  const business = !!published && !blocked && field.target === 'BILL';
  const tree = useMasterTree(published, false, {
    fieldId: field.id,
    list: scope === 'LIST',
    filterValue,
  });
  const nodes = tree.data?.nodes;
  const data = useMemo(() => (nodes ? masterTree(nodes) : undefined), [nodes]);
  const structure = business ? tree.data?.structure : undefined;
  const range = useTreeRange(structure, nodes);
  const hasTree = business && (structure !== 'FLAT' || tree.fetching || !!tree.error);
  const simpleMode = multiple ? 'multiple' : 'default';
  const treeMode = multiple ? 'tree-table-multiple' : 'tree-table';
  // 键中保留联动来源，旧请求完成后只能更新其自身缓存。保留失效选值，由用户决定替换。
  const selectorKey = [
    'bill-reference',
    userId,
    orgId,
    published,
    field.id,
    field.target,
    field.objectRef,
    field.category,
    examples,
    scope,
    filterValue,
  ];
  const selected = Array.isArray(value) ? value : value ? [value] : [];
  const ids = selected.map((item) => item.id);
  // 后台页签刷新详情时，停用状态可能已变化。只更新原行、原条件下的展示，不能改写编辑快照。
  const retained = new Map<string, BillOption>();
  if (previous && !blocked) {
    const prior = previous.values[field.key];
    for (const id of Array.isArray(prior) ? prior : [prior]) {
      if (typeof id !== 'string') continue;
      const key = multiple ? field.key + '.' + id : field.key;
      if (previous.labels?.[key + '.disabled'] === 'true') {
        retained.set(id, referenceOption(field, previous, id));
      }
    }
  }
  const checkIds = ids.filter((id) => !retained.has(id));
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
    !!checkIds.length &&
    ((!disabled && (depends || selected.some((item) => item.disabled))) ||
      (incomplete && (!disabled || !!onResolved)));
  const resolve = useQuery({
    queryKey: [...selectorKey, 'labels', checkIds],
    enabled: check,
    queryFn: () => resolution!.resolve!(field.id, filterValue, checkIds),
    meta: { errorPresentation: 'local' },
  });
  // 预览和正式编辑共用已选项的失效提示。只核对本地样例，不改写原选值或已手填的字段。
  const preview =
    !scope &&
    !disabled &&
    !blocked &&
    checkIds.length &&
    examples &&
    definition &&
    field.rules?.selection
      ? examples.filter(
          (option) =>
            checkIds.includes(option.id) &&
            matchesSelection(
              field,
              option,
              definition,
              (filterValue ?? {}) as Record<string, unknown>,
            ),
        )
      : undefined;
  const current = check && !resolve.isError ? resolve.data : preview;
  // 预览复制只带标识。按目标字段补齐样例，不能把草稿中的固定 ID 误当作样例。
  const resolved =
    incomplete && !multiple && !blocked && !resolve.isFetching
      ? current
        ? current[0]
        : examples?.find((option) => option.id === ids[0])
      : undefined;
  useEffect(() => {
    if (resolved) onResolved?.(resolved);
  }, [resolved, onResolved]);
  const invalid =
    !disabled &&
    !scope &&
    ids.length > 0 &&
    (blocked || (current && current.length !== checkIds.length));
  const error = check && resolve.isError;
  // 候选已不可见时禁用缓存中的名称和属性，保留标识以便主动清除或改选。
  const visible = selected.map((item) => {
    const historical = retained.get(item.id);
    if (historical) return historical;
    if (error) return { id: item.id, name: '引用加载失败' };
    if (current)
      return current.find((option) => option.id === item.id) ?? { id: item.id, name: '引用已失效' };
    if (blocked && !disabled && !scope) return { id: item.id, name: '引用已失效' };
    if (!item.name && check) return { id: item.id, name: '加载中…' };
    if (examples && (!item.name || !item.number))
      return examples.find((option) => option.id === item.id) ?? item;
    return item;
  });
  return (
    <>
      <RefSelector<BillOption>
        {...input}
        placeholder={prompt ?? input.placeholder}
        value={multiple ? visible : (visible[0] ?? null)}
        beforeOpen={
          scope
            ? undefined
            : () => notify({ event: 'form.beforeReference', triggerId: field.id, rowIndex })
        }
        onChange={(next) => {
          // 单选确认原标识不算值改变。不能将失效占位或同一记录的最新属性覆盖到手填快照。
          if (multiple || Array.isArray(next) || next?.id !== ids[0]) onChange?.(next);
          // 清空仅触发值改变，回显和异步解析不经过确认入口。
          if (!scope && next)
            notify({ event: 'form.afterReference', triggerId: field.id, rowIndex });
        }}
        disabled={disabled || (blocked && !ids.length)}
        mode={hasTree ? treeMode : simpleMode}
        // 公共选择器在打开时重置树定位，随后按最新同行条件重查节点。
        onOpen={business ? tree.reload : undefined}
        treeState={
          business
            ? { loading: tree.loading || tree.fetching, error: tree.error, onRetry: tree.reload }
            : undefined
        }
        defaultTreeKey={hasTree ? ALL_NODES : undefined}
        treeData={hasTree ? data : undefined}
        treeFooter={hasTree ? range.footer : undefined}
        modalTitle={'选择' + (title || field.name)}
        selectorKey={hasTree ? [...selectorKey, ...range.key] : selectorKey}
        fieldNames={{ key: 'id', label: 'name' }}
        columns={referenceColumns(field, business ? tree.data : undefined)}
        displayRender={(item) => referenceLabel(field, item)}
        fetchFn={async ({ pageNum, pageSize, keyword, parentId }) =>
          blocked
            ? { records: [], total: 0 }
            : published
              ? billApi.referenceOptions(published, field.id, {
                  pageNum,
                  pageSize,
                  keyword,
                  ...range.range(parentId),
                  scope,
                  filterValue,
                })
              : referenceExamplePage(
                  field,
                  examples,
                  pageNum,
                  pageSize,
                  keyword,
                  definition,
                  filterValue,
                  scope,
                  resolution?.examples,
                )
        }
      />
      {invalid && <span role="alert">当前选择已失效或不符合筛选条件，请重新选择</span>}
      {error && <span role="alert">暂时无法核对当前选择</span>}
    </>
  );
}
