import { Alert, Button, Flex, Select, Switch, Tag, Typography } from 'antd';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import type { BillObjectField } from '../billObject/types';
import { typeNames } from './mappingModel';
import type { Plugin, PluginSpec, SettingsProps } from './types';
import './pluginSettings.css';

const stages = { BEFORE: '映射前', AFTER: '映射后', AFTER_LINK: '目标及关联写入后' };

interface ParametersProps {
  spec: PluginSpec;
  plugin: Plugin;
  fields: BillObjectField[];
  disabled: boolean;
  onChange: (bindings: Plugin['bindings']) => void;
}

function Parameters({ spec, plugin, fields, disabled, onChange }: ParametersProps) {
  const source = spec.stage === 'BEFORE';
  const names = new Set([...Object.keys(spec.parameters), ...Object.keys(plugin.bindings)]);
  const rows = [...names].map((name) => ({
    name,
    type: spec.parameters[name],
    writable: spec.writes.includes(name),
    id: plugin.bindings[name],
  }));
  if (!rows.length) return null;
  function bind(name: string, id?: string) {
    const next = { ...plugin.bindings };
    if (id) next[name] = id;
    else delete next[name];
    onChange(next);
  }
  return (
    <EditableDetailTable
      editable={!disabled}
      rowKey="name"
      showIndexColumn={false}
      dataSource={rows}
      columns={[
        { title: '参数', dataIndex: 'name', width: 180, ellipsis: true },
        {
          title: '数据类型',
          dataIndex: 'type',
          width: 136,
          ellipsis: true,
          render: (type?: string) => (type ? (typeNames[type] ?? type) : '已移除'),
        },
        {
          title: '访问方式',
          width: 108,
          key: 'access',
          render: (_value, row) => (row.writable ? '读写' : '只读'),
        },
        {
          title: source ? '源单头字段' : '目标单头字段',
          key: 'field',
          render: (_value, row) => {
            if (!row.type)
              return (
                <Flex align="center" gap="small">
                  <Typography.Text type="danger">参数已移除，原字段为 {row.id}</Typography.Text>
                  <Button
                    size="small"
                    type="link"
                    disabled={disabled}
                    onClick={() => bind(row.name)}
                  >
                    清除绑定
                  </Button>
                </Flex>
              );
            // 参数按精确类型匹配。写参数只允许目标端创建时可写的单头字段。
            const options = fields
              .filter(
                (field) =>
                  field.type === row.type && (!row.writable || (!source && field.writable)),
              )
              .map((field) => ({ value: field.id, label: field.name + '（' + field.key + '）' }));
            const incompatible = !!row.id && !options.some((option) => option.value === row.id);
            return (
              <Select
                aria-label={spec.name + ' · ' + row.name}
                className="sm-edit-control-full"
                allowClear
                disabled={disabled}
                showSearch={{ optionFilterProp: 'label' }}
                value={row.id}
                options={options}
                placeholder={options.length ? '请选择字段' : '无匹配字段'}
                status={incompatible ? 'error' : undefined}
                labelRender={(item) =>
                  incompatible ? '字段失效或类型不符（' + row.id + '）' : item.label
                }
                onChange={(id) => bind(row.name, id)}
              />
            );
          },
        },
      ]}
    />
  );
}

