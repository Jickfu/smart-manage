package sm.domain.sys.development.billdesign.contract;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 强类型单据的稳定业务身份。配合 CodeBillProvider 显式登记，不触发建表和数据授权。 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface BillDefinition {
    String objectKey();

    String name();

    int version() default 1;

    /** 明细结构独立声明，不要求持久化实体持有分录集合。 */
    Entry[] entries() default {};

    @Target({})
    @Retention(RetentionPolicy.RUNTIME)
    @interface Entry {
        String id();

        String key();

        String name();

        Class<?> type();
    }
}
