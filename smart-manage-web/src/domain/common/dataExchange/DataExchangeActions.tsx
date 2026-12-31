import EllipsisOutlined from '@ant-design/icons/EllipsisOutlined';
import { Button, Dropdown, Space } from 'antd';
import type { MenuProps } from 'antd';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';

export type DataExportLayout = 'EXPORT_TEMPLATE' | 'IMPORT_TEMPLATE';

interface ExchangeCommands {
  exporting?: boolean;
  exportDisabled?: boolean;
  onImport?: () => void;
  onRetryDownload?: () => void;
  onExport: (layout: DataExportLayout) => void;
}

interface DataExchangeActionsProps extends ExchangeCommands {
  permissionPrefix: string;
  importPermission?: string;
  exportPermission: string;
}

/** 数据交换操作组；领域页面只提供命令和权限，不重复组合按钮结构。 */
export const DataExchangeActions = ({
  permissionPrefix,
  importPermission,
  exportPermission,
  ...commands
}: DataExchangeActionsProps) => {
  const { can } = usePermissionAccess(permissionPrefix);
  return (
    <ExchangeButtons
      {...commands}
      showImport={can(importPermission)}
      showExport={can(exportPermission)}
    />
  );
};

/** 已发布对象由定义接口返回实时可用操作，静态页面独立查询权限，二者共享同一组按钮。 */
export const ExchangeButtons = ({
  showImport: allowImport,
  showExport,
  exporting,
  exportDisabled,
  onImport,
  onRetryDownload,
  onExport,
}: ExchangeCommands & { showImport: boolean; showExport: boolean }) => {
  const showImport = Boolean(onImport && allowImport);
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
