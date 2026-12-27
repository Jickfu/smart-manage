import { useEffect } from 'react';
import { createStore } from 'zustand/vanilla';

// 工作台同一公告只有一个编辑页签。跨页只共享有未保存修改的 ID，表单和版本仍由编辑页持有。
const editingIds = createStore<string[]>(() => []);

export function useBroadcastDraft(id: string | undefined, editing: boolean) {
  useEffect(() => {
    if (!id || !editing) return;
    editingIds.setState((ids) => [...ids, id], true);
    return () => editingIds.setState((ids) => ids.filter((key) => key !== id), true);
  }, [id, editing]);
}

export const hasUnsavedDraft = (id: string) => editingIds.getState().includes(id);
