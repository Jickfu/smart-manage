import { useMemo, useState } from 'react';
import { Button, ColorPicker, InputNumber, Select, TreeSelect } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { createThemeConfig } from '@/styles/theme';
import type { BillDefinition } from '../billRuntime/types';
import { batchFieldStyle, type DesignIndex, type FieldStyle } from './model';
import Property from './Property';

interface Props {
  definition: BillDefinition;
  selected: string;
  index: DesignIndex;
  onClose: () => void;
  onApply: (updated: BillDefinition) => void;
}

const textColor = createThemeConfig().token?.colorText;

export default function BatchFieldSettings({
  definition,
  selected,
  index,
  onClose,
  onApply,
}: Props) {
  const groups = useMemo(
    () =>
      Array.from(index.controls.values()).flatMap((container) => {
        if (container.type !== 'FieldPanel' && container.type !== 'EntryTable') return [];
        const children = (container.children ?? []).flatMap((node) => {
          const field = node.fieldId && index.fields.get(node.fieldId);
          return field ? [{ value: node.id, title: index.caption(node) + ' · ' + field.key }] : [];
        });
        return children.length
          ? [{ value: container.id, title: index.caption(container), children }]
          : [];
      }),
    [index],
  );
  const [ids, setIds] = useState<string[]>(() =>
    index.controls.get(selected)?.type === 'Field'
      ? [selected]
      : (groups.find((group) => group.value === selected)?.children.map((item) => item.value) ??
        []),
  );
  const [style, setStyle] = useState<FieldStyle>({});
  const update = (patch: FieldStyle) => setStyle((current) => ({ ...current, ...patch }));
  const disabled = !ids.length || !Object.values(style).some((value) => value !== undefined);
  return (
    <AppModal
      open
      title="批量设置"
      width={520}
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>取消</Button>
          <Button
            type="primary"
            disabled={disabled}
            onClick={() => onApply(batchFieldStyle(definition, ids, style))}
          >
            确定
          </Button>
        </>
      }
    >
      <div className="sm-bd-dialog-content">
        <Property title="字段控件">
          <TreeSelect<string[]>
            aria-label="字段控件"
            treeCheckable
            treeDefaultExpandAll
            allowClear
            maxTagCount={2}
            showCheckedStrategy={TreeSelect.SHOW_CHILD}
            placeholder="选择字段或整个分组"
            showSearch={{ treeNodeFilterProp: 'title' }}
            treeData={groups}
            value={ids}
            onChange={setIds}
          />
        </Property>
        {(['fontSize', 'valueFontSize'] as const).map((key) => {
          const label = key === 'fontSize' ? '标题字号' : '值域字号';
          return (
            <Property key={key} title={label}>
              <InputNumber
                aria-label={label}
                min={12}
                max={32}
                precision={0}
                suffix="px"
                placeholder="保持不变"
                value={style[key] ?? null}
                onChange={(size) => update({ [key]: size ?? undefined })}
              />
            </Property>
          );
        })}
        <Property title="标题字重">
          <Select
            aria-label="标题字重"
            allowClear
            placeholder="保持不变"
            value={style.bold == null ? undefined : Number(style.bold)}
            options={[
              { value: 0, label: '常规' },
              { value: 1, label: '加粗' },
            ]}
            onChange={(value) => update({ bold: value == null ? undefined : Boolean(value) })}
          />
        </Property>
        <Property title="值域对齐">
          <Select
            aria-label="值域对齐"
            allowClear
            placeholder="保持不变"
            value={style.valueAlign}
            options={[
              { value: 'left', label: '左对齐' },
              { value: 'center', label: '居中' },
              { value: 'right', label: '右对齐' },
            ]}
            onChange={(valueAlign) => update({ valueAlign })}
          />
        </Property>
        {(['color', 'valueColor', 'valueBackground'] as const).map((key) => (
          <Property
            key={key}
            title={{ color: '标题颜色', valueColor: '值域颜色', valueBackground: '值域背景' }[key]}
          >
            <ColorPicker
              allowClear
              disabledAlpha
              format="hex"
              showText={() => style[key] ?? '保持不变'}
              value={style[key] ?? (key === 'valueBackground' ? '#ffffff' : textColor)}
              onClear={() => update({ [key]: undefined })}
              onChangeComplete={(color) =>
                update({ [key]: color.cleared ? undefined : color.toHexString() })
              }
            />
          </Property>
        ))}
      </div>
    </AppModal>
  );
}
