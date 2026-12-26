package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.fasterxml.jackson.databind.JsonNode;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.text;

/** 只解析模板中的变量编码。变量值按原文插入一次，不再解释其中的占位符，也不执行脚本。 */
final class NoticeTemplate {
    private static final int MAX_LENGTH = 2000;

    private NoticeTemplate() {
    }

    static boolean enabled(JsonNode node, String field) {
        return node.path(field + "Template").booleanValue();
    }

    static void validate(JsonNode node, String field, Set<String> allowed) {
        String source = text(node.path(field).asText(), "message".equals(field) ? "消息正文" : "节点通知", MAX_LENGTH);
        if (enabled(node, field)) {
            substitute(source, key -> {
                check(allowed.contains(key), "消息模板只能引用已允许通知的流程变量，不能引用人员变量：" + key);
                return "";
            });
        }
    }

    static String render(String source, Map<String, Object> variables) {
        return substitute(source, key -> {
            Object value = variables.get(key);
            check(value == null || value instanceof String || value instanceof Number, "消息变量必须是文本或数值");
            if (value == null || value instanceof String content && content.isBlank()) {
                return "未填写";
            }
            return value instanceof BigDecimal decimal ? decimal.toPlainString() : value.toString();
        });
    }

    private static String substitute(String source, Function<String, String> lookup) {
        var result = new StringBuilder();
        int offset = 0;
        while (result.length() <= MAX_LENGTH) {
            int start = source.indexOf("${", offset);
            if (start < 0) {
                result.append(source, offset, source.length());
                break;
            }
            int end = source.indexOf('}', start + 2);
            check(end >= 0, "消息模板中的变量缺少右花括号");
            String key = source.substring(start + 2, end);
            check(key.matches("[a-zA-Z][a-zA-Z0-9_]{0,63}"), "消息模板仅支持 ${变量编码}");
            result.append(source, offset, start).append(lookup.apply(key));
            offset = end + 1;
        }
        if (result.length() > MAX_LENGTH) {
            // 不能因动态值较长而回滚审批；预留省略号的位置，同时避免切断 UTF-16 代理对。
            int limit = MAX_LENGTH - 1;
            result.setLength(Character.isHighSurrogate(result.charAt(limit - 1)) ? limit - 1 : limit);
            result.append('…');
        }
        return result.toString();
    }
}
