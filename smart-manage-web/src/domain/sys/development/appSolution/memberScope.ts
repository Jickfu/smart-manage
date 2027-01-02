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

function externalPreparation(code: boolean, target?: Resource) {
  if (code) return '目标环境部署代码单据';
  if (target) return '加入本方案或在目标环境先行发布';
  return '目标环境提供可引用的对象';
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
        preparation: externalPreparation(scope === 'code', target),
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
  ) => ({
    ...row,
    previous: detail.previousVersions[memberKey(row)],
    changes,
  });
  const members = scope.rows.map((row) =>
    describe(row, row.changed ? ['草稿不交付', row.reason] : [row.reason]),
  );
  if (directory?.homeVersion) {
    members.push(
      describe(
        {
          kind: 'HOME',
          key: detail.application,
          name: '应用首页',
          version: directory.homeVersion,
        },
        [
          '随目录带入',
          directory.homeReports?.length
            ? '引用报表 ' + directory.homeReports.join('、')
            : '未配置卡片',
        ],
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
