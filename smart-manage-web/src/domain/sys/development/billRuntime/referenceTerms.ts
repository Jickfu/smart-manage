import type { ReferenceGroup, ReferenceSelection, ReferenceTerm } from './fieldTypes';

/** 预览、依赖图和字段删除共用同一遍历，前提条件左侧指向本单，分支条件左侧指向候选属性。 */
export function visitSelection(
  selection: ReferenceSelection | null | undefined,
  visit: (term: ReferenceTerm, prerequisite: boolean) => void,
) {
  function walk(group?: ReferenceGroup | null, prerequisite = false) {
    group?.conditions.forEach((term) => visit(term, prerequisite));
    group?.groups?.forEach((child) => walk(child, prerequisite));
  }
  walk(selection?.base);
  for (const branch of selection?.branches ?? []) {
    walk(branch.when, true);
    walk(branch.thenGroup);
    walk(branch.elseGroup);
  }
}

export function selectionSources(selection?: ReferenceSelection | null) {
  const sources: { fieldId: string; property?: string | null }[] = [];
  visitSelection(selection, (term, prerequisite) => {
    if (prerequisite) sources.push({ fieldId: term.attribute });
    if (term.fieldId) sources.push({ fieldId: term.fieldId, property: term.property });
  });
  return sources;
}
