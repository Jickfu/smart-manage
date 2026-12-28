import { useState } from 'react';
import { Button, Flex, Input, Select } from 'antd';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useUserStore } from '@/stores/user';
import type { BillListFilter } from './listTypes';
import type { BillVersion } from './types';

interface Plan {
  name: string;
  filters: BillListFilter[];
}
interface Props {
  published: BillVersion & { orgId: string };
  filters: BillListFilter[];
  onLoad: (filters: BillListFilter[]) => void;
  valid: () => boolean;
  allowed: (item: BillListFilter) => boolean;
}

function readPlans(key: string, allowed: Props['allowed']): Plan[] {
  try {
    const plans: unknown = JSON.parse(sessionStorage.getItem(key) ?? '[]');
    if (!Array.isArray(plans)) return [];
    return plans.filter(
      (plan: Plan) =>
        typeof plan?.name === 'string' &&
        Array.isArray(plan.filters) &&
        plan.filters.length <= 20 &&
        plan.filters.every(
          (item) =>
            item &&
            Array.isArray(item.values) &&
            item.values.every((value) => typeof value === 'string') &&
            allowed(item),
        ),
    );
  } catch {
    return [];
  }
}

/** 查询方案仅属于当前浏览器会话，不同步到设计稿，也不把已下线字段带到新版本。 */
export default function BillListPlans({ published, filters, onLoad, valid, allowed }: Props) {
  const user = useUserStore((state) => state.userInfo?.id);
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const key = [
    'sm-bill-plans',
    user,
    published.orgId,
    published.objectKey,
    published.publishedVersion,
  ].join(':');
  const [plans, setPlans] = useState(() => readPlans(key, allowed));
  const [name, setName] = useState('');
  const current = plans.find((item) => item.name === name.trim());
  if (!user) return null;
  const write = (next: Plan[]) => {
    try {
      sessionStorage.setItem(key, JSON.stringify(next));
      setPlans(next);
      return true;
    } catch {
      feedback.warning('当前浏览器无法保存查询方案');
      return false;
    }
  };
  return (
    <Flex gap={8} wrap align="center">
      <Select<string>
        aria-label="个人方案"
        placeholder="本次会话的方案"
        className="sm-bill-plan-select"
        value={current?.name ?? null}
        options={plans.map((plan) => ({ value: plan.name, label: plan.name }))}
        onChange={(value) => {
          setName(value);
          onLoad(plans.find((plan) => plan.name === value)!.filters);
        }}
      />
      <Input
        aria-label="方案名称"
        className="sm-bill-plan-name"
        maxLength={40}
        placeholder="方案名称"
        value={name}
        onChange={(event) => setName(event.target.value)}
      />
      <Button
        type="link"
        disabled={!name.trim() || !filters.length}
        onClick={() => {
          if (!valid()) return;
          const save = () => {
            if (
              write([...plans.filter((item) => item !== current), { name: name.trim(), filters }])
            )
              feedback.success('查询方案已保存到本次会话');
          };
          if (!current) return save();
          void confirm({
            type: 'warning',
            title: '更新方案',
            description: '用当前查询条件覆盖“' + current.name + '”？',
            confirmText: '更新',
            onConfirm: save,
          });
        }}
      >
        {current ? '更新方案' : '保存方案'}
      </Button>
      <Button
        type="link"
        danger
        disabled={!current}
        onClick={() => {
          if (!current) return;
          void confirm({
            type: 'delete',
            title: '移除方案',
            description: '从本次会话移除“' + current.name + '”？',
            confirmText: '移除',
            onConfirm: () => {
              if (write(plans.filter((item) => item !== current))) setName('');
            },
          });
        }}
      >
        移除方案
      </Button>
    </Flex>
  );
}
