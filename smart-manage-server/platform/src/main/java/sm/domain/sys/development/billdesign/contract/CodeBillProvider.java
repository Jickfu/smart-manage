package sm.domain.sys.development.billdesign.contract;

/** 由单据所属模块以独立 Bean 主动提供带有 BillDefinition 的类型，仅供启动阶段解析元数据。 */
@FunctionalInterface
public interface CodeBillProvider {
    Class<?> type();
}
