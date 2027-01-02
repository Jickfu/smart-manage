import type { HTMLAttributes } from 'react';
import { Space } from 'antd';

/** 画布与预览在现有页面内模拟编辑操作栏，不能另开编辑页或注册真实写入命令。 */
export function BillCommandBar({ children, ...props }: HTMLAttributes<HTMLDivElement>) {
  return (
    <div className="sm-edit-header sm-bill-command-bar" {...props}>
      <div className="sm-edit-header-actions">
        <Space wrap>{children}</Space>
      </div>
    </div>
  );
}
