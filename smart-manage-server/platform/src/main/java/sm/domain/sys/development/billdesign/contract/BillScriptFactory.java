package sm.domain.sys.development.billdesign.contract;

import java.util.Map;

/** 在 Java 的 Bean 定义中显式登记本地的 {@link BillScript} 类型。不要从请求或单据方案解析类名。 */
public interface BillScriptFactory {
    Program create(Class<?> declaration);

    /** 转换脚本和单据操作共用沙箱。纯计算只传入授权参数，不构造虚假的单据或操作身份。 */
    interface Program extends BillOperationPlugin {
        Map<String, Object> evaluate(Map<String, Object> arguments);

        @Override
        default Map<String, Object> apply(Invocation invocation) {
            return evaluate(invocation.arguments());
        }
    }
}
