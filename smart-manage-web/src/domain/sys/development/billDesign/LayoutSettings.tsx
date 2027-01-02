import { InputNumber, Select, Switch } from 'antd';
import type { BillControl } from '../billRuntime/types';
import { fieldGridColumns } from '@/domain/common/page/edit/fieldGridColumns';
import Property from './Property';

export default function LayoutSettings({
  node,
  parent,
  update,
}: {
  node: BillControl;
  parent?: BillControl;
  update: (patch: Partial<BillControl>) => void;
}) {
  // 页面主体中的卡片各自是编辑页分区，只有相邻的普通控件共用一个伸缩容器。
  const sections = !parent && node.children?.some((child) => child.type === 'Card');
  if (sections && node.children?.every((child) => child.type === 'Card'))
    return <div className="sm-bd-note">卡片按大纲顺序纵向排列。请选择卡片设置内部布局。</div>;
  return (
    <>
      {sections && (
        <div className="sm-bd-note">
          卡片按大纲顺序纵向排列。以下设置分别作用于每组连续的非卡片控件。
        </div>
      )}
      {(node.type === 'Flex' || node.type === 'Card') && (
        <>
          <Property title="排列方向">
            <Select
              aria-label="排列方向"
              value={node.direction ?? 'column'}
              options={[
                { label: '水平', value: 'row' },
                { label: '垂直', value: 'column' },
              ]}
              onChange={(direction) => update({ direction })}
            />
          </Property>
          <Property title="允许换行">
            <Switch
              aria-label="允许换行"
              size="small"
              checked={node.wrap ?? false}
              onChange={(wrap) => update({ wrap })}
            />
          </Property>
          <Property title="间距">
            <InputNumber
              aria-label="间距"
              min={0}
              max={40}
              precision={0}
              placeholder="12"
              value={node.gap ?? null}
              suffix="px"
              onChange={(gap) => update({ gap })}
            />
          </Property>
          <Property title="主轴对齐">
            <Select
              aria-label="主轴对齐"
              value={node.justify ?? 'start'}
              options={[
                { label: '起点', value: 'start' },
                { label: '居中', value: 'center' },
                { label: '终点', value: 'end' },
                { label: '两端对齐', value: 'space-between' },
              ]}
              onChange={(justify) => update({ justify })}
            />
          </Property>
          <Property title="交叉轴">
            <Select
              aria-label="交叉轴"
              value={node.align ?? 'stretch'}
              options={[
                { label: '拉伸', value: 'stretch' },
                { label: '起点', value: 'start' },
                { label: '居中', value: 'center' },
                { label: '终点', value: 'end' },
              ]}
              onChange={(align) => update({ align })}
            />
          </Property>
        </>
      )}
      {node.type === 'FieldPanel' && (
        <Property title="最大列数">
          <Select
            aria-label="最大列数"
            value={node.maxColumns ?? 4}
            options={fieldGridColumns.map((value) => ({ value, label: value + ' 列' }))}
            onChange={(maxColumns) => update({ maxColumns })}
          />
        </Property>
      )}
      {parent?.type === 'FieldPanel' && (
        <Property title="字段占位">
          <Select
            aria-label="字段占位"
            value={node.fullWidth ? 4 : (node.columnSpan ?? 1)}
            options={[
              { label: '一列', value: 1 },
              { label: '跨两列', value: 2 },
              { label: '跨三列', value: 3 },
              { label: '整行', value: 4 },
            ]}
            onChange={(value: number) =>
              update({
                fullWidth: value === 4,
                columnSpan: value === 2 || value === 3 ? value : undefined,
              })
            }
          />
        </Property>
      )}
      {(parent?.type === 'Flex' || parent?.type === 'Card') && node.type !== 'Card' && (
        <>
          <Property title="放大比例">
            <InputNumber
              aria-label="放大比例"
              min={0}
              max={12}
              precision={0}
              value={node.grow ?? null}
              placeholder={parent.direction === 'row' && node.width == null ? '1' : '0'}
              onChange={(grow) => update({ grow })}
            />
          </Property>
        </>
      )}
      {(((parent?.type === 'Flex' || parent?.type === 'Card') && node.type !== 'Card') ||
        parent?.type === 'EntryTable') && (
        <Property title={parent.type === 'EntryTable' ? '列宽' : '宽度'}>
          <InputNumber
            aria-label="宽度"
            min={60}
            max={1600}
            precision={0}
            suffix="px"
            value={node.width ?? null}
            placeholder="自动"
            onChange={(width) => update({ width })}
          />
        </Property>
      )}
    </>
  );
}
