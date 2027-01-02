import { validPublishedKey } from '@/domain/common/registry/publishedIdentity';
import { validTable } from '../../delivery/validTable';
import type { Action, Choice, PlanForm, ReleaseMode, ReleaseResource } from './types';

type Scope = Pick<PlanForm, 'application' | 'mode' | 'target'>;
export type ResourceOption = ReleaseResource & { identity: string; objectKind?: 'MASTER_DATA' };
export const modeNames = { COPY: '复制应用', PUBLISH: '协同发布' };
export const statusNames = {
  DRAFT: '草稿',
  CHECKED: '预检通过',
  SUCCESS: '已完成',
  FAILED: '执行失败',
};
export const actionNames = {
  COPY: '复制',
  SHARE: '共享原资料',
  REPLACE: '替换资料',
  PUBLISH: '发布草稿',
  REBIND: '重绑发布版',
};

export const identity = ({ kind, key }: Pick<Choice, 'kind' | 'key'>) => kind + ':' + key;

export function resourceOptions(items: ReleaseResource[]): ResourceOption[] {
  return items.map((item) => ({
    ...item,
    identity: identity(item),
    objectKind: item.master ? 'MASTER_DATA' : undefined,
  }));
}

export function actionsFor(mode: ReleaseMode, item: ReleaseResource): [Action, ...Action[]] {
  if (mode === 'COPY') return item.master ? ['COPY', 'SHARE', 'REPLACE'] : ['COPY'];
  if (item.kind === 'FLOW' || (!item.changed && item.version > 0)) return ['REBIND'];
  return item.version > 0 ? ['PUBLISH', 'REBIND'] : ['PUBLISH'];
}

function suggestedNames(scope: Scope, item: ReleaseResource) {
  const [domain, app] = scope.target.split('.');
  const [oldDomain, oldApp] = scope.application.split('.');
  const prefix = 't_' + oldDomain + '_';
  const tables: Record<string, string> = {};
  for (const [entity, table] of Object.entries(item.tables)) {
    const appPrefix = prefix + oldApp + '_';
    const sourcePrefix = table.startsWith(appPrefix) ? appPrefix : prefix;
    const suffix = table.startsWith(sourcePrefix) ? table.slice(sourcePrefix.length) : table;
    tables[entity] = app ? 't_' + domain + '_' + app + '_' + suffix : '';
  }
  let targetKey = '';
  if (app) {
    switch (item.kind) {
      case 'HOME':
        targetKey = scope.target;
        break;
      case 'FLOW':
      case 'RULE':
        targetKey = app + '_' + item.key.replace(/[^A-Za-z0-9_]/g, '_');
        break;
      default:
        targetKey = scope.target + '.' + item.key.split('.').at(-1);
    }
  }
  return { tables, targetKey };
}

export function choiceFor(scope: Scope, item: ReleaseResource, action: Action): Choice {
  const { kind, key } = item;
  switch (action) {
    case 'COPY':
      return { kind, key, action, ...suggestedNames(scope, item) };
    case 'SHARE':
    case 'REPLACE':
      return { kind, key, action, targetKey: action === 'SHARE' ? key : '', tables: {} };
    default:
      return { kind, key, action, targetKey: key, tables: item.tables };
  }
}

// 修改目标时只更新沿用原建议的映射，避免重写已经确认的表名和流程编码。
export function retarget(scope: Scope, target: string, items: Choice[], options: ResourceOption[]) {
  const resources = new Map(options.map((item) => [item.identity, item]));
  return items.map((item) => {
    const resource = resources.get(identity(item));
    if (!resource || item.action !== 'COPY') return item;
    const suggested = suggestedNames(scope, resource);
    const next = suggestedNames({ ...scope, target }, resource);
    const tables = { ...item.tables };
    for (const [entity, name] of Object.entries(next.tables)) {
      if (tables[entity] === suggested.tables[entity]) tables[entity] = name;
    }
    return {
      ...item,
      tables,
      targetKey:
        item.kind === 'HOME' || item.targetKey === suggested.targetKey
          ? next.targetKey
          : item.targetKey,
    };
  });
}

