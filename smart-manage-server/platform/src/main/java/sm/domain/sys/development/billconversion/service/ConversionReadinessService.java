package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 只解析已发布规则及计量依赖。不能借用检查人的权限筛选业务行、读取关联或执行插件。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class ConversionReadinessService {
    private final BillPushMapper mapper;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final BillReadinessService bills;
    private final ConversionPlanning planning;

    public record Rule(String source, String number, String name, int version) {
    }

    public record Quantity(String entry, String field, String targetEntry, String targetField) {
    }

    public record Plan(BillDescriptor source, BillDescriptor target, List<String> head, List<String> lines,
            List<String> parameters, boolean writeback, List<Quantity> quantities, List<ConversionIssueVO> issues) {
    }

    public List<Rule> rules(String application) {
        return jdbc.query("""
            SELECT rule.source_key,rule.number,release.name,rule.published_version FROM t_sys_bill_conversion rule
              JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
             WHERE starts_with(rule.source_key,?) ORDER BY rule.number
            """, (row, index) -> new Rule(row.getString(1), row.getString(2), row.getString(3), row.getInt(4)), application + ".");
    }

    public Plan inspect(String sourceKey, String number, boolean manual) {
        var release = mapper.candidates(Set.of(sourceKey)).stream().filter(item -> item.number().equals(number)).findFirst();
        check(release.isPresent(), "当前来源无对应的已发布转换规则，请核对计量绑定");
        var snapshot = json.readValue(release.orElseThrow().definition(), ConversionSnapshot.class);
        var rule = snapshot.rule();
        check(sourceKey.equals(rule.source().objectKey()), "规则来源与发布登记不一致");
        var source = bills.dependency(sourceKey, sourceKey);
        var target = bills.dependency(sourceKey, rule.target().objectKey());
        var issues = new ArrayList<ConversionIssueVO>();
        if (manual) {
            check(ConversionPlanning.snapshot(rule, source, target).equals(snapshot), "转换两端的版本或结构已变更，请重新发布规则");
            planning.compileDefinition(snapshot, List.of(), issues);
        }
        // 进度报表读取历史关联，不依赖当前映射插件，但仍须能解析两端的实际数量字段。
        var quantities = rule.entries().stream().filter(item -> item.hasQuantityBinding())
                .map(item -> new Quantity(item.sourceEntryId(), item.sourceQuantityFieldId(), item.targetEntryId(), item.targetQuantityFieldId())).toList();
        var group = rule.grouping();
        return new Plan(source, target, group == null ? List.of() : group.headFields(), group == null ? List.of() : group.lineFields(),
                group == null ? List.of() : group.parameters(), !rule.writebacks().isEmpty(), quantities, List.copyOf(issues));
    }
}
