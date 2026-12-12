package sm.domain.sys.message.email.service;

import java.util.Set;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Element;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 在解析后的元素和属性上检查已有邮件正文约束，保留原始 HTML 供投递。 */
final class EmailHtmlPolicy {
    private static final Set<String> FORBIDDEN_ELEMENTS = Set.of("script", "iframe", "object", "embed", "form", "base");
    private static final Set<String> URL_ATTRIBUTES = Set.of("href", "src", "xlink:href", "action", "formaction", "background", "poster", "cite", "data");
    private static final Pattern EVENT_ATTRIBUTE = Pattern.compile("on[a-z]+");

    private EmailHtmlPolicy() {
    }

    static void validate(String html) {
        for (Element element : Jsoup.parse(html).getAllElements()) {
            if (FORBIDDEN_ELEMENTS.contains(element.normalName())) {
                reject();
            }
            for (Attribute attribute : element.attributes()) {
                String name = attribute.getKey().toLowerCase(java.util.Locale.ROOT);
                if (EVENT_ATTRIBUTE.matcher(name).matches()
                        || URL_ATTRIBUTES.contains(name) && isScriptUrl(attribute.getValue())) {
                    reject();
                }
            }
        }
    }

    private static boolean isScriptUrl(String value) {
        // HTML 解析已解码字符引用，URL 解析时还会忽略制表符和换行符。
        String url = value.replace("\t", "").replace("\r", "").replace("\n", "").trim();
        return url.regionMatches(true, 0, "javascript:", 0, "javascript:".length());
    }

    private static void reject() {
        throw new BizException(ResultEnum.PARAM_ERROR, "邮件正文包含脚本、事件处理器或危险链接");
    }
}
