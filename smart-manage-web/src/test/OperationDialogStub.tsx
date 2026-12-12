import type { ReactNode } from 'react';

/** 工作台交互测试只关注确认内容和操作，弹窗挂载与动画由组件自身测试负责。 */
export default function OperationDialogStub({
  title,
  children,
  footer,
}: {
  title: ReactNode;
  children: ReactNode;
  footer: ReactNode;
}) {
  return (
    <div role="dialog">
      <div>{title}</div>
      {children}
      {footer}
    </div>
  );
}
