import { useState, type Key } from 'react';
import { Flex, Input, Select } from 'antd';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { TargetCode } from './ReleaseTargetCode';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import type { EditPageSection } from '@/domain/common/page/edit/editPageSection';
import { ResourcePicker } from '../../delivery/ResourcePicker';
import { resourceColumns } from '../../delivery/resourceColumns';
import {
  actionNames,
  actionsFor,
  choiceFor,
  choose,
  identity,
  type ResourceOption,
} from './planning';
import type { Action, Choice, PlanForm, Replacement } from './types';

type Member = ResourceOption & { choice: Choice; missing: boolean };
type Props = {
  form: PlanForm;
  options: ResourceOption[];
  synced?: Choice[];
  replacements: Replacement[];
  catalogRevision: number;
  refresh: () => void;
  refreshing: boolean;
  change: (next: Choice[]) => void;
};
type Update = (next: Choice) => void;

function mappingTables(rows: Member[], update: Update): EditPageSection[] {
  const mappings = rows.flatMap((row) =>
    Object.entries(row.choice.tables).map(([entity, target]) => ({
      id: row.identity + ':' + entity,
      choice: row.choice,
      name: row.name,
      entity,
      entityName: row.entityNames[entity],
      source: row.tables[entity],
      target,
    })),
  );
  return [
    {
      key: 'tables',
      label: '数据表映射',
      content: (editable) => (
        <EditableDetailTable
          rowKey="id"
          editable={editable}
          dataSource={mappings}
          locale={{ emptyText: '当前资源无需映射数据表' }}
          scroll={{ x: 940 }}
          columns={[
            { title: '业务对象', dataIndex: 'name', width: 178 },
            { title: '实体名称', dataIndex: 'entityName', width: 180 },
            { title: '来源表名', dataIndex: 'source', width: 240 },
            {
              title: '目标表名',
              dataIndex: 'target',
              render: (_value, item) =>
                editable ? (
                  <Input
                    variant="underlined"
                    value={item.target}
                    aria-label={item.name + (item.entityName ?? item.entity) + '目标表名'}
                    onChange={(event) =>
                      update({
                        ...item.choice,
                        tables: { ...item.choice.tables, [item.entity]: event.target.value },
                      })
                    }
                  />
                ) : (
                  item.target
                ),
            },
          ]}
        />
      ),
    },
  ];
}