/** 显式选择草稿才发布。联动带入的已有资源默认重绑，让预检指出未决草稿。 */
export function choose(
  scope: Scope,
  options: ResourceOption[],
  selected: string[],
  existing: Choice[] = [],
  actionChange?: Choice,
) {
  const sources = new Map(options.map((item) => [item.identity, item]));
  const previous = new Map(existing.map((item) => [identity(item), item]));
  const result = new Map<string, Choice>();
  const pending: Choice[] = [];
  const add = (key: string, explicit = false) => {
    if (result.has(key)) return;
    const resource = sources.get(key);
    let item = actionChange && identity(actionChange) === key ? actionChange : previous.get(key);
    if (!item && resource) {
      const actions = actionsFor(scope.mode, resource);
      const action = !explicit && actions.includes('REBIND') ? 'REBIND' : actions[0];
      item = choiceFor(scope, resource, action);
    }
    if (item) {
      result.set(key, item);
      pending.push(item);
    }
  };
  for (const key of selected) add(key, true);
  // 新选草稿或将已选依赖从重绑改为发布时，建议重绑已发布的下游（例如单据 → 报表 → 首页）。
  // 这些影响项允许用户移除，不等同于下面必须同时带入的正向依赖。
  if (scope.mode === 'PUBLISH') {
    const affected = new Set(
      selected.filter(
        (key) =>
          previous.get(key)?.action !== 'PUBLISH' &&
          result.get(key)?.action === 'PUBLISH' &&
          sources.get(key)?.changed,
      ),
    );
    for (const key of affected) {
      for (const related of options) {
        if (related.version > 0 && related.dependencies.includes(key)) {
          affected.add(related.identity);
          add(related.identity);
        }
      }
    }
  }
  // 外部依赖由服务端核验。共享或替换资料的内部依赖不用在新应用复制。
  for (const item of pending) {
    if (item.action === 'SHARE' || item.action === 'REPLACE') continue;
    for (const dependency of sources.get(identity(item))?.dependencies ?? []) add(dependency);
  }
  return [...result.values()];
}

/** 目录中的实体可能在保存计划后增删。复制时按实体保留已填表名，发布时始终沿用来源。 */
export function syncEntityTables(scope: Scope, options: ResourceOption[], choices: Choice[]) {
  const sources = new Map(options.map((item) => [item.identity, item]));
  let changed = false;
  const items = choices.map((choice) => {
    const source = sources.get(identity(choice));
    if (!source || choice.action === 'SHARE' || choice.action === 'REPLACE') return choice;
    const copy = choice.action === 'COPY';
    const entities = Object.keys(source.tables);
    if (
      entities.length === Object.keys(choice.tables).length &&
      entities.every(
        (id) =>
          Object.hasOwn(choice.tables, id) && (copy || choice.tables[id] === source.tables[id]),
      )
    )
      return choice;
    changed = true;
    if (!copy) return { ...choice, tables: source.tables };
    const tables = suggestedNames(scope, source).tables;
    // 只保留仍存在的实体映射。新增实体使用建议值，已删除实体不再写回计划。
    for (const [id, table] of Object.entries(choice.tables)) {
      if (Object.hasOwn(tables, id)) tables[id] = table;
    }
    return { ...choice, tables };
  });
  return changed ? items : undefined;
}

export function initialSelection(scope: Scope, options: ResourceOption[], origin?: string) {
  const selected = options.filter(
    (item) => scope.mode === 'COPY' || (origin ? item.identity === origin : item.changed),
  );
  return choose(
    scope,
    options,
    selected.map((item) => item.identity),
  );
}

export function mappingIssue(form: PlanForm) {
  if (!form.items.length) return '请至少选择一项资源';
  if (form.items.length > 100) return '每个计划最多包含100项资源，请调整选择范围';
  if (form.mode !== 'COPY') return;
  if (form.target === form.application) return '目标应用不能与来源应用相同';
  if (!form.items.some((item) => item.action === 'COPY')) return '请至少选择一项需要复制的资源';
  const domain = form.target.split('.')[0];
  const prefix = 't_' + domain + '_';
  const names = new Set<string>();
  const targets = new Set<string>();
  for (const item of form.items) {
    const { kind, key, targetKey } = item;
    if (!targetKey.trim()) return '请填写 ' + key + ' 的目标编码';
    if (item.action !== 'COPY') continue;
    if (key === targetKey) return key + ' 需要重新指定目标编码';
    const page = kind === 'BILL' || kind === 'REPORT';
    const target = (page ? 'PAGE' : kind) + ':' + targetKey;
    if (targets.has(target)) return '目标编码重复，请调整 ' + targetKey;
    targets.add(target);
    if (kind === 'RULE' && !/^[a-z][A-Za-z0-9_]{0,63}$/.test(targetKey))
      return key + ' 的目标规则编码须以小写字母开头，只能包含字母、数字或下划线，最多64位';
    if (kind === 'FLOW' && !/^[a-z][A-Za-z0-9_]{0,79}$/.test(targetKey))
      return key + ' 的目标流程编码须以小写字母开头，只能包含字母、数字或下划线，最多80位';
    if ((page || kind === 'PRINT') && !targetKey.startsWith(form.target + '.'))
      return key + ' 的目标编码须以 ' + form.target + '. 开头';
    if ((page || kind === 'PRINT') && !validPublishedKey(targetKey))
      return (
        key +
        ' 的目标末段编码须以小写字母开头，用单个下划线分隔小写字母和数字，最多30位，不可使用保留名'
      );
    for (const table of Object.values(item.tables)) {
      if (!validTable(domain, table))
        return (
          key + ' 的目标表名须以 ' + prefix + ' 开头，只能包含小写字母、数字或下划线，最多50位'
        );
      if (names.has(table)) return '目标表名重复，请调整 ' + table;
      names.add(table);
    }
  }
}
