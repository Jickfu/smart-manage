package sm.domain.sys.monitor.script.service;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import lombok.RequiredArgsConstructor;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyArray;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.graalvm.polyglot.proxy.ProxyObject;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 只把公开领域 Service 映射成 Polyglot Proxy，不向脚本泄露 Bean、Class 或反射对象。
 * Java 返回值会先转换为 JSON 兼容数据，防止脚本沿返回对象继续访问宿主能力。
 */
@Component
@RequiredArgsConstructor
class ScriptServiceGateway {
    private final ScriptServiceCatalog serviceCatalog;
    private final JsonMapper jsonMapper;
    private final Validator validator;

    ProxyObject createBinding() {
        Map<String, Object> members = new HashMap<>();
        members.put("getService", (ProxyExecutable) arguments -> {
            if (arguments.length != 1 || !arguments[0].isString()) {
                throw new IllegalArgumentException("app.getService(name) 需要一个服务 Bean 名称");
            }
            return serviceProxy(arguments[0].asString());
        });
        return ProxyObject.fromMap(members);
    }

    private ProxyObject serviceProxy(String beanName) {
        ScriptServiceCatalog.ServiceTarget target = serviceCatalog.requireService(beanName);
        Map<String, Object> methods = new TreeMap<>();
        // 重载解析只能使用目录已筛选的候选，不能按名称重新扫描目标类。
        serviceCatalog.callableMethods(target.targetClass()).stream()
                .collect(Collectors.groupingBy(Method::getName))
                .forEach((name, candidates) -> methods.put(name,
                        (ProxyExecutable) arguments -> invoke(target, name, candidates, arguments)));
        return ProxyObject.fromMap(methods);
    }

    private Object invoke(ScriptServiceCatalog.ServiceTarget target, String methodName, List<Method> candidates,
            Value[] arguments) {
        Object bean = target.bean();
        RuntimeException conversionFailure = null;
        for (Method method : candidates) {
            if (method.getParameterCount() != arguments.length) {
                continue;
            }
            try {
                Object[] converted = convertArguments(method, arguments);
                validateArguments(bean, method, converted);
                Object result = method.invoke(bean, converted);
                return toGuestValue(result == null ? null : jsonMapper.convertValue(result, Object.class));
            } catch (IllegalArgumentException exception) {
                conversionFailure = exception;
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException("服务方法不可访问：" + methodName, exception);
            } catch (InvocationTargetException exception) {
                Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                if (cause instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IllegalStateException(cause.getMessage(), cause);
            }
        }
        throw new IllegalArgumentException("没有匹配的服务方法：" + target.targetClass().getSimpleName() + "." + methodName,
                conversionFailure);
    }

    /** 参数转换成功后、进入目标方法前执行与 HTTP 表单一致的 Bean Validation。 */
    private void validateArguments(Object bean, Method method, Object[] arguments) {
        Set<ConstraintViolation<Object>> violations = new LinkedHashSet<>();
        for (Object argument : arguments) {
            if (argument instanceof Collection<?> elements) {
                for (Object element : elements) {
                    if (element != null) {
                        violations.addAll(validator.validate(element));
                    }
                }
            } else if (argument != null) {
                violations.addAll(validator.validate(argument));
            }
        }
        violations.addAll(validator.forExecutables().validateParameters(bean, method, arguments));
        if (violations.isEmpty()) {
            return;
        }
        String message = violations.stream()
                .map(ConstraintViolation::getMessage)
                .filter(item -> item != null && !item.isBlank())
                .distinct()
                .sorted()
                .reduce((left, right) -> left + "，" + right)
                .orElse("脚本服务调用参数不合法");
        throw new BizException(ResultEnum.PARAM_ERROR, message);
    }

    private Object[] convertArguments(Method method, Value[] arguments) {
        Object[] converted = new Object[arguments.length];
        Type[] parameterTypes = method.getGenericParameterTypes();
        for (int index = 0; index < arguments.length; index++) {
            Value argument = arguments[index];
            Object rawValue = plainValue(argument);
            converted[index] = jsonMapper.convertValue(rawValue,
                    jsonMapper.getTypeFactory().constructType(parameterTypes[index]));
        }
        return converted;
    }

    static Object plainValue(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        if (value.isString()) {
            return value.asString();
        }
        if (value.fitsInLong()) {
            return value.asLong();
        }
        if (value.fitsInDouble()) {
            return value.asDouble();
        }
        if (value.hasArrayElements()) {
            List<Object> values = new ArrayList<>();
            for (long index = 0; index < value.getArraySize(); index++) {
                values.add(plainValue(value.getArrayElement(index)));
            }
            return values;
        }
        if (value.hasMembers()) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (String key : value.getMemberKeys()) {
                values.put(key, plainValue(value.getMember(key)));
            }
            return values;
        }
        return value.toString();
    }

    /** 只向脚本返回 Polyglot 基础值和 Proxy，避免泄露 Java 返回对象的宿主能力。 */
    private Object toGuestValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof Map<?, ?> source) {
            Map<String, Object> members = new LinkedHashMap<>();
            source.forEach((key, item) -> members.put(String.valueOf(key), toGuestValue(item)));
            return ProxyObject.fromMap(members);
        }
        if (value instanceof Collection<?> source) {
            return ProxyArray.fromList(source.stream().map(this::toGuestValue).toList());
        }
        throw new IllegalArgumentException("服务返回值无法转换为脚本安全类型：" + value.getClass().getName());
    }
}
