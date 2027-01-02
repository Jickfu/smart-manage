import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { billObjectApi } from '../billObject/api';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectDetail, BillObjectSummary } from '../billObject/types';
import { eligible } from './routes';
import { designFor, type Design } from './ruleVersion';
import type { RuleDetail } from './types';

function useObjectDetail(objects: BillObjectSummary[], role: 'source' | 'target', key?: string) {
  const selected = objects.find((item) => item.objectKey === key && eligible(item, role));
  return useQuery({
    queryKey: billObjectKeys.detail(selected?.objectKey ?? '', selected?.version ?? 0),
    queryFn: ({ signal }) => billObjectApi.detail(selected!.objectKey, signal),
    enabled: !!selected,
    meta: { errorPresentation: 'local-initial' },
  });
}

interface Selection {
  source?: BillObjectSummary | BillObjectDetail;
  target?: BillObjectSummary | BillObjectDetail;
}

export function useRuleDesign(
  detail: RuleDetail | undefined,
  objects: BillObjectSummary[],
  initialSource?: BillObjectSummary,
) {
  const [selection, select] = useState<Selection>();
  const [draft, setDraft] = useState<Design>();
  const [revision, setRevision] = useState(0);
  const sourceKey = detail?.sourceKey ?? (selection ? selection.source : initialSource)?.objectKey;
  const targetKey = detail?.targetKey ?? selection?.target?.objectKey;
  const from = useObjectDetail(objects, 'source', sourceKey);
  const to = useObjectDetail(objects, 'target', targetKey);
  const loading = isInitialQueryPending(from, to);
  const error = getBlockingQueryError(from) ?? getBlockingQueryError(to);
  const source =
    from.isEnabled && !error && from.data && eligible(from.data, 'source') ? from.data : undefined;
  const target =
    to.isEnabled && !error && to.data && eligible(to.data, 'target') ? to.data : undefined;
  const saved = useMemo(
    () =>
      detail
        ? { rule: detail.rule, source: detail.sourceSnapshot, target: detail.targetSnapshot }
        : undefined,
    [detail],
  );
  // 从首次呈现字段清单起锁定两端定义，后台刷新只能触发版本对照，不能静默改绑。
  if (!draft && !detail && source && target) setDraft(designFor(source, target));
  const design = draft ?? saved;
  const unavailable = Boolean(!loading && ((sourceKey && !source) || (targetKey && !target)));
  const stale = !!(
    design &&
    source &&
    target &&
    (design.source.version !== source.version || design.target.version !== target.version)
  );
  return {
    design,
    source,
    target,
    stale,
    unavailable,
    revision,
    loading,
    error,
    select,
    update(next: Design) {
      setDraft(next);
      setRevision((value) => value + 1);
    },
    clear() {
      select({});
      setDraft(undefined);
    },
    refresh() {
      if (from.isEnabled) void from.refetch();
      if (to.isEnabled) void to.refetch();
    },
  };
}
