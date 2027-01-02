import { useState } from 'react';
import { Button, Input, Select, Switch, Tabs } from 'antd';
import { structures, masterScopes } from '../billRuntime/masterLabels';
import { AttachmentSettings, DataPolicySettings } from './BusinessSettings';
import NumberingSettings from './NumberingSettings';
import InputSettings from './InputSettings';
import FieldSettings from './FieldSettings';
import LayoutSettings from './LayoutSettings';
import StyleSettings from './StyleSettings';
import type { BillControl, BillField, BillEntity, BillDefinition } from '../billRuntime/types';
import {
  attachmentArea,
  toolbarArea,
  documentArea,
  systemArea,
  systemFields,
  columnName,
  designIndex as designIndexOf,
  type DesignIndex,
} from './model';

import type { DesignCatalog } from './types';
import Property from './Property';
import EntryParentSettings from './EntryParentSettings';
import PanelGroups from './PanelGroups';
import FieldOptions from './FieldOptions';
import RuleSettings from './RuleSettings';
import ActionSettings from './ActionSettings';
import { hasActions } from './designOptions';
import type { ChangeTarget } from './evolution/ChangeRequest';

interface PropertyProps {
  definition: BillDefinition;
  index: DesignIndex;
  node: BillControl;
  selected: string;
  installed?: BillDefinition | null;
  catalog: DesignCatalog;
  change: (mutate: (next: BillDefinition) => void, merge?: string) => void;
  updateField: (patch: Partial<BillField>, merge?: string) => void;
  onFinishInput: () => void;
  onActions: (tab: 'operations' | 'plugins' | 'commands') => void;
  requestChange?: (target: ChangeTarget) => void;
}

