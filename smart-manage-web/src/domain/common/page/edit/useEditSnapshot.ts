import { useState } from 'react';

export interface EditSnapshot {
  editing: boolean;
  changed: boolean;
  capture: () => void;
  release: () => void;
}

/** 草稿字段、关联明细与乐观锁版本必须来自同一份详情，权限和错误仍以实时查询为准。 */
export function useEditSnapshot<T extends object>(latest: T | undefined) {
  const [draft, setDraft] = useState<{ data: T | undefined }>();
  const data = draft ? draft.data : latest;
  return {
    data,
    editing: Boolean(draft),
    changed: Boolean(
      data && latest && 'version' in data && 'version' in latest && data.version !== latest.version,
    ),
    capture: () => setDraft((current) => current ?? { data: latest }),
    release: () => setDraft(undefined),
  };
}
