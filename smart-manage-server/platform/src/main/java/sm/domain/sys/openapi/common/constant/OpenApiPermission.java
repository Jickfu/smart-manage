package sm.domain.sys.openapi.common.constant;

/** OpenAPI 平台管理端权限。 */
public final class OpenApiPermission {
    public static final String APPLICATION_LIST = "sys:openapi:application:listPage";
    public static final String APPLICATION_DETAIL = "sys:openapi:application:detail";
    public static final String APPLICATION_SAVE = "sys:openapi:application:save";
    public static final String APPLICATION_ENABLE = "sys:openapi:application:enable";
    public static final String APPLICATION_CREDENTIAL = "sys:openapi:application:credential";
    public static final String APPLICATION_GRANT = "sys:openapi:application:grant";
    public static final String CATALOG_LIST = "sys:openapi:catalog:listPage";
    public static final String CATALOG_PUBLISH = "sys:openapi:catalog:publish";
    public static final String CATALOG_TEST = "sys:openapi:catalog:test";
    public static final String INVOCATION_LIST = "sys:openapi:invocation:listPage";

    private OpenApiPermission() {
    }
}
