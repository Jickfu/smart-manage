import { useState } from 'react';
import { Button, Checkbox, Input, Segmented, Select } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { BillDefinition } from '../billRuntime/types';
import { arrangementScope, arrangeLayout, layoutTargets, type Arrangement } from './arrangeLayout';
import type { Change, DesignIndex } from './model';
import Property from './Property';

const captions = {
  Flex: '组合为伸缩容器',
  Card: '组合为卡片',
  FieldPanel: '拆分到新面板',
  move: '移入已有容器',
};

interface Props {
  definition: BillDefinition;
  index: DesignIndex;
  selected: string;
  onApply: (change: Change) => void;
  onClose: () => void;
}

export default function LayoutDialog({ definition, index, selected, onApply, onClose }: Props) {
  const feedback = useOperationFeedback();
  const scope = arrangementScope(index, selected);
  const [ids, setIds] = useState([selected]);
  const [kind, setKind] = useState<Arrangement>(scope?.kinds[0] ?? 'move');
  const [title, setTitle] = useState('');
  const [target, setTarget] = useState<string>();
  const [direction, setDirection] = useState<'row' | 'column'>('row');
  if (!scope) return null;
  const { parent, siblings, kinds } = scope;
  const targets = layoutTargets(definition.layout, index, parent, ids);
  const moving = kind === 'move';
  const group = kind === 'Card' || kind === 'Flex';
  const destination = targets.find((item) => item.value === target);
  const splitAll = kind === 'FieldPanel' && ids.length === siblings.length;
  const disabled = !ids.length || (moving && !destination) || splitAll;
  const actions: Arrangement[] = [...kinds, 'move'];
  function apply() {
    const result = arrangeLayout(definition, selected, { kind, ids, title, target, direction });
    if (typeof result === 'string') feedback.warning(result);
    else onApply(result);
  }
  return (
    <AppModal
      open
      title="调整布局"
      width={560}
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>取消</Button>
          <Button type="primary" disabled={disabled} onClick={apply}>
            确定
          </Button>
        </>
      }
    >
      <div className="sm-bd-dialog-content">
        <Property title="调整方式">
          <Select<Arrangement>
            aria-label="调整方式"
            value={kind}
            options={actions.map((value) => ({
              value,
              label: captions[value],
              disabled: value === 'move' && !targets.length,
            }))}
            onChange={(value) => {
              setKind(value);
              setDirection(value === 'Card' ? 'column' : 'row');
            }}
          />
        </Property>
        {moving ? (
          <Property title="目标容器">
            <Select
              aria-label="目标容器"
              value={destination?.value}
              disabled={!targets.length}
              placeholder={targets.length ? '选择要移入的容器' : '没有可用的容器'}
              showSearch={{ optionFilterProp: 'label' }}
              options={targets}
              onChange={setTarget}
            />
          </Property>
        ) : (
          <Property title={kind === 'Flex' ? '大纲名称' : '显示标题'}>
            <Input
              aria-label="新容器名称"
              placeholder={kind === 'Card' ? '卡片' : kind === 'Flex' ? '伸缩容器' : '字段分组'}
              value={title}
              maxLength={100}
              onChange={(event) => setTitle(event.target.value)}
            />
          </Property>
        )}
        {group && (
          <Property title="排列方向">
            <Segmented<'row' | 'column'>
              aria-label="排列方向"
              options={[
                { value: 'row', label: '水平' },
                { value: 'column', label: '垂直' },
              ]}
              value={direction}
              onChange={setDirection}
            />
          </Property>
        )}
        <div className="sm-bd-arrange-title">
          <Checkbox
            checked={ids.length === siblings.length}
            indeterminate={ids.length > 0 && ids.length < siblings.length}
            onChange={(event) =>
              setIds(event.target.checked ? siblings.map((item) => item.id) : [])
            }
          >
            {index.caption(parent)}
          </Checkbox>
          <span>
            已选 {ids.length} / {siblings.length}
          </span>
        </div>
        {splitAll && <div className="sm-bd-note">请在原字段布局面板中至少保留一个字段</div>}
        <div className="sm-bd-arrange-items">
          {siblings.map((item, offset) => {
            const field = item.fieldId ? index.fields.get(item.fieldId) : undefined;
            return (
              <Checkbox
                key={item.id}
                checked={ids.includes(item.id)}
                onChange={(event) =>
                  setIds(
                    event.target.checked ? [...ids, item.id] : ids.filter((id) => id !== item.id),
                  )
                }
              >
                {offset + 1}. {index.caption(item)}
                {field ? ' · ' + field.key : ''}
              </Checkbox>
            );
          })}
        </div>
        <div className="sm-bd-note">
          {moving
            ? '按大纲原顺序追加到目标容器末尾。'
            : group
              ? '按大纲原顺序组合，新容器放在首个选中项的位置。'
              : '新面板紧跟原面板，原面板至少保留一个字段。'}
        </div>
      </div>
    </AppModal>
  );
}
