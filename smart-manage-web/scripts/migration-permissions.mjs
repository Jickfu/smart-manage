import { readFileSync } from 'node:fs';
import { basename } from 'node:path';

const permission = /^'([a-z][a-z0-9-]*(?::[A-Za-z][A-Za-z0-9-]*){2,})'$/;
const prefix = /^[a-z][a-z0-9-]*(?::[A-Za-z][A-Za-z0-9-]*)+:$/;
const insert = /^INSERT INTO (?:public\.)?t_sys_permission(?:\(([\w,]+)\)VALUES| VALUES)\((.+)\)$/i;
const rename =
  /^UPDATE (?:public\.)?t_sys_permission SET number=replace\(number,'([^']+)','([^']+)'\)(?:,update_time=CURRENT_TIMESTAMP,version=version\+1 )?WHERE feature_id=(\d+) AND source='([^']+)' AND number LIKE '([^']+)'$/i;

// 只保留权限字面量和前缀所需的文本，避免把注释、函数体和字符串中的分号当作迁移语句。
function statements(sql) {
  return sql
    .replace(
      /--[^\r\n]*|\/\*[\s\S]*?\*\/|(\$(?:[a-zA-Z_]\w*)?\$)[\s\S]*?\1|'(?:''|[^'])*'|"(?:""|[^"])*"/g,
      (token) => {
        if (!token.startsWith("'") && !token.startsWith('"')) return ' ';
        return /^['"][\w:%-]+['"]$/.test(token) ? token : "''";
      },
    )
    .replace(/\s+/g, ' ')
    .replace(/\s*([(),=+])\s*/g, '$1')
    .split(';');
}

function addPermissions(catalog, [, fields, rows]) {
  // 未列出字段的基线 INSERT 中 number、feature_id、source 分别是第 3、9、11 列。
  const columns = fields?.toLowerCase().split(',');
  for (const row of rows.split('),(')) {
    const values = row.split(',');
    const number = values[columns?.indexOf('number') ?? 2]?.match(permission)?.[1];
    if (!number) continue;
    const source = values[columns?.indexOf('source') ?? 10] ?? "'SYSTEM'";
    catalog.set(number, source === "'SYSTEM'" ? values[columns?.indexOf('feature_id') ?? 8] : null);
  }
}

function renamePermissions(catalog, [, before, after, feature, source, pattern]) {
  if (
    !prefix.test(before) ||
    !prefix.test(after) ||
    source !== 'SYSTEM' ||
    pattern !== before + '%'
  ) {
    return;
  }
  for (const [number, owner] of [...catalog]) {
    if (owner !== feature || !number.startsWith(before)) continue;
    catalog.delete(number);
    catalog.set(number.replaceAll(before, after), owner);
  }
}

export function migrationPermissions(paths, read = (path) => readFileSync(path, 'utf8')) {
  const catalog = new Map();
  const ordered = paths.toSorted((left, right) =>
    basename(left).localeCompare(basename(right), 'en', { numeric: true }),
  );
  for (const path of ordered) {
    for (const raw of statements(read(path))) {
      const statement = raw.trim();
      const added = statement.match(insert);
      if (added) addPermissions(catalog, added);
      const changed = statement.match(rename);
      if (changed) renamePermissions(catalog, changed);
    }
  }
  return new Set(catalog.keys());
}
