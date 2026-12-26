import EllipsisOutlined from '@ant-design/icons/EllipsisOutlined';
import { Button, Dropdown, Space } from 'antd';
import type { MenuProps } from 'antd';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';

export type DataExportLayout = 'EXPORT_TEMPLATE' | 'IMPORT_TEMPLATE';

interface DataExchangeActionsProps {
  permissionPrefix: string;
  importPermission?: string;
  exportPermission: string;
  exporting?: boolean;
  exportDisabled?: boolean;
  onImport?: () => void;
  onRetryDownload?: () => void;
  onExport: (layout: DataExportLayout) => void;
}

/** 数据交换操作组；领域页面只提供命令和权限，不重复组合按钮结构。 */
export const DataExchangeActions = ({
  permissionPrefix,
  importPermission,
  exportPermission,
  exporting,
  exportDisabled,
  onImport,
  onRetryDownload,
  onExport,
}: DataExchangeActionsProps) => {
  const { can } = usePermissionAccess(permissionPrefix);
  const showImport = Boolean(onImport && can(importPermission));
  const showExport = can(exportPermission);
  if (!showImport && !showExport) return null;

  if (!showExport) {
    return (
      <Button type="primary" onClick={onImport}>
        导入
      </Button>
    );
  }

  const exportItems: MenuProps['items'] = [
    { key: 'EXPORT_TEMPLATE', label: '按导出模板导出' },
    { key: 'IMPORT_TEMPLATE', label: '按导入模板导出' },
  ];
  const handleExportMenuClick: MenuProps['onClick'] = ({ key }) => {
    onExport(key as DataExportLayout);
  };

  return (
    <Space.Compact>
      {onRetryDownload && (
        <Button type="primary" disabled={exporting} onClick={onRetryDownload}>
          重试下载
        </Button>
      )}
      <Button
        type="primary"
        loading={exporting}
        disabled={!showImport && exportDisabled}
        onClick={showImport ? onImport : () => onExport('EXPORT_TEMPLATE')}
      >
        {showImport ? '导入' : '按导出模板导出'}
      </Button>
      <Dropdown
        disabled={exporting || exportDisabled}
        menu={{
          items: showImport ? exportItems : exportItems.slice(1),
          onClick: handleExportMenuClick,
        }}
      >
        <Button
          type="primary"
          icon={<EllipsisOutlined />}
          aria-label="更多导出方式"
          disabled={exporting || exportDisabled}
        />
      </Dropdown>
    </Space.Compact>
  );
};
