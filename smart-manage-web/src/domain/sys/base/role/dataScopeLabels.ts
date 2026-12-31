const actions: Record<string, string> = {
  view: '查看',
  read: '读取',
  save: '保存',
  submit: '提交',
  delete: '删除',
};

export function dataScopeActionLabel(action: string) {
  return actions[action.toLowerCase()] ?? action;
}
