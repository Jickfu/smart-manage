package sm.domain.sys.base.sysparam.contract;

/** 供业务领域按编码读取系统参数。参数不存在或未配置值时返回 null，取值语义由消费方定义。 */
public interface SystemParameterReader {
    /** 通过共享缓存读取普通配置。 */
    String getString(String number);

    /** 直接读取数据库中当前事务可见的值，用于必须及时感知关闭的功能开关。 */
    String getCurrentValue(String number);
}
