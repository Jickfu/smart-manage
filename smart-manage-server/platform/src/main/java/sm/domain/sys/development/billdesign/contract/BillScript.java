package sm.domain.sys.development.billdesign.contract;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * 随 Java 代码评审、部署的计算插件。源码为注解常量，修改逻辑需用新的版本键并保留在用版本。
 * 脚本只收到只读对象 fields。写前返回要修改的已绑定参数，其余事件返回空对象，拒绝操作时抛错。
 */
@Target(TYPE)
@Retention(RUNTIME)
public @interface BillScript {
    /** 例如 office.normalize.v1。 */
    String key();

    String name();

    String[] events();

    Param[] parameters() default {};

    /** 仅允许已评审的纯计算脚本参与草稿准备。 */
    boolean supportsPreparation() default false;

    String source();

    @Target({})
    @Retention(RUNTIME)
    @interface Param {
        String key();

        String name();

        String[] types();
    }
}
