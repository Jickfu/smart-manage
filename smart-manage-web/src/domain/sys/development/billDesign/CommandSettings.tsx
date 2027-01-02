import { Button, Input, Select, Space, Switch } from 'antd';
import type { BillButtonCommand, BillDefinition } from '../billRuntime/types';
import { fieldOptions } from './designOptions';
import { commandNames } from '../billRuntime/commandModel';
import ActionServices from './ActionServices';
import {
  commandFields,
  commandWritable,
  iconLabels,
  positionNames,
  positionsOf,
  remainingPlanKey,
} from './commands';
import FieldConditions from './FieldConditions';
import { designId } from './model';
import Property from './Property';
import type { DesignCatalog } from './types';

interface Props {
  focusId?: string;
  definition: BillDefinition;
  catalog: DesignCatalog;
  onChange: (commands: BillButtonCommand[]) => void;
}

function focusCommand(element: HTMLDivElement | null) {
  element?.scrollIntoView?.({ block: 'nearest' });
}
export default function CommandSettings({ definition, catalog, onChange, focusId }: Props) {
  const commands = definition.commands ?? [];
  const operations = Object.entries(commandNames).filter(([key]) =>
    key === 'custom'
      ? !definition.masterData
      : key === 'validate' || definition.operations.includes(key),
  );
  const handlers = (catalog.commands ?? []).filter(
    (entry) =>
      entry.events.includes('command.execute') &&
      (entry.key !== remainingPlanKey ||
        definition.entities.some((entity) => entity.parentEntryId && entity.quantityFieldId)),
  );
  function add() {
    const custom = !definition.masterData && handlers.length > 0;
    const operation = custom ? 'custom' : 'save';
    onChange([
      ...commands,
      {
        id: designId(),
        name: custom ? handlers[0]!.name : commandNames.save,
        operation,
        enabled: true,
        positions: ['edit'],
        ...(custom ? { handler: handlers[0]!.key, bindings: {} } : {}),
      },
    ]);
  }
  return (
    <>
      <div className="sm-bd-note">
        标准操作沿用原有权限。自定义操作需要单独授权，仅对已保存的暂存单据生效。发布后变更处理器、参数、服务步骤、批量方式或反馈需使用新编码。
      </div>
      {commands.map((item, index) => {
        function update(patch: Partial<BillButtonCommand>) {
          onChange(
            commands.map((command) => (command === item ? { ...command, ...patch } : command)),
          );
        }
        function move(to: number) {
          const next = [...commands];
          next[index] = next[to]!;
          next[to] = item;
          onChange(next);
        }
        const handler = handlers.find((entry) => entry.key === item.handler);
        return (
          <div
            className="sm-bd-binding"
            key={index}
            data-focused={focusId === item.id || undefined}
            ref={focusId === item.id ? focusCommand : undefined}
          >
            <div className="sm-bd-row">
              <Switch
                size="small"
                aria-label="启用按钮"
                checked={item.enabled}
                onChange={(enabled) => update({ enabled })}
              />
              <Space size={0}>
                <Button
                  type="link"
                  size="small"
                  disabled={index === 0}
                  onClick={() => move(index - 1)}
                >
                  上移
                </Button>
                <Button
                  type="link"
                  size="small"
                  disabled={index === commands.length - 1}
                  onClick={() => move(index + 1)}
                >
                  下移
                </Button>
                <Button
                  type="link"
                  size="small"
                  danger
                  onClick={() => onChange(commands.filter((entry) => entry !== item))}
                >
                  移除
                </Button>
              </Space>
            </div>
            <Property title="绑定操作">
              <Select
                aria-label="绑定操作"
                value={item.operation}
                options={operations.map(([value, label]) => ({ value, label }))}
                onChange={(operation: BillButtonCommand['operation']) =>
                  update({
                    operation,
                    name: commandNames[operation],
                    positions: [positionsOf(operation)[0]!],
                    handler: operation === 'custom' ? handlers[0]?.key : undefined,
                    bindings: operation === 'custom' ? {} : undefined,
                    enabledWhen: undefined,
                    steps: undefined,
                    batchMode: undefined,
                    notifyAfterCommit: undefined,
                  })
                }
              />
            </Property>
            <Property title="操作编码">
              <Input
                aria-label="操作编码"
                value={item.id}
                maxLength={30}
                placeholder="小写字母开头，可含数字和下划线"
                onChange={(event) => update({ id: event.target.value })}
              />
            </Property>
            <Property title="按钮名称">
              <Input
                aria-label="按钮名称"
                value={item.name}
                maxLength={40}
                onChange={(event) => update({ name: event.target.value })}
              />
            </Property>
            <Property title="显示位置">
              <Select
                aria-label="显示位置"
                mode="multiple"
                value={item.positions}
                options={positionsOf(item.operation).map((value) => ({
                  value,
                  label: positionNames[value],
                }))}
                onChange={(positions) =>
                  update({
                    positions,
                    batchMode: positions.includes('list') ? item.batchMode : undefined,
                  })
                }
              />
            </Property>
            <Property title="图标">
              <Select
                aria-label="图标"
                allowClear
                placeholder="无"
                value={item.icon}
                options={Object.entries(iconLabels).map(([value, label]) => ({ value, label }))}
                onChange={(icon) => update({ icon })}
              />
            </Property>
            {item.operation === 'custom' && (
              <>
                <FieldConditions
                  label="可用条件"
                  fields={definition.entities[0]?.fields ?? []}
                  value={item.enabledWhen}
                  onChange={(enabledWhen) => update({ enabledWhen })}
                />
                <Property title="处理器">
                  <Select
                    aria-label="操作处理器"
                    value={item.handler}
                    options={handlers.map((entry) => ({
                      value: entry.key,
                      label: entry.name + ' · ' + entry.key,
                    }))}
                    onChange={(key) => update({ handler: key, bindings: {}, steps: undefined })}
                  />
                </Property>
                {handler?.parameters.map((parameter) => {
                  const writable = handler.writable.includes(parameter.key);
                  const candidates = commandFields(definition, item, parameter.key).filter(
                    (field) =>
                      parameter.types.includes(field.type) &&
                      (!writable || commandWritable(definition, field)),
                  );
                  return (
                    <Property
                      key={parameter.key}
                      title={parameter.name + (writable ? '（回填）' : '')}
                    >
                      <Select
                        aria-label={parameter.name}
                        placeholder={
                          item.handler === remainingPlanKey ? '选择分录字段' : '选择单头字段'
                        }
                        showSearch={{ optionFilterProp: 'label' }}
                        options={fieldOptions(candidates)}
                        value={item.bindings?.[parameter.key]}
                        onChange={(field) =>
                          update({
                            bindings:
                              item.handler === remainingPlanKey && parameter.key === 'quantity'
                                ? { quantity: field }
                                : item.handler === remainingPlanKey && parameter.key === 'allocated'
                                  ? { quantity: item.bindings?.quantity ?? '', allocated: field }
                                  : { ...item.bindings, [parameter.key]: field },
                          })
                        }
                      />
                    </Property>
                  );
                })}
                <ActionServices
                  definition={definition}
                  command={item}
                  catalog={catalog}
                  update={update}
                />
              </>
            )}
          </div>
        );
      })}
      <Button type="link" disabled={commands.length >= 32} onClick={add}>
        新增按钮
      </Button>
    </>
  );
}
