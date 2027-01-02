import { memberKey, resourceDependencies, type Resource } from './members';
import type { Detail, Directory } from './types';
import { resourceName, type ResourceType } from '../delivery/resources';

type Referrer = Resource | Directory['menus'][number];

type ExternalUse = {
  key: string;
  name?: string;
  usedBy: Referrer;
  preparation: string;
};

/** 同一成员多次引用只展示一次。只有当前引用方中存在同名项时才补充其业务身份。 */
function referrerNames(items: Referrer[]) {
  const unique = new Map<string, Referrer>();
  const counts = new Map<string, number>();
  for (const item of items) {
    const identity = 'number' in item ? 'MENU:' + item.number : memberKey(item);
    if (unique.has(identity)) continue;
    unique.set(identity, item);
    counts.set(item.name, (counts.get(item.name) ?? 0) + 1);
  }
  return [...unique.values()]
    .map((item) => {
      const sameName = counts.get(item.name) !== 1;
      if ('number' in item) {
        return '菜单「' + item.name + '」' + (sameName ? '（' + item.number + '）' : '');
      }
      return sameName ? item.name + '（' + resourceName(item) + ' · ' + item.key + '）' : item.name;
    })
    .join('、');
}

function externalPreparation(row: Resource, code: boolean, target?: Resource) {
  if (code) {
    let action = row.source === row.codeKey ? '来源读取和下推' : '目标创建';
    if (row.kind === 'REPORT') action = '批量报表投影' + (row.rules?.length ? '和计量读取' : '');
    return (
      '目标环境部署代码单据' +
      (row.codeVersion ? ' V' + row.codeVersion : '') +
      '，核对' +
      action +
      '能力'
    );
  }
  if (target?.managedElsewhere)
    return '来源 V' + target.version + '，由其他方案管理，目标环境须先安装或提供对应定义';
  if (target) return '来源 V' + target.version + '，加入本方案或在目标环境先行发布';
  return '目标环境提供可引用的对象';
}

export type Omission = ResourceType & { key: string; name: string; reason: string };

/** 流程可有多个历史版本。对照当前选择展示一次，保留所选版本，不改写续发范围。 */
function omissions(rows: Resource[], options: Resource[]) {
  const current = new Map(rows.map((item) => [memberKey(item), item]));
  const latest = new Map<string, Resource>();
  for (const option of options) {
    const key = memberKey(option);
    if ((latest.get(key)?.version ?? 0) < option.version) latest.set(key, option);
  }
  const omitted: Omission[] = [];
  const newer: string[] = [];
  const newerKeys = new Set<string>();
  for (const [key, item] of latest) {
    const selected = current.get(key);
    let reason;
    if (item.managedElsewhere) reason = '已由其他方案管理，请在原方案中续发或升级';
    else if (!selected) {
      reason = '未选入本方案，可在选择成员时加入 V' + item.version;
      if (item.kind === 'FLOW') {
        const bill = latest.get('BILL:' + item.source);
        reason =
          bill?.workflowEnabled === false
            ? '所属单据未启用审批'
            : '未选入，请核对所属单据和流程版本，最新 V' + item.version;
      }
    } else if (item.kind === 'FLOW' && selected.version < item.version) {
      reason = '保留选定的 V' + selected.version + '，未采用新发布的 V' + item.version;
      newer.push(item.name + ' V' + item.version);
      newerKeys.add(key);
    } else if (item.changed) reason = '新草稿不随包交付，本次采用正式版 V' + item.version;
    if (reason) omitted.push({ ...item, reason });
  }
  return { omitted, newer, newerKeys };
}

/** 方案只保存成员清单。按当前引用关系说明选入依据，换版或移除引用方后同步更新。 */
export function memberScope(rows: Resource[], options: Resource[]) {
  const available = new Map(options.map((item) => [item.identity, item]));
  const included = new Set(rows.map(memberKey));
  const uses = new Map<string, Resource[]>();
  const external: ExternalUse[] = [];
  const members = rows.map((row) => {
    const names = resourceDependencies(row).map(({ key, kind, scope }) => {
      const identity = memberKey({ kind, key });
      const target = available.get(identity);
      const label = target?.name ?? key;
      if (included.has(identity)) {
        const usedBy = uses.get(identity) ?? [];
        usedBy.push(row);
        uses.set(identity, usedBy);
        return label;
      }
      if (scope === 'required') return label + '（缺少成员）';
      external.push({
        key,
        name: target?.name,
        usedBy: row,
        preparation: externalPreparation(row, scope === 'code', target),
      });
      return label + '（包外）';
    });
    return { ...row, dependencies: names.join(row.target ? ' → ' : '、') || '—' };
  });
  return {
    rows: members.map((row) => {
      const users = uses.get(memberKey(row));
      const reason = users ? '依赖带入 · ' + referrerNames(users) : '直接选择';
      return { ...row, reason };
    }),
    external,
    uses,
    ...omissions(rows, options),
  };
}

