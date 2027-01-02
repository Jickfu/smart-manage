import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Button, Flex, Input, Select, Tabs, Typography } from 'antd';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import GroupSettings from './GroupSettings';
import FilterSettings from './FilterSettings';
import MappingSettings from './MappingSettings';
import PluginSettings from './PluginSettings';
import { controlsQuantity, sourceRows, typeNames } from './mappingModel';
import QuantityBinding from './QuantityBinding';
import type { Entry, Issue, Probe, SettingsProps } from './types';
import ValueEditor from './ValueEditor';
import WritebackSettings from './WritebackSettings';
import './ruleSettings.css';

function Relations({
  value,
  source,
  target,
  onChange,
  disabled,
  focus,
  onRepeat,
  onMapping,
}: SettingsProps & { onRepeat: () => void; onMapping: (id: string) => void }) {
  const confirm = useOperationConfirm();
  function change(entry: Entry, sourceEntryId?: string) {
    if (entry.sourceEntryId === sourceEntryId) return;
    const next: Entry = sourceEntryId
      ? { targetEntryId: entry.targetEntryId, sourceEntryId, mode: 'EACH' }
      : { targetEntryId: entry.targetEntryId, mode: 'EMPTY' };
    const mappings = value.mappings.filter((item) => item.target.scope !== entry.targetEntryId);
    const apply = () =>
      onChange({
        ...value,
        entries: value.entries.map((item) => (entry === item ? next : item)),
        mappings,
      });
    if (entry.filter || controlsQuantity(entry) || mappings.length !== value.mappings.length) {
      void confirm({
        type: 'warning',
        title: '更改分录关联',
        description: '更改关联会清除该分录的行过滤、数量控制和字段映射，其他实体保持不变。',
        confirmText: '更改',
        onConfirm: apply,
      });
    } else apply();
  }
  return (
    <Flex vertical gap={16}>
      <Typography.Text>
        单据头　{source.name} → {target.name}
      </Typography.Text>
      {!value.entries.length && (
        <Typography.Text type="secondary">目标单据没有分录</Typography.Text>
      )}
      {value.entries.map((entry) => (
        <Flex
          key={entry.targetEntryId}
          vertical
          gap={8}
          className={focus?.scope === entry.targetEntryId ? 'sm-conversion-focused' : ''}
        >
          <Flex align="center" gap={12} wrap>
            <Typography.Text>
              {target.entries.find((item) => item.id === entry.targetEntryId)?.name}
            </Typography.Text>
            <Select
              aria-label="分录生成方式"
              className="sm-conversion-choice"
              disabled={disabled}
              value={entry.sourceEntryId ?? ''}
              options={[
                { label: '不生成行', value: '' },
                ...source.entries.map((item) => ({
                  label: '按“' + item.name + '”逐行生成',
                  value: item.id,
                  disabled: value.entries.some(
                    (linked) =>
                      linked !== entry &&
                      linked.sourceEntryId === item.id &&
                      controlsQuantity(linked),
                  ),
                })),
              ]}
              onChange={(id) => change(entry, id || undefined)}
            />
          </Flex>
          {entry.mode === 'EACH' && (
            <QuantityBinding
              entry={entry}
              value={value}
              source={source}
              target={target}
              disabled={disabled}
              onChange={onChange}
              onRepeat={onRepeat}
              onMapping={() => onMapping(entry.targetEntryId)}
            />
          )}
          {entry.mode === 'EACH' && (
            <FilterSettings
              rows={sourceRows(source, entry.sourceEntryId)}
              value={entry.filter}
              disabled={disabled}
              onChange={(filter) =>
                onChange({
                  ...value,
                  entries: value.entries.map((item) =>
                    entry === item ? { ...item, filter } : item,
                  ),
                })
              }
            />
          )}
        </Flex>
      ))}
    </Flex>
  );
}

