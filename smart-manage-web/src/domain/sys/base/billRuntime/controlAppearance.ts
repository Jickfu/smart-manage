import type { BillControl } from './types';
import './controlAppearance.css';

function dimension(value: number | undefined | null, min: number, max: number) {
  if (typeof value === 'number' && Number.isInteger(value) && value >= min && value <= max)
    return value;
}

/** 设计器与运行页使用相同的受限布局属性，导入的草稿始终作为数据处理。 */
export function controlLayout(control: BillControl) {
  const flex = control.type === 'Flex' || control.type === 'Card';
  return {
    'data-bill-flex': flex ? (control.direction ?? 'column') : undefined,
    'data-bill-wrap': flex && control.wrap ? 'wrap' : undefined,
    'data-bill-align': flex ? (control.align ?? undefined) : undefined,
    'data-bill-justify': flex ? (control.justify ?? undefined) : undefined,
    'data-bill-gap': flex ? dimension(control.gap, 0, 40) : undefined,
    'data-bill-grow': dimension(control.grow, 0, 12),
    'data-bill-width': dimension(control.width, 60, 1600),
  };
}

export function controlTitle(control: BillControl) {
  return {
    'data-bill-size': dimension(control.fontSize, 12, 32),
    'data-bill-bold': control.bold ?? undefined,
    'data-bill-color':
      control.color && /^#[0-9a-f]{6}$/i.test(control.color) ? control.color : undefined,
  };
}

/** 使用受限数据属性传递值域样式，任何导入值都不能直接成为 CSS 声明。 */
export function valueAppearance(control: BillControl) {
  const color = (value?: string | null) =>
    value && /^#[0-9a-f]{6}$/i.test(value) ? value : undefined;
  return {
    'data-bill-value-color': color(control.valueColor),
    'data-bill-value-background': color(control.valueBackground),
    'data-bill-value-align': control.valueAlign ?? undefined,
    'data-bill-value-size': dimension(control.valueFontSize, 12, 32),
  };
}
