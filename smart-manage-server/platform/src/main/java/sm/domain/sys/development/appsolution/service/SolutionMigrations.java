package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import tools.jackson.databind.JsonNode;

import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;
import static sm.domain.sys.development.appsolution.service.SolutionPackage.BILL;

/** 方案仅携带来源定义的摘要与受限回填声明，不导出历史表单、样例行、执行结果或目标库版本。 */
final class SolutionMigrations {
    private SolutionMigrations() {
    }

    record Revision(int version, String digest, List<Fill> fills) {
    }

    /** 来源版本来自上次成功安装的回执。目标端的单据版本与定义摘要由安装基线核验。 */
    record Origin(int version, String digest) {
    }

    static Map<String, List<Revision>> history(BillDelivery bills, List<BillDelivery.Snapshot> selected) {
        var result = new TreeMap<String, List<Revision>>();
        var keys = selected.stream().map(BillDelivery.Snapshot::objectKey).collect(Collectors.toSet());
        bills.visitHistory(keys, (key, item) -> result.computeIfAbsent(key, ignored -> new ArrayList<>())
                .add(new Revision(item.version(), SolutionArchive.hash(item.definition()), item.fills())));
        result.replaceAll((key, path) -> List.copyOf(path));
        return result;
    }

    /** 禁止 JSON 自动把字符串版本、数值型固定值等转为另一种声明。 */
    static void verifyTypes(JsonNode paths) {
        check(paths.isObject(), "方案迁移声明格式错误");
        for (var path : paths) {
            check(path.isArray(), "单据升级路径必须按版本排列");
            for (var step : path) {
                check(step.path("version").isInt() && step.path("digest").isString() && step.path("fills").isArray(), "单据迁移版本、摘要或声明格式错误");
                for (var fill : step.path("fills")) {
                    check(fill.path("fieldId").isString() && fill.path("mode").isString()
                            && (!fill.hasNonNull("value") || fill.path("value").isString())
                            && (!fill.hasNonNull("digest") || fill.path("digest").isString())
                            && fill.path("sources").isArray() && fill.path("sources").values().stream().allMatch(JsonNode::isString), "回填声明须按字段标识提供文本参数");
                }
            }
        }
    }

    static void verify(Manifest manifest) {
        var paths = manifest.migrations();
        check((manifest.formatVersion() == 5) == (paths != null), "方案格式与迁移声明不匹配");
        if (paths == null) {
            return;
        }
        var bills = manifest.ofKind(BILL);
        check(paths.keySet().equals(bills.stream().map(Member::key).collect(Collectors.toSet())), "单据与迁移路径不匹配");
        for (var bill : bills) {
            var path = paths.get(bill.key());
            check(path != null && path.size() == bill.version(), "缺少连续升级路径：" + bill.key());
            int expected = 1;
            for (var step : path) {
                check(step != null && step.version() == expected && step.digest() != null && step.digest().matches("[a-f0-9]{64}") && step.fills() != null,
                        "升级路径不连续或版本摘要无效：" + bill.key() + " V" + expected);
                // 首装虽不执行历史填数，仍须拒绝夹带无效声明的制品。
                BillEvolution.normalize(step.fills());
                expected++;
            }
            check(path.getLast().digest().equals(bill.digest()), "迁移路径末版与发布定义不一致：" + bill.key());
        }
    }

    static List<Fill> pending(Manifest manifest, Member member, Origin origin) {
        if (origin == null) {
            // 空库首装、新增成员只生成最终结构，不得回放来源环境的历史补数。
            return List.of();
        }
        String key = member.key();
        check(origin.version() > 0 && origin.version() <= member.version(), "来源单据版本倒退或安装回执无效：" + key);
        if (manifest.migrations() == null) {
            check(origin.digest() == null, "缺少已纳管单据的升级路径：" + key);
            // 旧制品能核对相邻两版的实际差异，但没有中间版本的迁移声明。
            check(member.version() - origin.version() <= 1, "旧格式缺少连续升级路径，请逐版升级或使用新格式重新发布：" + key);
            return List.of();
        }
        var path = manifest.migrations().get(key);
        var base = path.get(origin.version() - 1);
        // 旧包的回执只有来源版本。首次升级仍验证谱系和实际落地基线，之后同时约束来源摘要。
        check(origin.digest() == null || origin.digest().equals(base.digest()), "来源版本与上次安装的定义摘要不一致：" + key + " V" + origin.version());
        return merge(key, path.subList(origin.version(), path.size()));
    }

    private static List<Fill> merge(String key, List<Revision> revisions) {
        var fields = new LinkedHashMap<String, Fill>();
        var versions = new HashMap<String, Integer>();
        for (var revision : revisions) {
            for (var fill : revision.fills()) {
                var previous = fields.putIfAbsent(fill.fieldId(), fill);
                check(previous == null || previous.equals(fill), "同一字段跨版本回填声明不同，请按版本分步升级：" + key + " / " + fill.fieldId());
                versions.putIfAbsent(fill.fieldId(), revision.version());
            }
        }
        // 目标端只执行一次原子迁移。跨版本引用另一次回填的结果时，不能把中间值冒充最终值。
        for (var fill : fields.values()) {
            for (var source : fill.sources()) {
                check(!versions.containsKey(source) || versions.get(source).equals(versions.get(fill.fieldId())),
                        "回填依赖中间版本，请按版本分步升级：" + key + " / " + fill.fieldId());
            }
        }
        return BillEvolution.normalize(List.copyOf(fields.values()));
    }
}
