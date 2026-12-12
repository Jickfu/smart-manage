import { useCallback, useMemo, useState } from 'react';
import type { Key } from 'react';

/** 记录集合包含跨页选择快照，不能把缺失记录误认为单选。 */
export function deriveListSelection<RecordType extends { id: string }>(
  records: readonly RecordType[],
  selectedRowKeys: readonly Key[],
) {
  const selectedKeys = new Set(selectedRowKeys);
  const selectedRecords = records.filter((record) => selectedKeys.has(record.id));
  return {
    selectedIds: selectedRowKeys.map(String),
    selectedRecords,
    singleSelectedRecord: selectedRowKeys.length === 1 ? selectedRecords[0] : undefined,
  };
}

interface SelectionScope {
  key: string;
  total?: number;
  updatedAt: number;
  blocked: boolean;
}

/** 只保留已选记录。切换查询、资源被拒绝或有效总数变化时丢弃失效快照。 */
export function useListSelection<RecordType extends { id: string }>(
  records: readonly RecordType[],
  scope: SelectionScope,
) {
  const [snapshot, setSnapshot] = useState<{
    scope: SelectionScope;
    records: RecordType[];
  }>();
  if (
    snapshot &&
    (snapshot.scope.key !== scope.key ||
      scope.blocked ||
      scope.total === 0 ||
      (scope.total !== undefined &&
        snapshot.scope.total !== undefined &&
        snapshot.scope.total !== scope.total))
  ) {
    setSnapshot(undefined);
  } else if (
    snapshot &&
    scope.total !== undefined &&
    scope.updatedAt !== snapshot.scope.updatedAt
  ) {
    // 仅在当前页请求完成后合并选中行，避免翻页时退回旧版本。行对象可能由页面每次渲染重新构造。
    const current = new Map(records.map((record) => [record.id, record]));
    setSnapshot({
      scope,
      records: snapshot.records.map((record) => current.get(record.id) ?? record),
    });
  }
  const clearSelection = useCallback(() => setSnapshot(undefined), []);
  const selection = useMemo(() => {
    const selectedRecords = snapshot?.records ?? [];
    const selectedRowKeys = selectedRecords.map((record) => record.id);
    return { selectedRowKeys, ...deriveListSelection(selectedRecords, selectedRowKeys) };
  }, [snapshot]);
  const setSelectedRowKeys = (keys: Key[]) => {
    if (!keys.length) return clearSelection();
    // 缓存回显期间可以追加勾选，但不能用旧行或暂时缺失的总数覆盖上次有效响应。
    const candidates = new Map(
      [...records, ...selection.selectedRecords].map((record) => [record.id, record]),
    );
    setSnapshot({
      scope: scope.total === undefined && snapshot ? snapshot.scope : scope,
      records: keys.flatMap((key) => candidates.get(String(key)) ?? []),
    });
  };
  // 删除成功项改变总数，刷新后只保留明确失败项，不恢复已删除或结果未知的记录。
  const retainFailed = (ids: string[]) => {
    const failed = new Set(ids);
    const remaining = selection.selectedRecords.filter((record) => failed.has(record.id));
    // 刷新可能先于或晚于 React 的列表更新，保留原响应时间，待新响应重建总数和版本。
    setSnapshot(
      remaining.length ? { scope: { ...scope, total: undefined }, records: remaining } : undefined,
    );
  };
  return { ...selection, setSelectedRowKeys, clearSelection, retainFailed };
}
