import type { BillBinding, BillControl, BillDefinition } from '../billRuntime/types';
import type { DesignCatalog } from './types';
import PanelGroups from './PanelGroups';
import PluginBindings from './PluginBindings';
import { isReference } from '../billRuntime/billValues';
import { eventName } from './designOptions';

interface Props {
  node: BillControl;
  definition: BillDefinition;
  catalog: DesignCatalog;
  onChange: (plugins: BillBinding[]) => void;
}

export default function ActionSettings({ node, ...settings }: Props) {
  const field = settings.definition.entities
    .flatMap((item) => item.fields)
    .find((item) => item.id === node.fieldId);
  const events =
    node.type === 'EntryTable'
      ? ['AddRow', 'CopyRow', 'DeleteRow', 'MoveRow'].flatMap((stage) => [
          'form.before' + stage,
          'form.after' + stage,
        ])
      : node.type === 'Field'
        ? [
            'form.change',
            ...(field && isReference(field) ? ['form.beforeReference', 'form.afterReference'] : []),
          ]
        : [
            'form.init',
            'form.unload',
            'form.buttonClick',
            'form.beforeOperation',
            'form.afterOperation',
            ...(settings.definition.attachments
              ? [
                  'form.beforeUpload',
                  'form.afterUpload',
                  'form.beforeRemoveAttachment',
                  'form.afterRemoveAttachment',
                ]
              : []),
          ];
  return (
    <PanelGroups
      scope="actions"
      items={events.map((event) => ({
        key: event,
        label: eventName(event, settings.definition),
        children: (
          <PluginBindings
            {...settings}
            event={event}
            triggerId={
              node.type === 'EntryTable'
                ? (node.entityId ?? undefined)
                : (node.fieldId ?? undefined)
            }
          />
        ),
      }))}
    />
  );
}
