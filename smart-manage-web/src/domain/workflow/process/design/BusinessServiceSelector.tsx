import { useMemo } from 'react';
import RefSelector from '@/domain/common/component/RefSelector';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { designApi } from './api';
import { serviceCatalog } from './businessCatalog';
import { selectedService } from './model';
import type { Business, BusinessService } from './types';

interface Props {
  business?: Business;
  value?: string;
  disabled?: boolean;
  onChange: (service?: string) => void;
}

export default function BusinessServiceSelector({ business, value, disabled, onChange }: Props) {
  const selected = selectedService(business, value);
  const selector = useMemo(() => {
    const businessType = business?.key ?? '';
    const definitionId = business?.boundDefinitionId;
    const catalog = serviceCatalog(business?.services ?? []);
    return defineRefSelector<BusinessService>({
      selectorKey: [
        'workflow',
        'business-services',
        businessType,
        definitionId ?? '',
        catalog.scopeKey,
        // 同一提供方可新增或重新发布转换服务，目录层级不变时也不能复用旧版本的选项。
        business?.services?.map(({ key, revision }) => [key, revision]),
      ],
      modalTitle: '选择业务服务',
      mode: 'tree-table',
      treeData: catalog.treeData,
      defaultTreeKey: 'all',
      fetchFn: ({ parentId, ...params }) =>
        designApi.servicePage({
          ...params,
          businessType,
          definitionId,
          businessTypes: catalog.businessTypes(parentId),
        }),
      displayRender: (record) => record.name,
      fieldNames: { key: 'key', label: 'name' },
      columns: [
        { title: '服务名称', dataIndex: 'name' },
        { title: '服务编码', dataIndex: 'code', width: 155 },
        {
          title: '版本',
          dataIndex: 'revision',
          width: 72,
          render: (_, record) => (record.revision ? 'V' + record.revision : '—'),
        },
        { title: '所属功能', dataIndex: 'featureName', width: 130 },
        {
          title: '可用范围',
          dataIndex: 'privateToDocument',
          width: 90,
          render: (_, record) => (record.privateToDocument ? '单据私有' : '公开'),
        },
      ],
    });
  }, [business]);
  return (
    <RefSelector
      {...selector}
      placeholder={business?.services?.length ? '选择业务服务' : '当前业务未开放服务'}
      // 切换业务单据后须允许清除失效服务，保留已填写的脚本和连线。
      disabled={disabled || (!business?.services?.length && !value)}
      value={value ? { key: selected?.key ?? value, name: selected?.name ?? '未授权服务' } : null}
      onChange={(record) =>
        onChange(!Array.isArray(record) && record ? String(record.key) : undefined)
      }
    />
  );
}
