import { useState } from 'react';
import { Button, Checkbox, Flex, Select, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { BillObjectDetail, BillObjectField } from '../billObject/types';
import FilterSettings from './FilterSettings';
import { sourceRows } from './mappingModel';
import type { Aggregate, Mapping } from './types';

const labels = { SUM: '合计', COUNT: '计数', FIRST: '取首行' };
interface Props {
  source: BillObjectDetail;
  field: BillObjectField;
  mapping?: Mapping;
  onChange: (mapping?: Mapping) => void;
  disabled: boolean;
}
export default function AggregateSettings({ source, field, mapping, onChange, disabled }: Props) {
  const [draft, setDraft] = useState<Aggregate>();
  const current = mapping?.aggregate;
  const confirm = useOperationConfirm();
  const numeric = ['DECIMAL', 'INTEGER'].includes(field.type);
  if (!source.entries.length && !current) return '—';
  const apply = (aggregate?: Aggregate) => {
    const value =
      aggregate?.mode === 'COUNT' || (current && current.sourceEntryId !== aggregate?.sourceEntryId)
        ? undefined
        : mapping?.value;
    const onNull = mapping?.onNull ?? (field.required ? 'ERROR' : 'OMIT');
    onChange(
      !aggregate && !value
        ? undefined
        : {
            target: { scope: 'head', fieldId: field.id },
            aggregate,
            value,
            // 计数始终返回行数，不沿用原表达式可能已失效的空值策略。
            onNull:
              aggregate?.mode === 'COUNT' && field.required && !field.defaulted ? 'ERROR' : onNull,
          },
    );
    setDraft(undefined);
  };
  const save = (aggregate?: Aggregate) => {
    if (
      current &&
      current.sourceEntryId !== aggregate?.sourceEntryId &&
      (current.filter || mapping?.value)
    ) {
      void confirm({
        type: 'warning',
        title: '调整汇总范围',
        description: '更换或取消源分录将清除原有的行筛选和取值表达式。',
        confirmText: '继续',
        onConfirm: () => apply(aggregate),
      });
    } else apply(aggregate);
  };
  return (
    <>
      <Button
        type="link"
        disabled={disabled && !current}
        onClick={() =>
          setDraft(
            current ?? {
              sourceEntryId: source.entries[0]?.id ?? '',
              mode: numeric ? 'SUM' : 'FIRST',
              skipNull: false,
            },
          )
        }
      >
        {current ? labels[current.mode] : '设置汇总'}
      </Button>
      {draft && (
        <AppModal
          title={'分录汇总 · ' + field.name}
          open
          width={810}
          bodyMode="fixed"
          onCancel={() => setDraft(undefined)}
          footer={
            <>
              <Button disabled={false} onClick={() => setDraft(undefined)}>
                {disabled ? '关闭' : '取消'}
              </Button>
              {!disabled && current && <Button onClick={() => save()}>取消汇总</Button>}
              {!disabled && (
                <Button
                  type="primary"
                  disabled={!source.entries.some((item) => item.id === draft.sourceEntryId)}
                  onClick={() => save(draft)}
                >
                  确定
                </Button>
              )}
            </>
          }
        >
          <div className="sm-conversion-filter-scroll">
            <Flex vertical gap={12} className="sm-conversion-dialog-content">
              <Flex gap={12} align="center" wrap>
                <Typography.Text>源分录</Typography.Text>
                <Select
                  className="sm-conversion-choice"
                  disabled={disabled}
                  value={draft.sourceEntryId}
                  options={source.entries.map((item) => ({ label: item.name, value: item.id }))}
                  onChange={(sourceEntryId) =>
                    setDraft({ ...draft, sourceEntryId, filter: undefined })
                  }
                />
                <Typography.Text>合并方式</Typography.Text>
                <Select
                  className="sm-conversion-mode"
                  disabled={disabled}
                  value={draft.mode}
                  options={Object.entries(labels).map(([key, label]) => ({
                    label,
                    value: key,
                    disabled: !numeric && key !== 'FIRST',
                  }))}
                  onChange={(mode: Aggregate['mode']) =>
                    setDraft({ ...draft, mode, skipNull: false })
                  }
                />
                {draft.mode === 'SUM' && (
                  <Checkbox
                    disabled={disabled}
                    checked={draft.skipNull}
                    onChange={(event) => setDraft({ ...draft, skipNull: event.target.checked })}
                  >
                    跳过空值
                  </Checkbox>
                )}
              </Flex>
              <Typography.Text type="secondary">
                {draft.mode === 'COUNT'
                  ? '按筛选后的行数赋值，确认后清除原取值表达式。'
                  : '确认后可在映射行选择该源分录的字段。取首行时沿用源单的分录顺序。'}
              </Typography.Text>
              <Typography.Text>参与汇总的行</Typography.Text>
              <FilterSettings
                rows={sourceRows(source, draft.sourceEntryId)}
                value={draft.filter}
                onChange={(filter) => setDraft({ ...draft, filter })}
                disabled={disabled}
              />
            </Flex>
          </div>
        </AppModal>
      )}
    </>
  );
}
