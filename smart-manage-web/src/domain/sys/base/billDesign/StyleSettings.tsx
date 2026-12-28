import { Button, ColorPicker, InputNumber, Select, Switch } from 'antd';
import { createThemeConfig } from '@/styles/theme';
import type { BillControl } from '../billRuntime/types';
import Property from './Property';
import PanelGroups from './PanelGroups';

// ColorPicker 开启纯色模式后需要不透明的初始值，未设置时沿用项目文字色。
const titleColor = createThemeConfig().token?.colorText;

interface Props {
  node: BillControl;
  update: (patch: Partial<BillControl>) => void;
}
export default function StyleSettings({ node, update }: Props) {
  return (
    <PanelGroups
      scope="style"
      items={[
        {
          key: 'title',
          label: '标题样式',
          children: (
            <>
              <Property title="字号">
                <InputNumber
                  aria-label="字号"
                  min={12}
                  max={32}
                  precision={0}
                  suffix="px"
                  placeholder="默认"
                  value={node.fontSize ?? null}
                  onChange={(fontSize) => update({ fontSize })}
                />
              </Property>
              <Property title="加粗">
                <Switch
                  aria-label="加粗"
                  size="small"
                  checked={node.bold ?? false}
                  onChange={(bold) => update({ bold })}
                />
              </Property>
              <Property title="文字颜色">
                <ColorPicker
                  allowClear
                  key={node.id}
                  showText={() => node.color ?? '跟随主题'}
                  format="hex"
                  disabledAlpha
                  value={node.color ?? titleColor}
                  onClear={() => update({ color: undefined })}
                  onChangeComplete={(color) =>
                    update({
                      color: color.cleared ? undefined : color.toHexString(),
                    })
                  }
                />
              </Property>
              <Button
                type="link"
                onClick={() =>
                  update({
                    fontSize: undefined,
                    bold: undefined,
                    color: undefined,
                  })
                }
              >
                恢复默认样式
              </Button>
            </>
          ),
        },
        ...(node.type === 'Field'
          ? [
              {
                key: 'value',
                label: '值域样式',
                children: <ValueStyle node={node} update={update} />,
              },
            ]
          : []),
      ]}
    />
  );
}

function ValueStyle({ node, update }: Props) {
  return (
    <>
      <Property title="值字号">
        <InputNumber
          aria-label="值字号"
          min={12}
          max={32}
          precision={0}
          suffix="px"
          value={node.valueFontSize ?? null}
          placeholder="默认"
          onChange={(valueFontSize) => update({ valueFontSize })}
        />
      </Property>
      <Property title="对齐方式">
        <Select
          aria-label="对齐方式"
          allowClear
          placeholder="默认"
          value={node.valueAlign ?? undefined}
          options={[
            { value: 'left', label: '左对齐' },
            { value: 'center', label: '居中' },
            { value: 'right', label: '右对齐' },
          ]}
          onChange={(valueAlign) => update({ valueAlign })}
        />
      </Property>
      {(['valueColor', 'valueBackground'] as const).map((key) => (
        <Property key={key} title={key === 'valueColor' ? '前景色' : '背景色'}>
          <ColorPicker
            key={node.id}
            allowClear
            disabledAlpha
            format="hex"
            showText={() => node[key] ?? '跟随主题'}
            value={node[key] ?? (key === 'valueColor' ? titleColor : '#ffffff')}
            onClear={() => update({ [key]: undefined })}
            onChangeComplete={(color) =>
              update({ [key]: color.cleared ? undefined : color.toHexString() })
            }
          />
        </Property>
      ))}
      <Button
        type="link"
        onClick={() =>
          update({
            valueColor: undefined,
            valueBackground: undefined,
            valueAlign: undefined,
            valueFontSize: undefined,
          })
        }
      >
        恢复默认值域
      </Button>
    </>
  );
}