export type MemberScope = ReturnType<typeof memberScope>;

/** 首页在勾选目录时自动加入，这里只检查原选择中已随方案发布的资源。 */
export function removedPublishedMember(
  current: Resource[],
  next: Resource[],
  versions: Detail['previousVersions'],
) {
  const included = new Set(next.map(memberKey));
  return current.find((item) => versions[memberKey(item)] && !included.has(memberKey(item)));
}

export function publicationMembers(scope: MemberScope, detail: Detail, directory?: Directory) {
  const describe = (
    row: ResourceType & { key: string; name: string; version: number },
    changes: string[],
    review = false,
  ) => ({
    review,
    ...row,
    previous: detail.previousVersions[memberKey(row)],
    changes,
  });
  // 换版和新增依赖的上游引用方需要复核，即使引用方自身仍沿用旧版本。
  const impacted = new Map<string, Set<string>>();
  const pending = new Set(
    scope.rows
      .filter((item) => detail.previousVersions[memberKey(item)] !== item.version)
      .map(memberKey),
  );
  if (detail.latest) {
    for (const changed of pending) {
      for (const user of scope.uses.get(changed) ?? []) {
        const identity = memberKey(user);
        const causes = impacted.get(identity) ?? new Set<string>();
        causes.add(changed);
        impacted.set(identity, causes);
        pending.add(identity);
      }
    }
  }
  const members = scope.rows.map((row) => {
    const changes = row.changed ? ['草稿不交付', row.reason] : [row.reason];
    const causes = impacted.get(memberKey(row));
    if (causes) changes.unshift('受影响，复核依赖 ' + [...causes].join('、'));
    if (row.dependencies !== '—') changes.push('依赖资源 · ' + row.dependencies);
    return describe(row, changes, !!causes || row.changed || scope.newerKeys.has(memberKey(row)));
  });
  if (directory?.homeVersion) {
    const related = directory.homeReports?.filter((key) => pending.has('REPORT:' + key)) ?? [];
    const review = !!detail.latest && related.length > 0;
    members.push(
      describe(
        {
          kind: 'HOME',
          key: detail.application,
          name: '应用首页',
          version: directory.homeVersion,
        },
        [
          review ? '受影响，复核首页卡片' : '随目录带入',
          directory.homeReports?.length
            ? '引用报表 ' + directory.homeReports.join('、')
            : '未配置卡片',
        ],
        review,
      ),
    );
  }
  return members;
}

export function externalReferences(scope: MemberScope, directory?: Directory) {
  // 只有用户选择携带目录时才核对菜单别名指向的包外页面，不能改写未勾选目录时的快照。
  const included = new Set(
    scope.rows.filter((row) => row.kind === 'BILL' || row.kind === 'REPORT').map((row) => row.key),
  );
  const uses = [...scope.external];
  for (const menu of directory?.menus ?? []) {
    const key = menu.objectKey;
    if (!key || included.has(key)) continue;
    uses.push({
      key,
      usedBy: menu,
      preparation: '目标环境提供已发布页面及入口权限',
    });
  }
  // 一个包外对象可能同时被单据引用并作为菜单别名，两种目标条件都要保留。
  const byKey = new Map<string, ExternalUse[]>();
  for (const use of uses) {
    const entries = byKey.get(use.key) ?? [];
    entries.push(use);
    byKey.set(use.key, entries);
  }
  return [...byKey].map(([key, entries]) => ({
    key,
    name: entries[0]?.name,
    usedBy: referrerNames(entries.map((item) => item.usedBy)),
    preparation: [...new Set(entries.map((item) => item.preparation))].join('。'),
  }));
}
