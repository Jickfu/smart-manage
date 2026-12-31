import { Button, Select, Space, Switch } from 'antd';
import type { BillBinding, BillDefinition } from '../billRuntime/types';
import { designId } from './model';
import { canBindField, canCopyValue, fieldOptions } from './designOptions';
import Property from './Property';
import type { DesignCatalog } from './types';

function showBinding(element: HTMLDivElement | null) {
  element?.scrollIntoView?.({ block: 'nearest' });
}

interface Props {
  definition: BillDefinition;
  catalog: DesignCatalog;
  event: string;
  triggerId?: string;
  focusId?: string;
  onChange: (plugins: BillBinding[]) => void;
}

export default function PluginBindings({
  definition,
  catalog,
  event,
  triggerId,
  focusId,
  onChange,
}: Props) {
  const plugins = definition.plugins;
  const available = catalog.plugins.filter((item) => item.events.includes(event));
  const scoped = plugins.filter(
    (binding) =>
      binding.event === event &&
      (!triggerId || (binding.triggerId ?? binding.bindings.source) === triggerId),
  );
  const formChange = event === 'form.change';
  const controlOnly = event.endsWith('Row') || event.endsWith('Reference');
  function update(binding: BillBinding, patch: Partial<BillBinding>) {
    onChange(plugins.map((item) => (item === binding ? { ...item, ...patch } : item)));
  }
  function move(binding: BillBinding, target: BillBinding) {
    const next = [...plugins];
    const from = plugins.indexOf(binding);
    const to = plugins.indexOf(target);
    [next[from], next[to]] = [target, binding];
    onChange(next);
  }
  const allFields = definition.entities.flatMap((entity) =>
    entity.fields.map((field) => ({ value: field.id, label: entity.name + ' / ' + field.name })),
  );
  return (
    <>
      {scoped.map((binding, index) => {
        const plugin = available.find((item) => item.key === binding.key);
        const fields =
          (binding.triggerId
            ? definition.entities.find(
                (entity) =>
                  entity.id === binding.triggerId ||
                  entity.fields.some((item) => item.id === binding.triggerId),
              )
            : binding.entityId
              ? definition.entities.find((entity) => entity.id === binding.entityId)
              : definition.entities[0]
          )?.fields ?? [];
        const source = fields.find((field) => field.id === binding.bindings.source);
        return (
          <div
            className="sm-bd-binding"
            key={binding.id}
            data-focused={focusId === binding.id || undefined}
            ref={focusId === binding.id ? showBinding : undefined}
          >
            <div className="sm-bd-row">
              <Switch
                size="small"
                aria-label="启用插件"
                checked={binding.enabled}
                onChange={(enabled) => update(binding, { enabled })}
              />
              <Space size={0}>
                <Button
                  type="link"
                  size="small"
                  disabled={index === 0}
                  onClick={() => move(binding, scoped[index - 1]!)}
                >
                  上移
                </Button>
                <Button
                  type="link"
                  size="small"
                  disabled={index === scoped.length - 1}
                  onClick={() => move(binding, scoped[index + 1]!)}
                >
                  下移
                </Button>
                <Button
                  type="link"
                  size="small"
                  danger
                  onClick={() => onChange(plugins.filter((item) => item !== binding))}
                >
                  移除
                </Button>
              </Space>
            </div>
            {/^(save|submit)\./.test(event) && definition.entities.length > 1 && (
              <Property title="执行范围">
                <Select
                  aria-label="插件执行范围"
                  value={binding.entityId ?? definition.entities[0]?.id}
                  options={definition.entities.map((entity, index) => ({
                    value: entity.id,
                    label: index === 0 ? '单头 · 执行一次' : entity.name + ' · 逐行执行',
                  }))}
                  onChange={(entityId) =>
                    update(binding, {
                      entityId: entityId === definition.entities[0]?.id ? undefined : entityId,
                      bindings: {},
                    })
                  }
                />
              </Property>
            )}
            <Property title="处理器">
              <Select
                aria-label="插件名称"
                value={binding.key}
                options={available.map((item) => ({ label: item.name, value: item.key }))}
                onChange={(key) => update(binding, { key, bindings: {} })}
              />
            </Property>
            {controlOnly && !triggerId && (
              <Property title="触发控件">
                {definition.entities.find((entity) => entity.id === binding.triggerId)?.name ??
                  allFields.find((field) => field.value === binding.triggerId)?.label ??
                  '触发控件已移除'}
              </Property>
            )}
            {formChange && !triggerId && (
              <Property title="触发字段">
                <Select
                  aria-label="触发字段"
                  showSearch={{ optionFilterProp: 'label' }}
                  placeholder="绑定参数变化时"
                  value={binding.triggerId}
                  options={allFields}
                  onChange={(next) => update(binding, { triggerId: next, bindings: {} })}
                />
              </Property>
            )}
            {plugin?.parameters.map((parameter) => {
              const copy = ['copyValue', 'copyEmpty'].includes(binding.key);
              const candidates = fields.filter(
                (field) =>
                  parameter.types.includes(field.type) &&
                  canBindField(definition, binding, parameter.key, field) &&
                  !(copy && parameter.key === 'target' && source && !canCopyValue(source, field)),
              );
              return (
                <Property key={parameter.key} title={parameter.name}>
                  <Select
                    aria-label={parameter.name}
                    placeholder="选择字段"
                    showSearch={{ optionFilterProp: 'label' }}
                    options={fieldOptions(candidates)}
                    value={binding.bindings[parameter.key]}
                    onChange={(value) =>
                      update(binding, {
                        bindings:
                          copy && parameter.key === 'source'
                            ? { source: value }
                            : { ...binding.bindings, [parameter.key]: value },
                      })
                    }
                  />
                </Property>
              );
            })}
          </div>
        );
      })}
      {controlOnly && !triggerId ? (
        <div className="sm-bd-note">从对应控件的动作面板注册此事件。</div>
      ) : available.length ? (
        <Button
          type="link"
          disabled={plugins.length >= 64}
          onClick={() => {
            const plugin = available[0]!;
            const bindings: Record<string, string> = {};
            if (triggerId && formChange && plugin.parameters.some((item) => item.key === 'source'))
              bindings.source = triggerId;
            onChange([
              ...plugins,
              { id: designId(), key: plugin.key, event, enabled: true, triggerId, bindings },
            ]);
          }}
        >
          注册插件
        </Button>
      ) : (
        <div className="sm-bd-note">暂无已部署的处理器</div>
      )}
    </>
  );
}
