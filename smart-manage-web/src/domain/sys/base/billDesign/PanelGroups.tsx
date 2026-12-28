import { useContext, useState, type ReactNode } from 'react';
import { PanelSession } from './panelSession';
import { Collapse, ConfigProvider } from 'antd';
import CaretRightOutlined from '@ant-design/icons/CaretRightOutlined';

// 侧栏的可用宽度仅 280px，局部收窄业务卡片的内容留白。
const panelTheme = {
  components: { Collapse: { contentPadding: '0 12px 8px', paddingSM: 0, headerPadding: '12px' } },
};

interface PanelGroupsProps {
  scope: string;
  searching?: boolean;
  items: { key: string; label: string; children: ReactNode }[];
}

/** 折叠状态仅属于当前面板会话，搜索展开不改变用户原有选择。 */
export default function PanelGroups({ scope, items, searching }: PanelGroupsProps) {
  const local = useState<Record<string, string[]>>({});
  const [closed, setClosed] = useContext(PanelSession) ?? local;
  const keys = items.map((item) => item.key);
  const active = keys.filter((key) => searching || !closed[scope]?.includes(key));
  return (
    <ConfigProvider theme={panelTheme}>
      <Collapse
        ghost
        className="sm-bd-groups"
        classNames={{ header: 'sm-bd-group-header' }}
        activeKey={active}
        onChange={(next) => {
          if (!searching)
            setClosed((current) => ({
              ...current,
              [scope]: [
                ...(current[scope] ?? []).filter((key) => !keys.includes(key)),
                ...keys.filter((key) => !next.includes(key)),
              ],
            }));
        }}
        items={items.map((item) => ({
          ...item,
          showArrow: false,
          label: (
            <span className="sm-bd-group-title">
              {item.label}
              <CaretRightOutlined rotate={active.includes(item.key) ? 90 : 0} />
            </span>
          ),
        }))}
      />
    </ConfigProvider>
  );
}
