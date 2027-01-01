import { Input } from 'antd';
import RefSelector from '@/domain/common/component/RefSelector';
import type { Choice, Replacement } from './types';

export function TargetCode({
  row,
  update,
  options,
  revision,
}: {
  row: { choice: Choice; missing: boolean; name: string };
  update?: (next: Choice) => void;
  options: Replacement[];
  revision: number;
}) {
  const { choice } = row;
  const { targetKey } = choice;
  if (!update || row.missing || choice.action === 'SHARE' || row.choice.kind === 'HOME')
    return targetKey || '—';
  if (choice.action === 'REPLACE') {
    const available = options.filter((item) => item.key !== row.choice.key);
    return (
      <RefSelector<Replacement>
        modalTitle="选择替换资料"
        placeholder="请选择已发布的资料"
        selectorKey={['release-replacement', revision, row.choice.key]}
        fieldNames={{ key: 'key', label: 'name' }}
        value={
          available.find((item) => item.key === targetKey) ??
          (targetKey ? { key: targetKey, name: targetKey } : null)
        }
        displayRender={(item) => item.key}
        fetchFn={async ({ pageNum, pageSize, keyword }) => {
          const word = keyword?.trim().toLowerCase();
          const matches = available.filter(
            (item) =>
              !word || [item.key, item.name].some((value) => value.toLowerCase().includes(word)),
          );
          return {
            records: matches.slice((pageNum - 1) * pageSize, pageNum * pageSize),
            total: matches.length,
          };
        }}
        columns={[
          { title: '名称', dataIndex: 'name', width: 220 },
          { title: '编码', dataIndex: 'key' },
        ]}
        onChange={(item) => {
          if (!Array.isArray(item)) update({ ...choice, targetKey: item?.key ?? '' });
        }}
      />
    );
  }
  return (
    <Input
      variant="underlined"
      aria-label={row.name + '目标编码'}
      placeholder="请填写目标编码"
      value={targetKey}
      onChange={(event) => update({ ...choice, targetKey: event.target.value })}
    />
  );
}
