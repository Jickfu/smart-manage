import { useMemo, useState } from 'react';
import { Button, ConfigProvider, Empty, Input, Pagination, Segmented } from 'antd';
import CloseOutlined from '@ant-design/icons/CloseOutlined';
import SearchOutlined from '@ant-design/icons/SearchOutlined';
import { selectableIconNames, resolveIcon } from '@/domain/common/component/iconResolver';
import AppModal from './AppModal';
import './IconSelector.css';

interface IconSelectorProps {
  id?: string;
  value?: string;
  onChange?: (value?: string) => void;
  disabled?: boolean;
  placeholder?: string;
}

type IconStyle = 'all' | 'outlined' | 'filled' | 'twoTone';

const ICON_PAGE_SIZE = 24;

function getIconStyle(name: string): Exclude<IconStyle, 'all'> {
  if (name.endsWith('Filled')) return 'filled';
  if (name.endsWith('TwoTone')) return 'twoTone';
  return 'outlined';
}

/** Ant Design 图标选择器，值为稳定的组件名称，例如 HomeOutlined。 */
function IconSelector({
  id,
  value,
  onChange,
  disabled: disabledProp = false,
  placeholder = '请选择图标',
}: IconSelectorProps) {
  const { componentDisabled } = ConfigProvider.useConfig();
  const disabled = disabledProp || componentDisabled;
  const [open, setOpen] = useState(false);
  // 表单冻结不会覆盖挂在正文外的弹框，必须撤销本次图标选择。
  if (disabled && open) setOpen(false);
  const [keyword, setKeyword] = useState('');
  const [iconStyle, setIconStyle] = useState<IconStyle>('all');
  const [pendingValue, setPendingValue] = useState<string>();
  const [pageNum, setPageNum] = useState(1);

  const filteredOptions = useMemo(() => {
    const normalizedKeyword = keyword.trim().toLowerCase();
    return selectableIconNames.filter(
      (option) =>
        (iconStyle === 'all' || getIconStyle(option) === iconStyle) &&
        (!normalizedKeyword || option.toLowerCase().includes(normalizedKeyword)),
    );
  }, [iconStyle, keyword]);

  const pagedOptions = useMemo(() => {
    const startIndex = (pageNum - 1) * ICON_PAGE_SIZE;
    return filteredOptions.slice(startIndex, startIndex + ICON_PAGE_SIZE);
  }, [filteredOptions, pageNum]);

  const handleOpen = () => {
    if (disabled) return;
    setPendingValue(value);
    setIconStyle(value ? getIconStyle(value) : 'all');
    setKeyword('');
    setPageNum(1);
    setOpen(true);
  };

  const handleCancel = () => setOpen(false);

  const handleConfirm = (option?: string) => {
    if (disabled || !open || !option) return;
    onChange?.(option);
    setOpen(false);
  };

  const modalHeaderExtra = (
    <Input.Search
      variant="underlined"
      className="sm-icon-selector-header-search"
      value={keyword}
      allowClear
      placeholder="快速搜索"
      onChange={(event) => {
        setKeyword(event.target.value);
        setPageNum(1);
      }}
    />
  );

  const modalFooter = (
    <>
      <Button onClick={handleCancel}>取消</Button>
      <Button type="primary" disabled={!pendingValue} onClick={() => handleConfirm(pendingValue)}>
        确定
      </Button>
    </>
  );

  return (
    <>
      <div className="sm-icon-selector-control">
        {/* 表单标签和校验聚焦指向打开按钮，清空按钮独立接受键盘激活。 */}
        <button
          type="button"
          id={id}
          className="sm-icon-selector-trigger"
          disabled={disabled}
          onClick={handleOpen}
        >
          <span className="sm-icon-selector-preview">{resolveIcon(value)}</span>
          <span className={value ? 'sm-icon-selector-value' : 'sm-icon-selector-placeholder'}>
            {value || placeholder}
          </span>
          <SearchOutlined className="sm-icon-selector-search-icon" />
        </button>
        {value && !disabled && (
          <Button
            type="text"
            icon={<CloseOutlined />}
            className="sm-icon-selector-clear"
            aria-label="清空图标"
            onClick={() => onChange?.(undefined)}
          />
        )}
      </div>

      <AppModal
        title="选择图标"
        headerExtra={modalHeaderExtra}
        open={open}
        width={760}
        bodyMode="fixed"
        footer={modalFooter}
        onCancel={handleCancel}
        className="sm-icon-selector-modal"
      >
        <div className="sm-icon-selector-body">
          <div className="sm-icon-selector-meta">
            <div className="sm-icon-selector-meta-left">
              <Segmented<IconStyle>
                size="small"
                value={iconStyle}
                options={[
                  { label: '全部', value: 'all' },
                  { label: '线框风格', value: 'outlined' },
                  { label: '实底风格', value: 'filled' },
                  { label: '双色风格', value: 'twoTone' },
                ]}
                onChange={(nextStyle) => {
                  setIconStyle(nextStyle);
                  setPageNum(1);
                }}
              />
              <span>共 {filteredOptions.length} 个图标</span>
            </div>
            <Pagination
              size="small"
              current={pageNum}
              pageSize={ICON_PAGE_SIZE}
              total={filteredOptions.length}
              showTotal={(total) => `共 ${total} 个`}
              showSizeChanger={false}
              onChange={setPageNum}
            />
          </div>
          <div className="sm-icon-selector-content">
            {pagedOptions.length > 0 ? (
              <div className="sm-icon-selector-grid">
                {pagedOptions.map((option) => {
                  const selected = pendingValue === option;
                  return (
                    <button
                      key={option}
                      type="button"
                      title={option}
                      aria-pressed={selected}
                      className={`sm-icon-selector-option${selected ? ' sm-icon-selector-option--selected' : ''}`}
                      onClick={() => setPendingValue(option)}
                      onDoubleClick={() => handleConfirm(option)}
                    >
                      {resolveIcon(option)}
                      <span>{option}</span>
                    </button>
                  );
                })}
              </div>
            ) : (
              <Empty description="没有匹配的图标" />
            )}
          </div>
        </div>
      </AppModal>
    </>
  );
}

export default IconSelector;
