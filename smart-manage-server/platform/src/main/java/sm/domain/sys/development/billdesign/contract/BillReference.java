package sm.domain.sys.development.billdesign.contract;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 标明 Long 字段所引用的资料类型。该声明只描述语义，不授予引用查询权限。 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface BillReference {
    enum Kind {
        BASIC, USER, ORG
    }

    Kind type();

    /** 仅 BASIC 指定通用基础资料分类编码。 */
    String category() default "";
}
