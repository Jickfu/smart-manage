import type { InsightScope } from './insightTypes';
import WorkspaceVersions from './WorkspaceVersions';
import WorkspacePlugins from './WorkspacePlugins';
import './insight.css';

export default function WorkspaceInsight({
  mode,
  ...props
}: InsightScope & { mode: 'versions' | 'plugins' }) {
  if (!props.access.relations) return null;
  return mode === 'versions' ? (
    <WorkspaceVersions key={props.application} {...props} />
  ) : (
    <WorkspacePlugins key={props.application} {...props} />
  );
}
