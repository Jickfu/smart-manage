import { useState } from 'react';
import { Button, Flex, Input, Select } from 'antd';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useUserStore } from '@/stores/user';
import './personalPlans.css';
interface Plan<Filters> {
  name: string;
  filters: Filters;
}
interface Props<Filters> {
  prefix: 'bill' | 'report';
  resource: string;
  orgId: string;
  version: number;
  filters: Filters;
  onLoad: (filters: Filters) => void;
  valid: () => boolean;
  disabled: boolean;
  allowed: (filters: Filters) => boolean;
}

function readPlans<Filters>(key: string, allowed: Props<Filters>['allowed']): Plan<Filters>[] {
  try {
    const plans: unknown = JSON.parse(sessionStorage.getItem(key) ?? '[]');
    if (!Array.isArray(plans)) return [];
    return plans.filter(
      (plan: Plan<Filters>) => typeof plan?.name === 'string' && allowed(plan.filters),
    );
  } catch {
    return [];
  }
}

/** 查询方案仅属于当前浏览器会话，版本、组织或用户变化时重新读取。 */
export default function PersonalPlans<Filters>(props: Props<Filters>) {
  const user = useUserStore((state) => state.userInfo?.id);
  if (!user) return null;
  const storageKey = [
    'sm-' + props.prefix + '-plans',
    user,
    props.orgId,
    props.resource,
    props.version,
  ].join(':');
  return <ScopedPlans key={storageKey} storageKey={storageKey} {...props} />;
}
function ScopedPlans<Filters>({
  storageKey: key,
  filters,
  onLoad,
  valid,
  allowed,
  disabled,
}: Props<Filters> & { storageKey: string }) {
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const [plans, setPlans] = useState(() => readPlans(key, allowed));
  const [name, setName] = useState('');
  const current = plans.find((item) => item.name === name.trim());

  const write = (next: Plan<Filters>[]) => {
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
        disabled={!name.trim() || disabled}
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
