package sm.domain.sys.development.appsolution.service;

import java.util.Comparator;
import java.util.List;

import sm.domain.sys.development.appsolution.model.form.SolutionFlowForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

final class SolutionChecks {
    private static final String CODE = "[a-z][a-z0-9_]{0,39}";
    private static final String PART = "(0|[1-9][0-9]{0,7})";

    private SolutionChecks() {
    }

    static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    static void current(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "应用方案或安装目标已变化，请刷新后重新核对");
        }
    }

    static void identity(String number, String name, String application) {
        check(number != null && number.matches(CODE), "方案编码须以小写字母开头，仅含小写字母、数字和下划线，最多40位");
        check(name != null && !name.isBlank() && name.length() <= 80 && name.equals(name.strip()) && name.indexOf(0) < 0, "请填写不超过80个字符的方案名称");
        check(application != null && application.matches(CODE + "\\." + CODE), "请选择有效的领域和应用");
    }

    static void uuid(String value) {
        check(value != null && value.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"), "方案身份或请求标识无效");
    }

    static void release(String value) {
        check(value != null && value.matches(PART + "\\." + PART + "\\." + PART), "方案版本应为主版本.次版本.修订号，每段最多8位数字且无多余前导零");
    }

    static int compare(String next, String previous) {
        var incoming = next.split("\\.");
        var installed = previous.split("\\.");
        for (int index = 0; index < incoming.length; index++) {
            int result = Integer.compare(Integer.parseInt(incoming[index]), Integer.parseInt(installed[index]));
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }

    record Selection(List<String> bills, List<String> rules, List<SolutionFlowForm> flows) {
        Selection {
            // V9 保存的普通方案没有流程选择，仍可编辑并发布原格式。
            flows = flows == null ? List.of() : flows;
            check(bills != null && !bills.isEmpty() && rules != null && bills.size() + rules.size() + flows.size() <= 100, "请至少选择一项单据或基础资料，每个方案最多100项资源");
            check(bills.stream().allMatch(key -> key != null && key.matches(CODE + "\\." + CODE + "\\.[a-z][a-z0-9_]{0,29}"))
                    && rules.stream().allMatch(key -> key != null && key.matches("[a-z][a-zA-Z0-9_]{0,63}")), "方案资源编码无效");
            check(bills.stream().distinct().count() == bills.size() && rules.stream().distinct().count() == rules.size(), "方案资源重复");
            check(flows.stream().allMatch(flow -> flow != null && flow.key() != null && !flow.key().isBlank() && flow.key().length() <= 80
                    && flow.key().equals(flow.key().trim()) && flow.key().indexOf(0) < 0 && flow.version() > 0), "流程编码或发布版本无效");
            check(flows.stream().map(SolutionFlowForm::key).distinct().count() == flows.size(), "同一流程只能选择一个发布版本");
            flows = flows.stream().sorted(Comparator.comparing(SolutionFlowForm::key)).toList();
            bills = bills.stream().sorted().toList();
            rules = rules.stream().sorted().toList();
        }

        void verify(String application) {
            check(bills.stream().allMatch(key -> key.startsWith(application + ".")), "当前方案只能管理所属应用的单据和基础资料");
        }
    }
}
