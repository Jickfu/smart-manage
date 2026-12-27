import type { ThemeConfig } from 'antd';
import { normalizeThemeColor, SM_SAFE_LINK_COLOR } from './themePalette';

const SM_FONT_FAMILY =
  'Roboto, "San Francisco", "Helvetica Neue", Helvetica, Arial, "PingFang SC", "Hiragino Sans GB", "WenQuanYi Micro Hei", "Microsoft YaHei UI", "Microsoft YaHei", sans-serif';

const MENU_ICON_SIZE = 16;
const COLLAPSED_MENU_WIDTH = 50;

/** 将主题色与白色混合，生成不抢夺正文注意力的极淡表格选中态。 */
function mixThemeColorWithWhite(themeColor: string, ratio: number): string {
  const red = Number.parseInt(themeColor.slice(1, 3), 16);
  const green = Number.parseInt(themeColor.slice(3, 5), 16);
  const blue = Number.parseInt(themeColor.slice(5, 7), 16);
  const mixChannel = (channel: number) => Math.round(255 + (channel - 255) * ratio);
  return `rgb(${mixChannel(red)} ${mixChannel(green)} ${mixChannel(blue)})`;
}

/** 固定的视觉令牌。换肤时仅 colorPrimary 及其派生色发生变化。 */
export function createThemeConfig(themeColor?: string | null): ThemeConfig {
  const colorPrimary = normalizeThemeColor(themeColor);
  return {
    token: {
      colorPrimary,
      colorLink: SM_SAFE_LINK_COLOR,
      colorLinkHover: '#0041B0',
      colorLinkActive: '#002D87',
      colorSuccess: '#1BA854',
      colorWarning: '#FF991C',
      colorError: '#FB2323',
      colorInfo: SM_SAFE_LINK_COLOR,
      colorTextBase: '#212121',
      fontFamily: SM_FONT_FAMILY,

      borderRadius: 2,
      // 统一关闭键盘聚焦时的额外描边，控件自身的输入态与校验态继续由组件维护。
      focusOutline: false,

      colorBorder: '#D9D9D9',
      colorBgLayout: '#E2E7EF',
      colorBgContainer: '#FFFFFF',
      colorBgElevated: '#FFFFFF',
      colorFillAlter: '#F5F5F5',
      colorBorderSecondary: '#E5E5E5',
      colorText: '#212121',
      colorTextSecondary: '#666666',
      colorTextTertiary: '#999999',
      colorTextQuaternary: '#B2B2B2',
      boxShadow: '0 3px 8px 1px rgb(0 0 0 / 6%)',
      boxShadowSecondary: '0 6px 16px 3px rgb(0 0 0 / 8%)',
      boxShadowTertiary: '0 9px 24px 9px rgb(0 0 0 / 6%)',

      paddingXS: 4,
      paddingSM: 8,
      padding: 12,
      paddingMD: 16,
      paddingLG: 20,
      paddingXL: 24,
      marginXS: 4,
      marginSM: 8,
      margin: 12,
      marginMD: 16,
      marginLG: 20,
      marginXL: 24,

      controlHeight: 28,
      controlHeightSM: 24,
      controlHeightLG: 32,
      lineHeight: 1.5,

      // ERP/MES 工作区正文、标签和操作控件使用 12px；可录入或选择的字段值由组件主题提升到 14px。
      fontSize: 12,
      fontSizeSM: 12,
      fontSizeLG: 14,
      fontSizeXL: 18,
      fontSizeHeading1: 24,
      fontSizeHeading2: 20,
      fontSizeHeading3: 16,
    },
    components: {
      Button: {
        contentFontSize: 12,
        contentFontSizeSM: 12,
        contentFontSizeLG: 14,
        paddingInline: 12,
        paddingInlineSM: 8,
        paddingInlineLG: 16,
        iconGap: 4,
        defaultShadow: 'none',
        primaryShadow: 'none',
        dangerShadow: 'none',
      },
      Input: {
        inputFontSize: 14,
        inputFontSizeSM: 12,
        inputFontSizeLG: 14,
        activeShadow: 'none',
        errorActiveShadow: 'none',
        warningActiveShadow: 'none',
        paddingInline: 8,
        paddingInlineSM: 6,
      },
      InputNumber: {
        inputFontSize: 14,
        inputFontSizeSM: 12,
        inputFontSizeLG: 14,
      },
      Select: {
        fontSize: 14,
        optionFontSize: 12,
        optionHeight: 28,
      },
      TreeSelect: {
        fontSize: 14,
      },
      Cascader: {
        fontSize: 14,
      },
      DatePicker: {
        fontSize: 14,
      },
      Mentions: {
        fontSize: 14,
      },
      ColorPicker: {
        fontSize: 14,
      },
      Menu: {
        darkItemBg: '#343848',
        darkSubMenuItemBg: '#2D303E',
        darkPopupBg: '#343848',
        darkItemColor: '#D9D9D9',
        darkItemHoverColor: '#FFFFFF',
        darkItemHoverBg: 'rgb(255 255 255 / 8%)',
        darkItemSelectedColor: '#FFFFFF',
        itemHeight: 40,
        itemBorderRadius: 0,
        itemMarginBlock: 0,
        itemMarginInline: 0,
        // 展开时的图标与折叠栏共用同一中线，切换时无需移动或缩放。
        itemPaddingInline: (COLLAPSED_MENU_WIDTH - MENU_ICON_SIZE) / 2,
        iconSize: MENU_ICON_SIZE,
        collapsedIconSize: MENU_ICON_SIZE,
        collapsedWidth: COLLAPSED_MENU_WIDTH,
      },
      Table: {
        // 表头沿用 Ant Design 的 fontWeightStrong 变量，但仅在 Table 作用域改为常规字重。
        fontWeightStrong: 400,
        headerBg: '#F4F4F4',
        headerColor: '#404040',
        headerBorderRadius: 0,
        borderColor: '#E5E5E5',
        cellFontSize: 12,
        cellFontSizeMD: 12,
        cellFontSizeSM: 12,
        cellPaddingBlock: 6,
        cellPaddingBlockMD: 6,
        cellPaddingBlockSM: 5,
        cellPaddingInline: 12,
        cellPaddingInlineMD: 12,
        cellPaddingInlineSM: 8,
        rowHoverBg: '#F5F5F5',
        rowSelectedBg: mixThemeColorWithWhite(colorPrimary, 0.05),
        rowSelectedHoverBg: mixThemeColorWithWhite(colorPrimary, 0.08),
        selectionColumnWidth: 40,
      },
      Tabs: {
        titleFontSize: 12,
        titleFontSizeSM: 12,
        titleFontSizeLG: 14,
        cardHeight: 32,
        cardHeightSM: 28,
        horizontalItemPadding: '8px 0',
      },
      Card: {
        headerFontSize: 14,
        headerHeight: 44,
        headerPadding: 12,
        bodyPadding: 12,
        bodyPaddingSM: 10,
      },
      Collapse: {
        headerBg: '#FFFFFF',
        headerPadding: '10px 12px',
        contentBg: '#FFFFFF',
        contentPadding: '12px 48px 20px',
      },
      Modal: {
        titleFontSize: 16,
        titleLineHeight: 1.5,
      },
      Pagination: {
        itemSize: 24,
        itemSizeSM: 24,
      },
      Form: {
        labelFontSize: 12,
        labelColor: '#666666',
        verticalLabelPadding: '0 0 2px',
      },
    },
    cssVar: {},
  };
}
