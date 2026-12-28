package sm.domain.sys.base.billdesign.contract;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 仅在已登记的类型上声明可描述的业务字段。字段标识跨版本保持不变。 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface BillField {
    String id();

    String name();

    /** 默认沿用 Java 属性名，重命名属性时可显式保留原业务键。 */
    String key() default "";
}
