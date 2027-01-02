/** 流程设计和方案审核共用的单据字段输入提示，不改变审批条件的文本或数值比较类型。 */
export interface ApprovalFieldHint {
  kind: 'ENUM' | 'BOOLEAN' | 'DATE' | 'DATETIME' | 'REFERENCE';
  options: { value: string; label: string; disabled: boolean }[];
}
