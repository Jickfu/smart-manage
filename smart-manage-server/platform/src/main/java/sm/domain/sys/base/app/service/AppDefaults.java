package sm.domain.sys.base.app.service;

/**
 * 应用单据新增及保存时使用的统一默认值。
 */
public final class AppDefaults {

    static final String ICON = "app";
    static final String ICON_COLOR = "#165dff";

    public static String icon(String value) {
        return value == null || value.isBlank() ? ICON : value;
    }

    public static String iconColor(String value) {
        return value == null || value.isBlank() ? ICON_COLOR : value;
    }

    private AppDefaults() {
    }
}
