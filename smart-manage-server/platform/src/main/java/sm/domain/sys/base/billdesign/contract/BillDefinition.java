package sm.domain.sys.base.billdesign.contract;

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
}
