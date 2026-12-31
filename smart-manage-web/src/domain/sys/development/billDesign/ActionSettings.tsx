import type { BillBinding, BillControl, BillDefinition } from '../billRuntime/types';
import type { DesignCatalog } from './types';
import PanelGroups from './PanelGroups';
import PluginBindings from './PluginBindings';
import { eventName } from './designOptions';

interface Props {
  node: BillControl;
  definition: BillDefinition;
  catalog: DesignCatalog;
  onChange: (plugins: BillBinding[]) => void;
}

export default function ActionSettings({ node, ...settings }: Props) {
  const events = node.type === 'Field' ? ['form.change'] : ['form.init', 'form.unload'];
  return (
    <PanelGroups
      scope="actions"
      items={events.map((event) => ({
        key: event,
        label: eventName(event, settings.definition),
        children: (
          <PluginBindings {...settings} event={event} triggerId={node.fieldId ?? undefined} />
        ),
      }))}
    />
  );
}
