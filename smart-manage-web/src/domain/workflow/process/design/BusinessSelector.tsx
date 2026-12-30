import { useMemo } from 'react';
import RefSelector from '@/domain/common/component/RefSelector';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { designApi } from './api';
import { businessCatalog } from './businessCatalog';
import type { Business } from './types';

interface Props {
  businesses: Business[];
  value?: string;
  disabled?: boolean;
  onChange: (businessType: string) => void;
}

export default function BusinessSelector({ businesses, value, disabled, onChange }: Props) {
  const selector = useMemo(() => {
    const catalog = businessCatalog(businesses);
    return defineRefSelector<Business>({
      selectorKey: ['workflow', 'business', catalog.scopeKey],
      modalTitle: '选择业务单据',
      mode: 'tree-table',
      treeData: catalog.treeData,
      defaultTreeKey: 'all',
      fetchFn: ({ parentId, ...params }) =>
        // “全部”也只在本次可选目录内分页，不能越过工作台限定的应用。
        designApi.businessPage({
          ...params,
          businessTypes: catalog.businessTypes(parentId) ?? businesses.map((item) => item.key),
        }),
      displayRender: (record) => record.name,
      fieldNames: { key: 'key', label: 'name' },
      columns: [
        { title: '业务单据', dataIndex: 'name' },
        { title: '所属领域', dataIndex: 'domainName', width: 115 },
        { title: '所属应用', dataIndex: 'appName', width: 125 },
        { title: '所属功能', dataIndex: 'featureName', width: 155 },
      ],
    });
  }, [businesses]);
  const selected = businesses.find((item) => item.key === value);
  return (
    <RefSelector
      {...selector}
      disabled={disabled}
      placeholder="选择业务单据"
      value={selected ? { key: selected.key, name: selected.name } : null}
      onChange={(record) => onChange(!Array.isArray(record) && record ? String(record.key) : '')}
    />
  );
}
