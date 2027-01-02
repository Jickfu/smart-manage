import { Button, Flex, Select, Typography } from 'antd';
import { clearQuantity, controlsQuantity, quantityPairs } from './mappingModel';
import type { Entry, SettingsProps } from './types';

interface Props extends Pick<
  SettingsProps,
  'source' | 'target' | 'value' | 'onChange' | 'disabled'
> {
  entry: Entry;
  onRepeat: () => void;
  onMapping: () => void;
}

export default function QuantityBinding({
  entry,
  value,
  onChange,
  source,
  target,
  disabled,
  onRepeat,
  onMapping,
}: Props) {
  const pairs = quantityPairs(entry, value, source, target);
  const bound = controlsQuantity(entry);
  const shared = value.entries.some(
    (item) => item !== entry && item.mode === 'EACH' && item.sourceEntryId === entry.sourceEntryId,
  );
  const valid =
    (!!value.allowRepeat || !!value.grouping) &&
    !shared &&
    pairs.some(
      (item) =>
        item.value === entry.targetQuantityFieldId && item.source === entry.sourceQuantityFieldId,
    );
  function change(fieldId?: string) {
    const pair = pairs.find((item) => item.value === fieldId);
    const next = pair
      ? { ...entry, sourceQuantityFieldId: pair.source, targetQuantityFieldId: pair.value }
      : clearQuantity(entry);
    onChange({ ...value, entries: value.entries.map((item) => (item === entry ? next : item)) });
  }
  return (
    <Flex align="center" gap="small" wrap>
      <span>分次下推</span>
      {(value.allowRepeat || value.grouping) && !shared && !!pairs.length && (
        <Select<string>
          className="sm-conversion-writeback-picker"
          aria-label="分次下推数量映射"
          disabled={disabled}
          value={valid ? entry.targetQuantityFieldId : undefined}
          allowClear
          showSearch={{ optionFilterProp: 'label' }}
          placeholder="不控制数量"
          options={pairs}
          onChange={change}
        />
      )}
      {bound && !valid ? (
        <>
          <Typography.Text type="danger">原数量映射已失效，请清除或重新选择。</Typography.Text>
          <Button type="link" size="small" disabled={disabled} onClick={() => change()}>
            清除数量控制
          </Button>
        </>
      ) : !value.allowRepeat && !value.grouping ? (
        <Button type="link" size="small" disabled={disabled} onClick={onRepeat}>
          先到“下推与反写”开启允许重复下推
        </Button>
      ) : shared ? (
        <Typography.Text type="secondary">
          该来源被多个目标分录使用，无法按量分次下推。
        </Typography.Text>
      ) : !pairs.length ? (
        <Button type="link" size="small" onClick={onMapping}>
          先在字段映射中直接关联两个整数或小数位相同的小数
        </Button>
      ) : (
        <Typography.Text type="secondary">
          {bound
            ? '按本规则逐行扣减剩余量，修改或删除目标行时同步调整。'
            : '选择计量单位相同的映射后，可勾选源行并填写本次数量。'}
        </Typography.Text>
      )}
    </Flex>
  );
}
