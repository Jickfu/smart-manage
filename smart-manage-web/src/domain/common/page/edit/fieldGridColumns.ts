/** 公共表单、布局属性和设计文件校验共用同一组列数。 */
export const fieldGridColumns = [1, 2, 3, 4] as const;
export type FieldGridColumns = (typeof fieldGridColumns)[number];
