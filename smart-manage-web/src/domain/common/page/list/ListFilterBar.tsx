import type { ReactNode } from 'react';
import { useState } from 'react';
import { Button, ConfigProvider, Input } from 'antd';
import DownOutlined from '@ant-design/icons/DownOutlined';
import UpOutlined from '@ant-design/icons/UpOutlined';

interface ListFilterBarProps {
  title: string;
  filterContent?: ReactNode;
  defaultExpanded?: boolean;
  filterSummary?: ReactNode;
  quickSearchPlaceholder?: string;
  quickSearchKeyword?: string;
  onQuickSearch?: (value: string) => void;
}

const { Search } = Input;

const ListFilterBar = ({
  title,
  filterContent,
  defaultExpanded = false,
  filterSummary,
  quickSearchPlaceholder = '快速搜索',
  quickSearchKeyword,
  onQuickSearch,
}: ListFilterBarProps) => {
  const [expanded, setExpanded] = useState(defaultExpanded);

  return (
    <div className="sm-list-filter">
      <div className="sm-list-filter-main">
        <div className="sm-list-filter-title">{title}</div>
        <div className="sm-list-filter-summary">{!expanded && filterSummary}</div>
        {onQuickSearch && (
          <div className="sm-list-filter-search">
            {/* 仅在已提交的条件变化时还原搜索词，普通重渲染和请求重试保留输入。 */}
            <Search
              key={quickSearchKeyword}
              allowClear
              variant="underlined"
              placeholder={quickSearchPlaceholder}
              defaultValue={quickSearchKeyword}
              onSearch={(value) => onQuickSearch(value)}
            />
          </div>
        )}
        {filterContent && (
          <Button
            className="sm-list-filter-toggle"
            type="text"
            icon={expanded ? <UpOutlined /> : <DownOutlined />}
            aria-expanded={expanded}
            onClick={() => setExpanded((current) => !current)}
          >
            {expanded ? '收起过滤' : '展开过滤'}
          </Button>
        )}
      </div>
      {expanded && filterContent && (
        <ConfigProvider variant="outlined">
          <div className="sm-list-filter-panel">{filterContent}</div>
        </ConfigProvider>
      )}
    </div>
  );
};

export default ListFilterBar;
