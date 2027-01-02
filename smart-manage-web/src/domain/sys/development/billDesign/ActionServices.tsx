import { Button, Input, Select, Space, Switch } from 'antd';
import type {
  BillActionInput,
  BillActionStep,
  BillButtonCommand,
  BillDefinition,
} from '../billRuntime/types';
import type { DesignCatalog } from './types';
import { commandWritable, remainingPlanKey, serviceInputs, matchesInput } from './commands';
import { fieldOptions } from './designOptions';
import FieldConditions from './FieldConditions';
import Property from './Property';
import { designId } from './model';

interface Props {
  definition: BillDefinition;
  command: BillButtonCommand;
  catalog: DesignCatalog;
  update: (patch: Partial<BillButtonCommand>) => void;
}

export default function ActionServices(props: Props) {
  const { definition, command, catalog, update } = props;
  const services = (catalog.commands ?? []).filter(
    (item) =>
      item.events.includes('command.service') &&
      (command.handler !== remainingPlanKey || item.preparation),
  );
  const steps = command.steps ?? [];
  function setSteps(items: BillActionStep[]) {
    update({ steps: items.length ? items : undefined });
  }
  return (
    <>
      <div className="sm-bd-note">独立权限 · command_{command.id}</div>
      {command.positions.includes('list') && (
        <Property title="列表执行">
          <Select<'SINGLE' | 'EACH' | 'GROUP'>
            aria-label="列表执行"
            value={command.batchMode ?? 'SINGLE'}
            options={[
              { value: 'SINGLE', label: '仅一张' },
              { value: 'EACH', label: '逐单提交，失败继续' },
              { value: 'GROUP', label: '整组提交，失败全退' },
            ]}
            onChange={(mode) => update({ batchMode: mode === 'SINGLE' ? undefined : mode })}
          />
        </Property>
      )}
      <div className="sm-bd-note">
        服务与插件 · 处理器先执行，再按下列顺序回填，最后执行保存校验和服务插件。
      </div>
      {steps.map((step, index) => {
        const handler = services.find((service) => service.key === step.handler);
        const section = definition.entities.find((entity) => entity.id === step.entityId);
        function patch(change: Partial<BillActionStep>) {
          setSteps(steps.map((item) => (item === step ? { ...step, ...change } : item)));
        }
        function move(position: number) {
          const next = steps.slice();
          next[index] = steps[position]!;
          next[position] = step;
          setSteps(next);
        }
        return (
          <div key={step.id} className="sm-bd-binding">
            <div className="sm-bd-row">
              <span>步骤 {index + 1}</span>
              <Space size={0}>
                <Button
                  size="small"
                  type="link"
                  disabled={index === 0}
                  onClick={() => move(index - 1)}
                >
                  上移
                </Button>
                <Button
                  size="small"
                  type="link"
                  disabled={index === steps.length - 1}
                  onClick={() => move(index + 1)}
                >
                  下移
                </Button>
                <Button
                  size="small"
                  type="link"
                  danger
                  onClick={() => setSteps(steps.filter((item) => item !== step))}
                >
                  移除
                </Button>
              </Space>
            </div>
            <Property title="服务">
              <Select
                aria-label="操作服务"
                showSearch={{ optionFilterProp: 'label' }}
                options={services.map((item) => ({
                  label: item.name + ' · ' + item.key,
                  value: item.key,
                }))}
                value={step.handler}
                onChange={(handler) => patch({ handler, inputs: {}, outputs: {} })}
              />
            </Property>
            <Property title="执行范围">
              <Select
                aria-label="服务执行范围"
                options={definition.entities.map((item) => ({
                  label: item.key === 'head' ? '每张单据一次' : item.name + ' · 每行一次',
                  value: item.id,
                }))}
                value={step.entityId}
                onChange={(entityId) => patch({ entityId, inputs: {}, outputs: {}, when: null })}
              />
            </Property>
            <FieldConditions
              label="执行条件"
              fields={section?.fields ?? []}
              value={step.when}
              onChange={(when) => patch({ when })}
            />
            {handler?.parameters.map((param) => {
              const options = serviceInputs(
                definition,
                command,
                catalog,
                step,
                index,
                param.types[0]!,
              );
              const input = step.inputs[param.key];
              const selected = options.findIndex(({ input: option }) =>
                matchesInput(option, input),
              );
              function setInput(value: BillActionInput) {
                patch({ inputs: { ...step.inputs, [param.key]: value } });
              }
              return (
                <div key={param.key}>
                  <Property title={param.name}>
                    <Select
                      aria-label={param.name + '来源'}
                      showSearch={{ optionFilterProp: 'label' }}
                      placeholder="选择参数来源"
                      options={options.map((option, position) => ({
                        value: position,
                        label: option.label,
                      }))}
                      value={selected < 0 ? undefined : selected}
                      onChange={(position) => setInput(options[position]!.input)}
                    />
                  </Property>
                  {input?.kind === 'LITERAL' && (
                    <Property title="固定值">
                      {param.types[0] === 'BOOLEAN' ? (
                        <Switch
                          aria-label="固定布尔值"
                          checked={input.literal === true}
                          onChange={(literal) => setInput({ ...input, literal })}
                        />
                      ) : (
                        <Input
                          aria-label="固定值"
                          value={String(input.literal ?? '')}
                          placeholder={param.types[0] === 'DATE' ? '年-月-日' : param.name}
                          maxLength={4000}
                          onChange={(event) => setInput({ ...input, literal: event.target.value })}
                        />
                      )}
                    </Property>
                  )}
                  {handler.writable.includes(param.key) && (
                    <Property title={param.name + '回填'}>
                      <Select
                        allowClear
                        aria-label={param.name + '回填字段'}
                        showSearch={{ optionFilterProp: 'label' }}
                        placeholder="仅供后续步骤使用"
                        options={fieldOptions(
                          (section?.fields ?? []).filter(
                            (field) =>
                              param.types.includes(field.type) &&
                              commandWritable(definition, field),
                          ),
                        )}
                        value={step.outputs[param.key]}
                        onChange={(field) => {
                          const outputs = { ...step.outputs };
                          if (field) outputs[param.key] = field;
                          else delete outputs[param.key];
                          patch({ outputs });
                        }}
                      />
                    </Property>
                  )}
                </div>
              );
            })}
          </div>
        );
      })}
      <Button
        type="link"
        disabled={!services.length || steps.length >= 16}
        onClick={() =>
          setSteps([
            ...steps,
            {
              id: designId(),
              handler: services[0]!.key,
              entityId: definition.entities[0]!.id,
              inputs: {},
              outputs: {},
            },
          ])
        }
      >
        添加服务
      </Button>
      <Property title="完成反馈">
        <Switch
          aria-label="提交后站内通知"
          checked={!!command.notifyAfterCommit}
          onChange={(notifyAfterCommit) =>
            update({ notifyAfterCommit: notifyAfterCommit || undefined })
          }
        />{' '}
        通知本人
      </Property>
    </>
  );
}
