package sm.domain.sys.base.user.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.user.constant.UserExcelSchema;
import sm.domain.sys.base.user.model.form.UserAssignmentForm;
import sm.domain.sys.base.user.model.vo.UserAssignmentVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 任职在模板中按主职优先排序，负责人标记与任职逐项对应。 */
final class UserAssignmentExcel {
    private UserAssignmentExcel() {
    }

    static String format(UserAssignmentVO assignment) {
        return encode(assignment.getOrg().getNumber()) + ":" + encode(assignment.getPosition());
    }

    static List<UserAssignmentForm> parse(Map<String, String> row, Map<String, OrgReference> orgByNumber) {
        boolean legacy = row.containsKey(UserExcelSchema.LEGACY_IMPORT_HEADERS.get(7));
        var headers = legacy ? UserExcelSchema.LEGACY_IMPORT_HEADERS : UserExcelSchema.IMPORT_HEADERS;
        String value = row.getOrDefault(headers.get(7), "");
        String leaders = legacy ? "" : row.getOrDefault(headers.get(8), "");
        // 旧版分号既可能属于职位，也可能分隔两份任职，无法根据当前组织目录可靠还原。
        if (legacy && (value.contains(";") || value.indexOf(':') != value.lastIndexOf(':')
                || row.values().stream().anyMatch(UserAssignmentExcel::hasLegacyQuote))) {
            throw invalid("旧模板含有歧义的任职或文本前缀，请下载最新模板核对后再导入");
        }
        String[] entries = value.isBlank() ? new String[0] : value.split(";", -1);
        String[] flags = leaders.isBlank() ? new String[entries.length] : leaders.split(";", -1);
        if (flags.length != entries.length) {
            throw invalid("负责人标记数量必须与任职数量一致");
        }
        List<UserAssignmentForm> result = new ArrayList<>();
        Set<Long> assigned = new HashSet<>();
        for (int index = 0; index < entries.length; index++) {
            String[] parts = entries[index].split(":", -1);
            if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                throw invalid("任职格式应为 组织编码:职位，内容中的冒号和分号分别写成 %3A 和 %3B");
            }
            String number = legacy ? parts[0].trim() : decode(parts[0].trim());
            OrgReference org = orgByNumber.get(number);
            if (org == null) {
                throw invalid("第 " + (index + 1) + " 项任职组织编码不存在");
            }
            if (!org.enabled() || org.archived()) {
                throw invalid("第 " + (index + 1) + " 项任职组织已停用或已封存");
            }
            if (!assigned.add(org.id())) {
                throw invalid("任职组织编码重复");
            }
            UserAssignmentForm assignment = new UserAssignmentForm();
            assignment.setOrgId(org.id());
            assignment.setPosition(legacy ? parts[1].trim() : decode(parts[1].trim()));
            assignment.setIsPrimary(index == 0);
            assignment.setIsOrgLeader(parseLeader(flags[index]));
            result.add(assignment);
        }
        return result;
    }

    private static Boolean parseLeader(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim()) {
            case "是" -> true;
            case "否" -> false;
            default -> throw invalid("负责人只能填写是、否或留空");
        };
    }

    private static boolean hasLegacyQuote(String value) {
        return value.length() >= 2 && value.startsWith("'") && "=+-@".indexOf(value.charAt(1)) >= 0;
    }

    private static String encode(String value) {
        return value.replace("%", "%25").replace(":", "%3A").replace(";", "%3B");
    }

    private static String decode(String value) {
        // 最后还原百分号，防止把业务原值中的 %3A 等字面量二次解码。
        return value.replace("%3A", ":").replace("%3B", ";").replace("%25", "%");
    }

    private static BizException invalid(String message) {
        return new BizException(ResultEnum.PARAM_ERROR, message);
    }
}
