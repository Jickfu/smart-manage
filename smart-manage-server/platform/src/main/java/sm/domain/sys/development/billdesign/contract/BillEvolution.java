package sm.domain.sys.development.billdesign.contract;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 可交付的是受限的取值声明。样例只供有权查看的操作者现场复核，执行始终重新规划。 */
public record BillEvolution(List<Step> steps, List<Fill> fills, String fingerprint, List<String> issues, List<String> changes) {
    private static final Set<String> MODES = Set.of("FIXED", "CODE", "FIELD", "FORMULA");
    private static final Pattern FIELD_ID = Pattern.compile("[A-Za-z0-9_-]{1,80}");

    public record Step(String sectionId, String fieldId, String name, String key, String tableName, String column,
            String kind, String before, String after, String description, int affected, int passed, List<String> samples) {
        Step redacted() {
            return new Step(sectionId, fieldId, name, key, tableName, column, kind, before, after, description, affected, passed, List.of());
        }
    }

    public record Fill(String fieldId, String mode, String value, List<String> sources, String digest) {
        public Fill(String fieldId, String mode, String value, List<String> sources) {
            this(fieldId, mode, value, sources, null);
        }
    }

    /** 草稿保存、跨环境交付和执行使用同一声明格式。目标字段类型、依赖和访问权在绑定现场定义时另行检查。 */
    public static List<Fill> normalize(List<Fill> fills) {
        check(fills != null && fills.size() <= 100, "每次最多配置100个回填字段");
        var ids = new HashSet<String>();
        return fills.stream().map(fill -> {
            check(fill != null && fill.fieldId() != null && FIELD_ID.matcher(fill.fieldId()).matches()
                    && ids.add(fill.fieldId()) && fill.mode() != null && MODES.contains(fill.mode()), "回填声明无效或目标字段重复");
            var sources = fill.sources() == null ? List.<String>of() : fill.sources();
            check(sources.size() <= 32 && sources.stream().allMatch(id -> id != null && FIELD_ID.matcher(id).matches()), "回填来源无效");
            boolean formula = "FORMULA".equals(fill.mode());
            if ("FIELD".equals(fill.mode())) {
                check(fill.value() == null && sources.size() == 1, "同行字段回填只能指定一个来源字段");
            } else {
                check(fill.value() != null && !fill.value().isBlank() && fill.value().length() <= 10000 && fill.value().indexOf(0) < 0
                        && (formula || sources.isEmpty()), "请填写有效的回填值和参数");
            }
            check(fill.digest() == null || formula && fill.digest().matches("[0-9a-f]{64}"), "公式摘要无效");
            return new Fill(fill.fieldId(), fill.mode(), fill.value(), List.copyOf(sources), fill.digest());
        }).toList();
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    public BillEvolution redacted() {
        return new BillEvolution(steps.stream().map(Step::redacted).toList(),
                fills.stream().map(fill -> new Fill(fill.fieldId(), fill.mode(), null, fill.sources(), fill.digest())).toList(),
                fingerprint, issues, changes);
    }

    public boolean requiresConfirmation() {
        return steps.stream().anyMatch(step -> switch (step.kind()) {
            case "RENAME_TABLE", "RENAME_COLUMN", "REQUIRED", "BACKFILL" -> true;
            default -> false;
        });
    }
}