export function useReleaseMembers({
  form,
  options,
  synced,
  replacements,
  catalogRevision,
  refresh,
  refreshing,
  change,
}: Props): EditPageSection[] {
  const feedback = useOperationFeedback();
  const [selection, setSelection] = useState<Key[]>([]);
  const copy = form.mode === 'COPY';
  const emptyCatalog = copy ? '当前应用暂无已发布的可复制资源' : '当前应用暂无可发布的设计';
  const sources = new Map(options.map((item) => [item.identity, item]));
  const dependencies = (item: ResourceOption) =>
    item.dependencies.map((key) => sources.get(key)?.name ?? key).join('、');
  // 保存过的资源若已从目录消失仍保留原映射，必须显式修复或移除。
  const rows: Member[] = form.items.map((choice) => {
    const key = identity(choice);
    const source = sources.get(key);
    return {
      ...(source ?? {
        identity: key,
        kind: choice.kind,
        key: choice.key,
        name: '—',
        master: false,
        version: 0,
        changed: false,
        tables: {},
        entityNames: {},
        dependencies: [],
        details: [],
      }),
      choice,
      missing: !source,
    };
  });
  const update = (next: Choice) => {
    const key = identity(next);
    // 新改为复制或发布草稿时，同时检查新增的上下游依赖。纯编码和表名输入不触发重新选取。
    if (rows.some((row) => row.identity === key && row.choice.action !== next.action)) {
      change(choose(form, options, form.items.map(identity), form.items, next));
    } else change(form.items.map((item) => (identity(item) === key ? next : item)));
  };
  const select = (selected: string[], removing = false) => {
    const next = choose(form, options, selected, form.items);
    if (next.length > selected.length) {
      if (removing) {
        feedback.warning('选中资源仍参与其他成员的依赖，请同时移除关联资源');
        return;
      }
      feedback.info('已补入 ' + (next.length - selected.length) + ' 项关联资源，请核对处理方式');
    }
    setSelection([]);
    change(next);
  };
  const action = (item: Member, editable: boolean) => {
    const actions = actionsFor(form.mode, item);
    if (!editable || item.missing || (actions.length === 1 && actions[0] === item.choice.action))
      return actionNames[item.choice.action];
    return (
      <Select<Action>
        variant="underlined"
        value={item.choice.action}
        aria-label={item.name + '处理方式'}
        options={actions.map((value) => ({ value, label: actionNames[value] }))}
        onChange={(value) => update(choiceFor(form, item, value))}
      />
    );
  };
  return [
    {
      key: 'members',
      label: '资源映射',
      notice: {
        key: form.mode,
        title: copy
          ? '只复制已发布定义，目录和菜单随资源自动映射，不复制业务数据和授权。'
          : '发布本应用草稿并重新绑定相关资源。流程使用最新发布版。',
        description: copy
          ? '基础资料可复制、共享原资料或替换为兼容资料。请在预检前核对目标编码和物理表名。'
          : '重绑不会覆盖未发布的草稿。存在冲突时，请明确选择发布草稿或先处理相关设计。',
      },
      extra: (editable) => (
        <Flex align="center" gap="small">
          <span>共 {rows.length} 项</span>
          {editable && (
            <>
              <EditSectionActionButton onClick={refresh} loading={refreshing}>
                刷新目录
              </EditSectionActionButton>
              {synced && (
                <EditSectionActionButton disabled={refreshing} onClick={() => change(synced)}>
                  同步实体映射
                </EditSectionActionButton>
              )}
              <ResourcePicker<ResourceOption>
                title="选择计划资源"
                label="选择资源"
                application={form.application}
                options={options}
                rows={rows}
                version={form.version}
                catalogRevision={catalogRevision}
                columns={resourceColumns<ResourceOption>(true, { hint: dependencies })}
                extraKeywords={(item) => item.dependencies}
                onChange={(records) => select(records.map((item) => item.identity))}
              />
              <EditSectionActionButton
                disabled={!selection.length}
                onClick={() =>
                  select(
                    rows
                      .filter((item) => !selection.includes(item.identity))
                      .map((item) => item.identity),
                    true,
                  )
                }
              >
                移除
              </EditSectionActionButton>
            </>
          )}
        </Flex>
      ),
      content: (editable) => (
        <EditableDetailTable<Member>
          editable={editable}
          rowKey="identity"
          dataSource={rows}
          locale={{ emptyText: options.length ? '请选择资源' : emptyCatalog }}
          scroll={{ x: copy ? 1180 : 1040 }}
          selectedRowKeys={selection}
          onSelectedRowKeysChange={setSelection}
          expandable={{
            rowExpandable: (item) => item.details.length > 0,
            expandedRowRender: (item) => (
              <ul>
                {item.details.map((line, index) => (
                  <li key={index}>{line}</li>
                ))}
              </ul>
            ),
          }}
          columns={[
            ...resourceColumns<Member>(false),
            {
              title: '处理方式',
              dataIndex: 'action',
              width: 140,
              render: (_value, row) => action(row, editable),
            },
            ...(copy
              ? [
                  {
                    title: '目标编码',
                    dataIndex: 'targetKey',
                    width: 248,
                    render: (_value: unknown, row: Member) => (
                      <TargetCode
                        row={row}
                        options={replacements}
                        revision={catalogRevision}
                        update={editable ? update : undefined}
                      />
                    ),
                  },
                ]
              : []),
            {
              title: '依赖资源',
              dataIndex: 'dependencies',
              render: (_value, row) => dependencies(row) || '—',
            },
          ]}
        />
      ),
    },
    ...(copy ? mappingTables(rows, update) : []),
  ];
}
