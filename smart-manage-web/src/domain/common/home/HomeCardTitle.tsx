import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { Button, Tooltip } from 'antd';
import './HomeCardTitle.css';

interface HomeCardTitleProps {
  children: string;
  refreshing?: boolean;
  onRefresh?: () => void;
  refreshLabel?: string;
}

export default function HomeCardTitle({
  children,
  refreshing,
  onRefresh,
  refreshLabel = `刷新${children}`,
}: HomeCardTitleProps) {
  return (
    <span className="sm-home-card-title">
      {children}
      {onRefresh && (
        <Tooltip title={refreshLabel}>
          <Button
            type="text"
            size="small"
            aria-label={refreshLabel}
            icon={<ReloadOutlined />}
            loading={refreshing}
            onClick={onRefresh}
          />
        </Tooltip>
      )}
    </span>
  );
}
