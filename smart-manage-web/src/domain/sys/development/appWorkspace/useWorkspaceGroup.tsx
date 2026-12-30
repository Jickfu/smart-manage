import { useState } from 'react';
import { Checkbox, Tooltip } from 'antd';
import './workspace.css';

export interface WorkspaceOrigin {
  workspaceGroupId?: string;
  workspaceGroupName?: string;
}

/** 归组只随首次保存提交。原分组失效时由用户取消勾选，保留编辑内容并显式保存到未分组。 */
export function useWorkspaceGroup(origin: WorkspaceOrigin | undefined, disabled: boolean) {
  const [checked, setChecked] = useState(true);
  const groupId = origin?.workspaceGroupId;
  const label = origin?.workspaceGroupName
    ? '归入“' + origin.workspaceGroupName + '”'
    : '归入所选分组';
  return {
    id: checked ? groupId : undefined,
    reset: () => setChecked(true),
    choice: groupId ? (
      <Tooltip title={label + '，取消勾选后保存到未分组'}>
        <Checkbox
          disabled={disabled}
          checked={checked}
          aria-label="归入所选分组"
          onChange={(event) => setChecked(event.target.checked)}
        >
          <span className="sm-workspace-group-label">{label}</span>
        </Checkbox>
      </Tooltip>
    ) : null,
  };
}
