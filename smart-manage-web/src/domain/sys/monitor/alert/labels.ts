export const statusLabels: Record<string, string> = {
  PENDING: '待触发',
  FIRING: '告警中',
  RECOVERED: '已恢复',
  CLOSED: '已关闭',
};
export const scopeLabels: Record<string, string> = {
  HOST: '主机',
  INSTANCE: '应用实例',
  DATABASE: '数据库',
};
export const severityLabels: Record<string, string> = {
  INFO: '提示',
  WARNING: '警告',
  CRITICAL: '严重',
};
export const optionsFor = (labels: Record<string, string>) =>
  Object.entries(labels).map(([value, label]) => ({ value, label }));
export const severityColor: Record<string, string> = {
  INFO: 'blue',
  WARNING: 'warning',
  CRITICAL: 'error',
};
