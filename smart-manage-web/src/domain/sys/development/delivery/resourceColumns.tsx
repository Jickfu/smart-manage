import type { ReactNode } from 'react';
import { Tag, Tooltip } from 'antd';
import { resourceName, type DeliveryResource } from './resources';

/** 方案和发布计划的参照框、成员表共用资源身份及状态。各自决定依赖说明和版本选择方式。 */
export function resourceColumns<Row extends DeliveryResource>(
  selector: boolean,
  renderers: {
    hint?: (item: Row) => string | undefined;
    version?: (item: Row, label: string) => ReactNode;
  } = {},
) {
  return [
    {
      title: '资源类型',
      dataIndex: 'kind',
      width: 90,
      render: (_value: unknown, item: Row) => resourceName(item),
    },
    {
      title: '名称',
      dataIndex: 'name',
      width: selector ? undefined : 175,
      render: (_value: unknown, item: Row) => {
        const hint = selector && renderers.hint?.(item);
        return hint ? <Tooltip title={hint}>{item.name}</Tooltip> : item.name;
      },
    },
    { title: '编码', dataIndex: 'key', width: selector ? 158 : 210 },
    {
      title: '发布版本',
      dataIndex: 'version',
      width: selector ? 80 : 106,
      render: (_value: unknown, item: Row) => {
        const label = item.version ? 'V' + item.version : '—';
        return renderers.version?.(item, label) ?? label;
      },
    },
    {
      title: '状态',
      dataIndex: 'changed',
      width: 94,
      render: (_value: unknown, item: Row) => {
        if (item.missing) return <Tag color="error">不可用</Tag>;
        if (!item.changed) return '已发布';
        return <Tag color="warning">{item.version ? '有新草稿' : '未发布'}</Tag>;
      },
    },
  ];
}