export default function PluginSettings({
  value,
  onChange,
  catalog,
  disabled,
  source,
  target,
  focus,
  issues,
}: SettingsProps) {
  const { plugins } = value;
  const specs = new Map(catalog.map((item) => [item.key, item]));
  const missing = plugins.filter((plugin) => !specs.has(plugin.key));
  function update(next: Plugin[]) {
    onChange({ ...value, plugins: next });
  }
  function patch(plugin: Plugin, updates: Partial<Plugin>) {
    update(plugins.map((item) => (item === plugin ? { ...item, ...updates } : item)));
  }
  function move(plugin: Plugin, other: Plugin) {
    const next = [...plugins];
    next[plugins.indexOf(plugin)] = other;
    next[plugins.indexOf(other)] = plugin;
    update(next);
  }
  function itemProps(plugin: Plugin) {
    const focused = focus?.scope === 'plugin' && focus.fieldId === plugin.key;
    return {
      tabIndex: -1,
      className: focused ? 'sm-conversion-plugin sm-conversion-focused' : 'sm-conversion-plugin',
    };
  }
  function remove(plugin: Plugin) {
    return (
      <Button
        type="link"
        size="small"
        danger
        disabled={disabled}
        onClick={() => update(plugins.filter((item) => item !== plugin))}
      >
        移除
      </Button>
    );
  }
  return (
    <Flex vertical gap="large">
      {missing.length > 0 && (
        <Flex vertical gap="small">
          <Alert type="warning" showIcon title="插件未注册，请恢复对应版本或移除配置。" />
          {missing.map((plugin) => (
            <div key={plugin.key} {...itemProps(plugin)}>
              <Flex align="center" justify="space-between">
                <span>{plugin.key}</span>
                {remove(plugin)}
              </Flex>
              {Object.entries(plugin.bindings).map(([name, id]) => (
                <span key={name}>
                  {name} → {id}
                </span>
              ))}
            </div>
          ))}
        </Flex>
      )}
      {(['BEFORE', 'AFTER', 'AFTER_LINK'] as const).map((stage) => {
        const active = plugins.filter((plugin) => specs.get(plugin.key)?.stage === stage);
        const available = catalog.filter(
          (spec) => spec.stage === stage && !active.some((plugin) => plugin.key === spec.key),
        );
        return (
          <Flex vertical gap="small" key={stage}>
            <Flex align="center" gap="middle" wrap>
              <span>
                {stages[stage]}（{active.length}）
              </span>
              <Select<string>
                aria-label={'添加' + stages[stage] + '插件'}
                className="sm-conversion-plugin-picker"
                value={undefined}
                disabled={disabled || !available.length || plugins.length >= 64}
                showSearch={{ optionFilterProp: 'label' }}
                placeholder={available.length ? '添加插件' : '暂无可添加的插件'}
                options={available.map((item) => ({
                  value: item.key,
                  label: item.name + '（' + item.key + '）',
                }))}
                onChange={(key) => update([...plugins, { key, enabled: true, bindings: {} }])}
              />
              <Typography.Text type="secondary">
                {stage === 'BEFORE'
                  ? '读取源单头字段'
                  : stage === 'AFTER_LINK'
                    ? '读取目标单头、单据 ID、分录关联及反写贡献，失败回滚'
                    : '读写目标单头字段'}
              </Typography.Text>
            </Flex>
            {active.map((plugin, index) => {
              const spec = specs.get(plugin.key)!;
              const invalid = issues.some(
                (issue) => issue.scope === 'plugin' && issue.fieldId === plugin.key,
              );
              return (
                <div key={plugin.key} {...itemProps(plugin)}>
                  <Flex align="center" gap="small" justify="space-between" wrap>
                    <Flex align="center" gap="small" wrap>
                      <Switch
                        size="small"
                        aria-label={'启用' + spec.name}
                        disabled={disabled}
                        checked={plugin.enabled}
                        onChange={(enabled) => patch(plugin, { enabled })}
                      />
                      <span>{spec.name}</span>
                      <Typography.Text type="secondary">{spec.key}</Typography.Text>
                      <Tag>{spec.kind}</Tag>
                      <Tag color={spec.safe ? 'success' : 'warning'}>
                        {spec.safe ? '允许试算' : '试算不执行'}
                      </Tag>
                      {invalid && <Tag color="error">需检查</Tag>}
                    </Flex>
                    <Flex align="center">
                      <Button
                        type="link"
                        size="small"
                        disabled={disabled || index === 0}
                        onClick={() => move(plugin, active[index - 1]!)}
                      >
                        上移
                      </Button>
                      <Button
                        type="link"
                        size="small"
                        disabled={disabled || index === active.length - 1}
                        onClick={() => move(plugin, active[index + 1]!)}
                      >
                        下移
                      </Button>
                      {remove(plugin)}
                    </Flex>
                  </Flex>
                  <Parameters
                    spec={spec}
                    plugin={plugin}
                    fields={stage === 'BEFORE' ? source.fields : target.fields}
                    disabled={disabled}
                    onChange={(bindings) => patch(plugin, { bindings })}
                  />
                </div>
              );
            })}
          </Flex>
        );
      })}
    </Flex>
  );
}