function Probes({ source, probes, onProbesChange, disabled, focus }: SettingsProps) {
  const rows = sourceRows(source);
  function addProbe() {
    let number = 1;
    while (probes.some((probe) => probe.name === '试算项' + number)) number += 1;
    onProbesChange([
      ...probes,
      { name: '试算项' + number, type: 'TEXT', value: { kind: 'FIELD' } },
    ]);
  }
  const update = (index: number, change: Partial<Probe>) =>
    onProbesChange(
      probes.map((item, position) => (position === index ? { ...item, ...change } : item)),
    );
  return (
    <Flex vertical gap={10}>
      <Flex gap={8} align="center" wrap>
        <Button
          type="link"
          icon={<PlusOutlined />}
          disabled={disabled || probes.length >= 10}
          onClick={addProbe}
        >
          添加试算项
        </Button>
        <Typography.Text type="secondary">
          仅在本页试算时计算，最多 10 项。保存和发布时自动排除。
        </Typography.Text>
      </Flex>
      <EditableDetailTable
        editable={!disabled}
        dataSource={probes.map((probe, key) => ({ ...probe, key }))}
        scroll={{ x: 860 }}
        rowClassName={(probe) =>
          focus?.scope === 'probe' && focus.fieldId === probe.name ? 'sm-conversion-focused' : ''
        }
        columns={[
          {
            title: '名称',
            width: 178,
            render: (_, probe, index) => (
              <Input
                maxLength={80}
                value={probe.name}
                disabled={disabled}
                onChange={(event) => update(index, { name: event.target.value })}
              />
            ),
          },
          {
            title: '结果类型',
            width: 118,
            render: (_, probe, index) => (
              <Select
                value={probe.type}
                disabled={disabled}
                options={['TEXT', 'DATE', 'DATETIME', 'BOOLEAN', 'DECIMAL'].map((type) => ({
                  value: type,
                  label: typeNames[type],
                }))}
                onChange={(type) => update(index, { type, value: { kind: 'FIELD' } })}
              />
            ),
          },
          {
            title: '取值方式与来源',
            width: 430,
            render: (_, probe, index) => (
              <ValueEditor
                rows={rows}
                spec={{ type: probe.type, name: probe.name }}
                disabled={disabled}
                value={probe.value}
                onChange={(next) => update(index, { value: next })}
              />
            ),
          },
          {
            title: '操作',
            width: 84,
            render: (_, record) => (
              <Button
                type="link"
                danger
                disabled={disabled}
                onClick={() => onProbesChange(probes.filter((_, index) => index !== record.key))}
              >
                移除
              </Button>
            ),
          },
        ]}
      />
    </Flex>
  );
}

function tabFor(focus: Issue) {
  if (['writeback', 'plugin', 'probe', 'grouping'].includes(focus.scope)) return focus.scope;
  if (focus.fieldId) return 'mapping';
  return focus.scope === 'head' ? 'condition' : 'relation';
}

export default function RuleSettings(props: SettingsProps) {
  const { source, target, onChange, value, focus, disabled } = props;
  const [tab, setTab] = useState('mapping');
  const [scope, setScope] = useState('head');
  const [last, setLast] = useState<Issue>();
  const panel = useRef<HTMLDivElement>(null);
  // 页签关闭前保留已访问面板，只在当前面板查找诊断位置，避免同名字段或临时项抢焦点。
  function pane(key: string, label: string, children: ReactNode) {
    return {
      key,
      label,
      children: (
        <div ref={tab === key ? panel : undefined} tabIndex={-1}>
          {children}
        </div>
      ),
    };
  }
  if (last !== focus) {
    setLast(focus);
    if (focus) {
      setTab(tabFor(focus));
      setScope(target.entries.some((item) => item.id === focus.scope) ? focus.scope : 'head');
    }
  }
  useEffect(() => {
    if (!focus || tab !== tabFor(focus)) return;
    const frame = requestAnimationFrame(() => {
      const field = Array.from(
        panel.current?.querySelectorAll<HTMLElement>('[data-conversion-field]') ?? [],
      ).find((item) => item.dataset.conversionField === focus.fieldId);
      const anchor =
        field ??
        panel.current?.querySelector<HTMLElement>('.sm-conversion-focused') ??
        panel.current;
      const control = (anchor?.closest('tr') ?? anchor)?.querySelector<HTMLElement>(
        'input:not(:disabled),button:not(:disabled)',
      );
      const destination = control ?? anchor;
      destination?.scrollIntoView?.({ block: 'center', inline: 'nearest' });
      destination?.focus({ preventScroll: true });
    });
    return () => cancelAnimationFrame(frame);
  }, [focus, tab]);
  return (
    <div className="sm-conversion-settings">
      <Tabs
        activeKey={tab}
        onChange={setTab}
        items={[
          pane(
            'relation',
            '实体关联',
            <Relations
              {...props}
              onRepeat={() => setTab('writeback')}
              onMapping={(id) => {
                setScope(id);
                setTab('mapping');
              }}
            />,
          ),
          pane(
            'mapping',
            '字段映射',
            <MappingSettings
              {...props}
              focus={focus && tabFor(focus) === 'mapping' ? focus : undefined}
              scope={scope}
              onScope={setScope}
              onAssociate={() => setTab('relation')}
            />,
          ),
          pane(
            'condition',
            '适用条件',
            <FilterSettings
              rows={sourceRows(source)}
              disabled={disabled}
              value={value.condition}
              onChange={(condition) => onChange({ ...value, condition })}
            />,
          ),
          pane('grouping', '分单与合并', <GroupSettings {...props} />),
          pane('writeback', '下推与反写', <WritebackSettings {...props} />),
          pane('plugin', '插件', <PluginSettings {...props} />),
          pane('probe', '临时试算项', <Probes {...props} />),
        ]}
      />
    </div>
  );
}
