package sm.domain.sys.development.billdesign.plugin;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import jakarta.annotation.PreDestroy;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.EnvironmentAccess;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.PolyglotAccess;
import org.graalvm.polyglot.ResourceLimits;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.io.IOAccess;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.contract.BillScript;
import sm.domain.sys.development.billdesign.contract.BillScriptFactory;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 仅共享已部署代码的编译缓存。每次调用独占上下文，不装配脚本控制台的服务网关。 */
@Lazy
@Component
class GraalBillScriptFactory implements BillScriptFactory {
    private static final int MAX_BYTES = 65_536;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ResourceLimits LIMITS = ResourceLimits.newBuilder().statementLimit(10_000, null).build();
    // 显式检查 undefined、函数及非标量，防止 JSON.stringify 静默丢弃属性或把非法数值变成 null。
    private static final String WRAPPER = """
            (json) => {
                "use strict";
                const fields = Object.freeze(JSON.parse(json));
                const result = (function (fields) {
                    %s
                })(fields);
                if (!result || Object.getPrototypeOf(result) !== Object.prototype) throw Error();
                const output = Object.create(null);
                for (const key of Reflect.ownKeys(result)) {
                    const value = result[key];
                    if (typeof key !== 'string' || !Object.hasOwn(fields, key) ||
                        !(value === null || typeof value === 'string' || typeof value === 'boolean')) throw Error();
                    output[key] = value;
                }
                const text = JSON.stringify(output);
                if (text.length > %d) throw Error();
                return text;
            }
            """;
    private final Engine engine = Engine.newBuilder("js").option("engine.WarnInterpreterOnly", "false").build();
    private final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name("bill-script-timeout").factory());

    GraalBillScriptFactory() {
        deadlines.setRemoveOnCancelPolicy(true);
    }

    @Override
    public Program create(Class<?> declaration) {
        var script = declaration.getDeclaredAnnotation(BillScript.class);
        if (script == null || !script.key().matches("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)*\\.v[1-9][0-9]*")
                || script.name().isBlank() || script.source().isBlank()) {
            throw new IllegalArgumentException("请声明有效的单据计算脚本及版本键");
        }
        var events = List.of(script.events());
        var parameters = Arrays.stream(script.parameters()).map(item -> new BillOperationPlugin.Parameter(item.key(), item.name(), List.of(item.types()))).toList();
        var keys = parameters.stream().map(BillOperationPlugin.Parameter::key).collect(Collectors.toUnmodifiableSet());
        var source = Source.newBuilder("js", WRAPPER.formatted(script.source(), MAX_BYTES), script.key()).buildLiteral();
        // 注册时只解析语法。无效代码阻止启动，异常不带出源码。
        try (var context = context()) {
            context.parse(source);
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("单据计算脚本初始化失败：" + script.key());
        }
        return new Program() {
            public String key() {
                return script.key();
            }

            @Override
            public String implementationVersion() {
                // 脚本键在创建阶段已强制校验版本后缀。
                return script.key().substring(script.key().lastIndexOf('.') + 1);
            }

            public String name() {
                return script.name();
            }

            public List<String> events() {
                return events;
            }

            public List<Parameter> parameters() {
                return parameters;
            }

            public boolean supportsPreparation() {
                return script.supportsPreparation();
            }

            public Map<String, Object> evaluate(Map<String, Object> arguments) {
                return execute(source, keys, arguments);
            }
        };
    }

    private Context context() {
        return Context.newBuilder("js").engine(engine).resourceLimits(LIMITS)
                .allowHostAccess(HostAccess.NONE).allowHostClassLookup(null).allowHostClassLoading(false)
                .allowCreateThread(false).allowCreateProcess(false).allowNativeAccess(false)
                .allowIO(IOAccess.NONE).allowEnvironmentAccess(EnvironmentAccess.NONE).allowPolyglotAccess(PolyglotAccess.NONE)
                .option("js.allow-eval", "false").option("js.load", "false").option("js.console", "false").option("js.print", "false")
                .in(InputStream.nullInputStream()).out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream()).build();
    }

    private Map<String, Object> execute(Source source, Set<String> keys, Map<String, Object> arguments) {
        try (var context = context()) {
            if (!keys.equals(arguments.keySet()) || !scalarValues(arguments)) {
                throw new IllegalArgumentException();
            }
            String input = JSON.writeValueAsString(arguments);
            if (input.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
                throw new IllegalArgumentException();
            }
            var timeout = deadlines.schedule(() -> context.close(true), 2, TimeUnit.SECONDS);
            String output;
            try {
                output = context.eval(source).execute(input).asString();
            } finally {
                timeout.cancel(false);
            }
            if (output.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
                throw new IllegalArgumentException();
            }
            Map<String, Object> changes = JSON.readValue(output, new TypeReference<>() {
            });
            if (!keys.containsAll(changes.keySet()) || !scalarValues(changes)) {
                throw new IllegalArgumentException();
            }
            return changes;
        } catch (RuntimeException failure) {
            // JS 异常可能携带输入值。只抛固定业务错误，由外层单据事务回滚。
            throw new BizException(ResultEnum.PARAM_ERROR, "单据计算脚本执行失败：" + source.getName());
        }
    }

    private static boolean scalarValues(Map<String, Object> values) {
        return values.values().stream().allMatch(value -> value == null || value instanceof String || value instanceof Boolean);
    }

    @PreDestroy
    void shutdown() {
        deadlines.shutdownNow();
        engine.close(true);
    }
}
