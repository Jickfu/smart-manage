import type { TemplateSource } from './templateApi';
import type { Revision } from './types';

export const billDesignKeys = {
  all: ['sys', 'billDesign'] as const,
  list: () => [...billDesignKeys.all, 'list'] as const,
  catalog: () => [...billDesignKeys.all, 'catalog'] as const,
  templates: () => [...billDesignKeys.all, 'templates'] as const,
  copySources: () => [...billDesignKeys.all, 'copySources'] as const,
  source: (source: TemplateSource) => [...billDesignKeys.all, 'source', source] as const,
  review: (revision: Revision) => [...billDesignKeys.all, 'review', revision] as const,
  detail: (objectKey: string) => [...billDesignKeys.all, 'detail', objectKey] as const,
  fieldAccess: (objectKey: string) => [...billDesignKeys.all, 'fieldAccess', objectKey] as const,
};
