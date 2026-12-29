import { useState, type ReactNode } from 'react';
import { PanelSession } from './panelSession';
import { Button, ConfigProvider } from 'antd';
import LeftOutlined from '@ant-design/icons/LeftOutlined';
import RightOutlined from '@ant-design/icons/RightOutlined';

/** 两侧收起只改变布局，不卸载属性编辑器或树的选中状态。 */
export default function DesignerWorkspace({
  left,
  right,
  children,
}: {
  left: ReactNode;
  right: ReactNode;
  children: ReactNode;
}) {
  const groups = useState<Record<string, string[]>>({});
  const [hideLeft, setHideLeft] = useState(false);
  const [hideRight, setHideRight] = useState(false);
  const toggle = (side: 'left' | 'right', hidden: boolean, onToggle: (value: boolean) => void) => {
    const label = (hidden ? '展开' : '收起') + (side === 'left' ? '设计工具' : '属性设置');
    return (
      <Button
        type="text"
        className={'sm-bd-toggle sm-bd-toggle-' + side}
        aria-label={label}
        title={label}
        aria-expanded={!hidden}
        icon={(side === 'left') !== hidden ? <LeftOutlined /> : <RightOutlined />}
        onClick={() => onToggle(!hidden)}
      />
    );
  };
  return (
    <PanelSession value={groups}>
      <div className="sm-bd-workspace" data-left-hidden={hideLeft} data-right-hidden={hideRight}>
        <div className="sm-bd-side" hidden={hideLeft}>
          <ConfigProvider variant="underlined">{left}</ConfigProvider>
        </div>
        <div className="sm-bd-center">
          {toggle('left', hideLeft, setHideLeft)}
          {children}
          {toggle('right', hideRight, setHideRight)}
        </div>
        <div className="sm-bd-side" hidden={hideRight}>
          <ConfigProvider variant="underlined">{right}</ConfigProvider>
        </div>
      </div>
    </PanelSession>
  );
}
