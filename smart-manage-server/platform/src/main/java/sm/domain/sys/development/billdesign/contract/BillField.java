package sm.domain.sys.development.billdesign.contract;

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

    /** 允许调用方在创建草稿时赋值，身份、合计等由业务模块维护的字段保持只读。 */
    boolean writable() default false;

    /** 创建草稿时的静态必填约束，条件校验仍由业务模块负责。 */
    boolean required() default false;

    /** 字符串字段允许的稳定枚举编码。 */
    String[] options() default {};

    /** 与编码顺序相同的枚举显示名，省略时使用编码。 */
    String[] optionLabels() default {};

    int maxLength() default 0;

    int precision() default 0;

    int scale() default 0;
}
