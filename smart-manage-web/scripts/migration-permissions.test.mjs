// @vitest-environment node
import { expect, it } from 'vitest';
import { migrationPermissions } from './migration-permissions.mjs';

const register =
  'INSERT INTO public.t_sys_permission (id, name, number, feature_id, source) VALUES ' +
  "(1, '列表', 'demo:base:trip:list', 123, 'SYSTEM')," +
  "(2, '详情', 'demo:base:trip:detail', 123, 'SYSTEM')," +
  "(3, '其他功能', 'demo:base:trip:edit', 1234, 'SYSTEM')," +
  "(4, '自定义', 'demo:base:trip:custom', 123, 'CUSTOM');";
const move =
  "UPDATE public.t_sys_permission SET number = replace(number, 'demo:base:trip:', 'demo:office:trip:'), " +
  'update_time = CURRENT_TIMESTAMP, version = version + 1 ' +
  "WHERE feature_id = 123 AND source = 'SYSTEM' AND number LIKE 'demo:base:trip:%';";

function catalog(migrations) {
  return migrationPermissions(Object.keys(migrations), (path) => migrations[path]);
}

it('按版本和语句顺序迁移当前功能的已注册系统权限，删除旧编码且不推导未注册的操作', () => {
  expect(
    catalog({
      'V10__move.sql': move,
      'V2__init.sql': register,
    }),
  ).toEqual(
    new Set([
      'demo:office:trip:list',
      'demo:office:trip:detail',
      'demo:base:trip:edit',
      'demo:base:trip:custom',
    ]),
  );
  expect(catalog({ 'V1__before.sql': move + register })).toEqual(
    catalog({ 'V1__init.sql': register }),
  );
});

it('基线和未指定来源的权限默认随系统迁移，其他表、注释和后续引用不能注册旧编码', () => {
  const sql =
    "INSERT INTO t_sys_permission VALUES (1,'入口', 'demo:base:trip:list',NULL,NULL,NULL,NULL,0,123,NULL);" +
    "INSERT INTO t_sys_permission (id,name,number,feature_id) VALUES (2,'编辑','demo:base:trip:edit',123);" +
    move +
    "SELECT 'demo:base:trip:list';" +
    "INSERT INTO t_sys_menu (id,number) VALUES (3,'demo:base:trip:edit');" +
    '/* ' +
    register +
    ' */';
  expect(catalog({ 'V1__init.sql': sql })).toEqual(
    new Set(['demo:office:trip:list', 'demo:office:trip:edit']),
  );
});

it.each([
  '-- ' + move,
  '/* ' + move + ' */',
  'DO $$ BEGIN ' + move + ' END $$;',
  move.replace('t_sys_permission', 't_sys_menu'),
  move.replace('SET number', 'SET name'),
  move.replace('replace(number', 'replace(name'),
  move.replace('feature_id = 123', 'feature_id = 999'),
  move.replace("'SYSTEM'", "'CUSTOM'"),
  move.replace('trip:%', 'trip:l%'),
  move.replace(';', ' AND false;'),
])('非匹配的 SQL 不产生权限 %s', (statement) => {
  expect(catalog({ 'V1__init.sql': register + statement })).toEqual(
    catalog({ 'V1__init.sql': register }),
  );
});
