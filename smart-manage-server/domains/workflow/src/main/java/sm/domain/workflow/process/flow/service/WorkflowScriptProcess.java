package sm.domain.workflow.process.flow.service;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.EnvironmentAccess;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.ResourceLimits;
import org.graalvm.polyglot.io.IOAccess;

/** 仅用于独立子进程。JS 无服务、文件、网络、环境和宿主类绑定，结果只接受有限的标量值。 */
public final class WorkflowScriptProcess {
    private static final int MAX_PARTICIPANTS = 500;
    // 500 个 19 位人员标识、分隔逗号及 JSON 字符串首尾引号，普通文本仍限制为 8 KiB。
    static final int MAX_RESULT_BYTES = MAX_PARTICIPANTS * 20 + 1;

    private WorkflowScriptProcess() {
    }

    public static void main(String[] args) throws Exception {
        var input = FlowRules.read(new String(System.in.readNBytes(65537), StandardCharsets.UTF_8));
        try (var context = Context.newBuilder("js")
                .allowHostAccess(HostAccess.NONE).allowHostClassLookup(null)
                .allowNativeAccess(false).allowCreateThread(false).allowCreateProcess(false)
                .allowEnvironmentAccess(EnvironmentAccess.NONE).allowIO(IOAccess.NONE)
                .option("engine.WarnInterpreterOnly", "false")
                .resourceLimits(ResourceLimits.newBuilder().statementLimit(100000, null).build())
                .out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream()).build()) {
            // 用 JS 自身构造纯数据对象，绝不向脚本提供 Java 对象或执行器引用。
            // 明细数组和行对象也属于只读输入，先在脚本求值前冻结整个数据树。
            var values = context.eval("js", """
                    data => {
                        const freeze = value => {
                            if (value !== null && typeof value === 'object') {
                                Object.values(value).forEach(freeze);
                                Object.freeze(value);
                            }
                            return value;
                        };
                        return freeze(JSON.parse(data));
                    }
                    """).execute(input.path("variables").toString());
            var script = context.eval("js", "(function(variables){'use strict';\n" + input.path("script").asText() + "\n})");
            var result = script.execute(values);
            Object value;
            int byteLimit = 8192;
            if (result.isBoolean()) {
                value = result.asBoolean();
            } else if (result.isNumber() && Double.isFinite(result.asDouble())) {
                value = result.asDouble();
            } else if (result.isString()) {
                value = result.asString();
            } else if (result.hasArrayElements() && result.getArraySize() <= MAX_PARTICIPANTS) {
                byteLimit = MAX_RESULT_BYTES;
                var ids = new java.util.ArrayList<String>();
                for (long index = 0; index < result.getArraySize(); index++) {
                    var item = result.getArrayElement(index);
                    FlowRules.check(item.isString() && item.asString().matches("[0-9]{1,19}"), "人员列表必须使用字符串标识");
                    ids.add(item.asString());
                }
                value = String.join(",", ids);
            } else {
                throw new IllegalArgumentException("脚本输出无效");
            }
            byte[] bytes = FlowRules.write(value).getBytes(StandardCharsets.UTF_8);
            FlowRules.check(bytes.length <= byteLimit, "脚本输出过长");
            System.out.write(bytes);
            System.out.flush();
        }
    }
}
