package sm.domain.sys.development.billdesign.contract;

/** 在 Java 的 Bean 定义中显式登记本地的 {@link BillScript} 类型。不要从请求或单据方案解析类名。 */
public interface BillScriptFactory {
    BillOperationPlugin create(Class<?> declaration);
}
