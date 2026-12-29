import type { ReactNode } from 'react';

export default function Property({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="sm-bd-property">
      <span>{title}</span>
      <div>{children}</div>
    </div>
  );
}
