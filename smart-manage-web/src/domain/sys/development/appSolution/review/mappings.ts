import type { Mapping, Review, Settings } from './types';

export function identity(reference: Pick<Mapping, 'kind' | 'number'>) {
  return reference.kind + ':' + reference.number;
}

/** 同编码建议不等于已选。原映射失效时，页签计数和表格筛选都应继续提示。 */
export function mappingState(review: Review, settings: Settings) {
  const selected = new Map(
    settings.mappings.map((mapping) => [identity(mapping), mapping.targetId]),
  );
  const verified = new Map(
    review.settings.mappings.map((mapping) => [identity(mapping), mapping.targetId]),
  );
  const pending = review.references.filter((reference) => {
    const id = selected.get(identity(reference));
    return !id || (id === verified.get(identity(reference)) && !reference.targetName);
  });
  return { selected, verified, pending };
}
