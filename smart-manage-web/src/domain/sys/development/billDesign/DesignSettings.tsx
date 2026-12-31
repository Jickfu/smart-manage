import { useState } from 'react';
import { Button, Select, Switch, Tabs } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { BillBinding, BillDefinition } from '../billRuntime/types';
import CommandSettings from './CommandSettings';
import { checkCommands } from './commands';
import PluginBindings from './PluginBindings';
import { eventName } from './designOptions';
import PanelGroups from './PanelGroups';
import type { DesignCatalog } from './types';
import { checkPluginBindings } from './transfer';

export type SettingsTab = 'listPlugins' | 'operations' | 'plugins' | 'commands';
const operations = [
  { value: 'save', label: '保存（新增、修改）' },
  { value: 'submit', label: '提交' },
  { value: 'delete', label: '删除' },
];
interface SettingsProps {
  definition: BillDefinition;
  initialTab: SettingsTab;
  focus?: BillBinding;
  commandFocus?: string;
  catalog: DesignCatalog;
  onApply: (value: BillDefinition) => void;
  onClose: () => void;
}

export default function DesignSettings({
  definition,
  initialTab,
  focus,
  commandFocus,
  catalog,
  onApply,
  onClose,
}: SettingsProps) {
  const feedback = useOperationFeedback();
  const [tab, setTab] = useState<SettingsTab>(initialTab);
  const [operation, setOperation] = useState(
    initialTab === 'operations' ? (focus?.event.split('.')[0] ?? 'save') : 'save',
  );
  const [draft, setDraft] = useState(definition);
  const service = tab === 'operations';
  const scope = tab === 'plugins' ? 'form' : tab === 'listPlugins' ? 'list' : operation;
  const scoped = draft.plugins.filter((binding) => binding.event.startsWith(scope + '.'));
  const events =
    scope === 'form'
      ? [
          'init',
          'change',
          'unload',
          'buttonClick',
          'beforeOperation',
          'afterOperation',
          ...new Set(
            scoped
              .filter((binding) => binding.triggerId && binding.event !== 'form.change')
              .map((binding) => binding.event.slice('form.'.length)),
          ),
          ...(draft.attachments
            ? ['beforeUpload', 'afterUpload', 'beforeRemoveAttachment', 'afterRemoveAttachment']
            : []),
        ]
      : scope === 'list'
        ? [
            'beforeQuery',
            'afterQuery',
            'selectionChanged',
            'beforeOpen',
            'afterClose',
            'buttonClick',
            'beforeOperation',
            'afterOperation',
          ]
        : ['delete', 'enable', 'disable'].includes(operation)
          ? ['validate', 'afterWrite']
          : ['beforeWrite', 'validate', 'afterWrite'];
  function save() {
    if (draft.plugins !== definition.plugins || draft.operations !== definition.operations) {
      const error = checkPluginBindings(draft, catalog);
      if (error) {
        feedback.warning(error);
        return;
      }
    }
    const commandError = checkCommands(draft, catalog);
    if (commandError) {
      feedback.warning(commandError);
      return;
    }
    onApply(draft);
  }
  return (
    <AppModal
      open
      title={definition.masterData ? '基础资料设置' : '单据设置'}
      width={760}
      bodyMode="fixed"
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>取消</Button>
          <Button type="primary" onClick={save}>
            确定
          </Button>
        </>
      }
    >
      <Tabs
        className="sm-bd-setting-tabs"
        items={[
          { key: 'operations', label: '操作' },
          { key: 'commands', label: '按钮与操作' },
          { key: 'plugins', label: '编辑界面插件' },
          { key: 'listPlugins', label: '列表界面插件' },
        ]}
        activeKey={tab}
        onChange={(key) => setTab(key as SettingsTab)}
      />
      <div className="sm-bd-settings">
        {service && (
          <div className="sm-bd-operation">
            <Select
              aria-label="操作"
              value={operation}
              options={
                definition.masterData
                  ? [
                      { value: 'save', label: '保存（新增、修改）' },
                      { value: 'enable', label: '启用' },
                      { value: 'disable', label: '停用' },
                    ]
                  : operations
              }
              onChange={setOperation}
            />
            <Switch
              aria-label="启用操作"
              checked={draft.operations.includes(operation)}
              disabled={!!definition.masterData || operation === 'save'}
              size="small"
              onChange={(enabled) => {
                if (!enabled && draft.dataPolicy?.actions.includes(operation)) {
                  feedback.warning('请先在权限控制中移除此操作的数据范围');
                  return;
                }
                if (!enabled && operation === 'submit' && draft.attachments?.requiredOnSubmit) {
                  feedback.warning('请先关闭附件的提交必传');
                  return;
                }
                if (
                  !enabled &&
                  draft.commands?.some((command) => command.operation === operation)
                ) {
                  feedback.warning('请先移除当前操作的按钮');
                  return;
                }
                if (!enabled && scoped.length) {
                  feedback.warning('请先移除当前操作的服务插件');
                  return;
                }
                setDraft({
                  ...draft,
                  workflowEnabled:
                    !enabled && operation === 'submit' ? false : draft.workflowEnabled,
                  operations: enabled
                    ? [...draft.operations, operation]
                    : draft.operations.filter((item) => item !== operation),
                });
              }}
            />
            <span>启用操作</span>
            {operation === 'submit' && (
              <>
                <Switch
                  aria-label="提交时发起审批"
                  checked={draft.workflowEnabled ?? false}
                  disabled={!draft.operations.includes('submit')}
                  size="small"
                  onChange={(workflowEnabled) => setDraft({ ...draft, workflowEnabled })}
                />
                <span>提交时发起审批（需启用对应流程）</span>
              </>
            )}
          </div>
        )}
        {tab === 'commands' ? (
          <CommandSettings
            focusId={commandFocus}
            definition={draft}
            catalog={catalog}
            onChange={(commands) =>
              setDraft({ ...draft, commands: commands.length ? commands : undefined })
            }
          />
        ) : (
          (!service || draft.operations.includes(operation)) && (
            <PanelGroups
              scope={scope}
              items={events.map((stage) => {
                const event = scope + '.' + stage;
                return {
                  key: event,
                  label: eventName(event, definition),
                  children: (
                    <PluginBindings
                      definition={draft}
                      catalog={catalog}
                      event={event}
                      focusId={focus?.id}
                      onChange={(plugins) => setDraft({ ...draft, plugins })}
                    />
                  ),
                };
              })}
            />
          )
        )}
      </div>
    </AppModal>
  );
}