export default function Properties({
  definition,
  index,
  node,
  change,
  updateField,
  onActions,
  selected,
  installed,
  catalog,
  onFinishInput,
  requestChange,
}: PropertyProps) {
  const [tab, setTab] = useState('properties');
  const root = node === definition.layout;
  const master = definition.masterData;
  const title = master ? '基础资料名称' : '单据名称';
  const field = node.fieldId ? index.fields.get(node.fieldId) : undefined;
  const parent = index.parents.get(node.id);
  const entity = root
    ? definition.entities[0]
    : node.entityId
      ? index.entities.get(node.entityId)
      : undefined;
  const lockedEntity = installed?.entities.find((item) => item.id === entity?.id);
  const lockedField = field
    ? installed?.entities
        .find((item) => item.id === index.owners.get(field.id)?.id)
        ?.fields.find((item) => item.id === field.id)
    : undefined;
  const update = (patch: Partial<BillControl>) =>
    change(
      (next) => Object.assign(designIndexOf(next).controls.get(node.id)!, patch),
      mergeKey(patch),
    );
  const changeEntity = (patch: Partial<BillEntity>) =>
    change(
      (next) => Object.assign(next.entities.find((item) => item.id === entity?.id)!, patch),
      'entity.' + Object.keys(patch)[0],
    );
  const changeField = (patch: Partial<BillField>) => updateField(patch, mergeKey(patch, 'field.'));
  const toolbar = selected.startsWith(toolbarArea);
  const button = index.toolbar.get(selected);
  const attachment = selected === attachmentArea && !!definition.attachments;
  const fixed =
    attachment || toolbar || selected === systemArea || selected.startsWith(systemArea + ':');
  let fixedName = '系统信息';
  if (attachment) fixedName = definition.attachments?.title || '附件';
  else if (toolbar) fixedName = button?.name ?? '操作栏';
  else if (fixed)
    fixedName = systemFields(definition).find((item) => item.id === selected)?.name ?? fixedName;
  const tabs = [
    { key: 'properties', label: '属性' },
    ...(!fixed && (root || node.type !== 'Flex') ? [{ key: 'style', label: '样式' }] : []),
    ...(!fixed ? [{ key: 'layout', label: '布局' }] : []),
    ...(!fixed && hasActions(node, definition) ? [{ key: 'actions', label: '动作' }] : []),
  ];
  const active = tabs.some((item) => item.key === tab) ? tab : 'properties';
  const general = (
    <>
      {root ? (
        <>
          <Property title={title}>
            <Input
              aria-label={title}
              maxLength={100}
              value={definition.name}
              onChange={(event) =>
                change((next) => {
                  next.name = event.target.value;
                }, 'name')
              }
            />
          </Property>
          <Property title="对象编码">
            <span>{definition.objectKey}</span>
          </Property>
          {master && (
            <>
              <Property title="资料结构">
                {structures.find((item) => item.value === master.structure)?.label}
              </Property>
              <Property title="使用范围">
                <Select
                  aria-label="使用范围"
                  disabled={!!installed}
                  value={master.scope}
                  options={masterScopes}
                  onChange={(scope) =>
                    change((next) => {
                      next.masterData!.scope = scope;
                      if (scope === 'GLOBAL' && next.numbering?.source === 'MANAGED')
                        next.numbering.scopeType = 'GLOBAL';
                    })
                  }
                />
              </Property>
              {master.groupFieldId && (
                <Property title="分组字段">{index.fields.get(master.groupFieldId)?.name}</Property>
              )}
              <Property title="选择列">
                编码、名称
                {master.lookupFields.length > 0
                  ? '等 ' + (master.lookupFields.length + 2) + ' 列'
                  : ''}
              </Property>
            </>
          )}
        </>
      ) : (
        <Property title={node.type === 'Flex' ? '大纲名称' : '显示标题'}>
          <Input
            aria-label="显示标题"
            value={node.title ?? ''}
            placeholder={field?.name ?? entity?.name}
            onChange={(event) => update({ title: event.target.value || undefined })}
          />
        </Property>
      )}

      {node.type === 'Card' && (
        <>
          <Property title="可折叠">
            <Switch
              size="small"
              aria-label="可折叠"
              checked={node.collapsible !== false}
              onChange={(collapsible) =>
                update({
                  collapsible,
                  defaultCollapsed: collapsible ? node.defaultCollapsed : undefined,
                })
              }
            />
          </Property>
          {node.collapsible !== false && (
            <Property title="默认收起">
              <Switch
                size="small"
                aria-label="默认收起"
                checked={Boolean(node.defaultCollapsed)}
                onChange={(defaultCollapsed) => update({ collapsible: true, defaultCollapsed })}
              />
            </Property>
          )}
        </>
      )}
      {field && (
        <>
          <Property title="提示文字">
            <Input
              aria-label="提示文字"
              value={node.placeholder ?? ''}
              onChange={(event) => update({ placeholder: event.target.value || undefined })}
            />
          </Property>
          {field.type === 'TEXT' && parent?.type !== 'EntryTable' && (
            <Property title="多行文本">
              <Switch
                aria-label="多行文本"
                size="small"
                checked={node.multiline ?? false}
                onChange={(multiline) => update({ multiline })}
              />
            </Property>
          )}
          <InputSettings
            field={field}
            node={node}
            inTable={parent?.type === 'EntryTable'}
            update={(input) => update({ input })}
          />
        </>
      )}
    </>
  );
  const details = [
    {
      key: 'general',
      label: root ? (master ? '资料属性' : '单据属性') : '控件属性',
      children: general,
    },
    ...(entity
      ? [
          {
            key: 'entity',
            label: '实体属性',
            children: (
              <>
                {!root && (
                  <EntryParentSettings
                    definition={definition}
                    entity={entity}
                    locked={Boolean(lockedEntity)}
                    change={changeEntity}
                  />
                )}
                <Property title="实体名称">
                  <Input
                    aria-label="实体名称"
                    maxLength={100}
                    value={entity.name}
                    onChange={(event) => changeEntity({ name: event.target.value })}
                  />
                </Property>
                {!root && (
                  <Property title="实体编码">
                    {lockedEntity ? (
                      <span title="已发布，不可修改">{entity.key}</span>
                    ) : (
                      <Input
                        aria-label="实体编码"
                        maxLength={30}
                        value={entity.key}
                        onChange={(event) => {
                          const key = event.target.value;
                          const base = definition.entities[0]!.tableName + '_';
                          changeEntity({
                            key,
                            ...(entity.tableName === base + columnName(entity.key)
                              ? { tableName: base + columnName(key) }
                              : {}),
                          });
                        }}
                      />
                    )}
                  </Property>
                )}
                <Property title="物理表">
                  {lockedEntity ? (
                    <span title="已发布，不能直接修改">{entity.tableName}</span>
                  ) : (
                    <Input
                      aria-label="物理表"
                      maxLength={50}
                      value={entity.tableName ?? ''}
                      onChange={(event) => changeEntity({ tableName: event.target.value })}
                    />
                  )}
                </Property>
                {lockedEntity && requestChange && (
                  <Property title="结构变更">
                    <Button type="link" size="small" onClick={() => requestChange({ entity })}>
                      申请变更
                    </Button>
                  </Property>
                )}
              </>
            ),
          },
        ]
      : []),
    ...(root
      ? [
          {
            key: 'business',
            label: '业务设置',
            children: (
              <>
                <NumberingSettings
                  definition={definition}
                  onChange={(numbering) =>
                    change((next) => {
                      next.numbering = numbering;
                    })
                  }
                />
                {!master && <AttachmentSettings definition={definition} change={change} />}
              </>
            ),
          },
          ...(!master
            ? [
                {
                  key: 'policy',
                  label: '权限控制',
                  children: <DataPolicySettings definition={definition} change={change} />,
                },
              ]
            : []),
          {
            key: 'settings',
            label: '操作与插件',
            children: (
              <>
                <Property title="操作">
                  <Button type="link" onClick={() => onActions('operations')}>
                    配置操作（{definition.operations.length}）
                  </Button>
                </Property>
                <Property title="编辑界面插件">
                  <Button type="link" onClick={() => onActions('plugins')}>
                    插件管理（
                    {definition.plugins.filter((plugin) => plugin.event.startsWith('form.')).length}
                    ）
                  </Button>
                </Property>
              </>
            ),
          },
        ]
      : []),
    ...(field
      ? [
          {
            key: 'field',
            label: lockedField ? '绑定字段 · 已发布' : '绑定字段',
            children: (
              <>
                <FieldSettings
                  field={field}
                  installed={lockedField}
                  identity={!!master && (field.key === 'name' || field.id === master.groupFieldId)}
                  update={changeField}
                />
                {installed?.entities.some((item) => item.id === index.owners.get(field.id)?.id) &&
                  field.type !== 'MULTI_REFERENCE' &&
                  requestChange &&
                  !(master && (field.key === 'name' || field.id === master.groupFieldId)) && (
                    <Property title="结构变更">
                      <Button
                        type="link"
                        size="small"
                        onClick={() =>
                          requestChange({ entity: index.owners.get(field.id)!, field })
                        }
                      >
                        申请变更
                      </Button>
                    </Property>
                  )}
              </>
            ),
          },
        ]
      : []),
  ];
  return (
    <aside className="sm-bd-panel" aria-label="属性设置" onBlur={onFinishInput}>
      <Tabs size="small" centered activeKey={active} onChange={setTab} items={tabs} />

      <div className="sm-bd-panel-body">
        <div className="sm-bd-property-head">
          {fixed ? fixedName : selected === documentArea ? definition.name : index.caption(node)}
        </div>
        {attachment ? (
          <PanelGroups
            scope="attachment"
            items={[
              {
                key: 'attachment',
                label: '附件属性',
                children: <AttachmentSettings definition={definition} change={change} />,
              },
            ]}
          />
        ) : fixed ? (
          <PanelGroups
            scope="fixed"
            items={[
              {
                key: 'fixed',
                label: toolbar ? '操作属性' : '系统属性',
                children: (
                  <>
                    <Property title="名称">{fixedName}</Property>
                    {toolbar && button?.operation !== 'exit' ? (
                      <Property title="操作">
                        <Button
                          type="link"
                          onClick={() => onActions(button?.command ? 'commands' : 'operations')}
                        >
                          配置操作
                        </Button>
                      </Property>
                    ) : (
                      <div className="sm-bd-note">由系统统一管理</div>
                    )}
                  </>
                ),
              },
            ]}
          />
        ) : (
          <>
            {active === 'properties' && <PanelGroups scope="properties" items={details} />}
            {active === 'style' && <StyleSettings node={node} update={update} />}
            {active === 'layout' && (
              <PanelGroups
                scope="layout"
                items={[
                  {
                    key: 'layout',
                    label: '布局设置',
                    children: <LayoutSettings node={node} parent={parent} update={update} />,
                  },
                ]}
              />
            )}
            {active === 'properties' && field && (
              <FieldOptions
                key={field.id}
                definition={definition}
                field={field}
                installed={Boolean(lockedField)}
                original={lockedField}
                change={change}
                onChange={changeField}
              />
            )}
            {active === 'actions' && (
              <RuleSettings
                key={'rule-' + node.id}
                onOpenProperties={() => setTab('properties')}
                definition={definition}
                node={node}
                onChange={(rules) =>
                  change((next) => {
                    next.rules = rules.length ? rules : undefined;
                  })
                }
              />
            )}
            {active === 'actions' && (
              <ActionSettings
                key={node.id}
                node={node}
                definition={definition}
                catalog={catalog}
                onChange={(plugins) =>
                  change((next) => {
                    next.plugins = plugins;
                  })
                }
              />
            )}
          </>
        )}
      </div>
    </aside>
  );
}

function mergeKey(patch: object, prefix = 'control.') {
  const key = Object.keys(patch)[0];
  return key &&
    [
      'name',
      'title',
      'key',
      'column',
      'placeholder',
      'tableName',
      'width',
      'gap',
      'grow',
      'fontSize',
      'valueFontSize',
      'precision',
      'scale',
      'maxLength',
    ].includes(key)
    ? prefix + key
    : undefined;
}
