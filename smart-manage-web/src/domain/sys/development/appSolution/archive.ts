import type { DesignCatalog } from '../billDesign/types';
import { checkPluginBindings, readableDefinition } from '../billDesign/transfer';
import type { Plan } from './types';

export const archiveLimit = 2 * 1024 * 1024;

export function encodeArchive(file: File) {
  return new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(reader.error);
    reader.onload = () => resolve(String(reader.result).split(',')[1]!);
    reader.readAsDataURL(file);
  });
}

/** 目标服务无法直接感知当前浏览器的处理器版本，安装前复用设计器的契约校验。 */
export function preflightIssues(plan: Plan, catalog: DesignCatalog) {
  const issues = [...plan.issues];
  for (const definition of plan.definitions) {
    if (!readableDefinition(definition)) {
      issues.push('无法识别包中的单据定义，请核对格式和前端版本');
      continue;
    }
    const message = checkPluginBindings(definition, catalog);
    if (message) issues.push(definition.name + '（' + definition.objectKey + '） · ' + message);
  }
  return [...new Set(issues)];
}
