import type { TemplateSource } from './templateApi';
import type { Revision } from './types';

export const billDesignKeys = {
  all: ['sys', 'billDesign'] as const,
  list: () => [...billDesignKeys.all, 'list'] as const,
  catalog: () => [...billDesignKeys.all, 'catalog'] as const,
  evolution: (revision: Revision, samples: boolean) =>
    [...billDesignKeys.all, 'evolution', revision, samples] as const,
  history: (key: string) => [...billDesignKeys.all, 'history', key] as const,
  historyPreview: (key: string, sourceVersion: number, draftVersion?: number) =>
    [...billDesignKeys.history(key), sourceVersion, draftVersion] as const,
  receipts: (key: string) => [...billDesignKeys.all, 'receipts', key] as const,
  templates: () => [...billDesignKeys.all, 'templates'] as const,
  copySources: () => [...billDesignKeys.all, 'copySources'] as const,
  source: (source: TemplateSource) => [...billDesignKeys.all, 'source', source] as const,
  review: (revision: Revision) => [...billDesignKeys.all, 'review', revision] as const,
  detail: (objectKey: string) => [...billDesignKeys.all, 'detail', objectKey] as const,
  fieldAccess: (objectKey: string) => [...billDesignKeys.all, 'fieldAccess', objectKey] as const,
};
