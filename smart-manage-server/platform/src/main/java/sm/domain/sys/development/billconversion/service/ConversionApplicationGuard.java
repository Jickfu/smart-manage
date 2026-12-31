package sm.domain.sys.development.billconversion.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.common.ApplicationUseGuard;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 只核对转换规则编译结果与绑定版本，不执行试算或写入目标单据。 */
@Component
@RequiredArgsConstructor
class ConversionApplicationGuard implements ApplicationUseGuard {
    private final JdbcTemplate jdbc;
    private final ConversionPlanning planning;
    private final ConversionWriter writer;
    private final JsonMapper json;

    @Override
    public void verify(String application, boolean enable) {
        String prefix = application + ".";
        if (!enable) {
            var dependencies = jdbc.queryForList("""
                    SELECT rule.number FROM t_sys_bill_conversion rule
                      JOIN t_sys_app app ON app.number=split_part(rule.source_key,'.',2) AND app.enabled
                      JOIN t_sys_domain domain ON domain.id=app.domain_id AND domain.enabled
                     WHERE rule.published_version>0 AND starts_with(rule.target_key,?) AND NOT starts_with(rule.source_key,?)
                     ORDER BY rule.number
                    """, String.class, prefix, prefix);
            check(dependencies.isEmpty(), "其他应用的转换仍需使用本应用：" + String.join("、", dependencies));
            return;
        }
        var rules = jdbc.query("""
                SELECT rule.number,release.definition FROM t_sys_bill_conversion rule
                  JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
                 WHERE starts_with(rule.source_key,?) ORDER BY rule.number
                """, (row, index) -> new Published(row.getString(1), json.readValue(row.getString(2), ConversionSnapshot.class)), prefix);
        for (var published : rules) {
            var current = planning.lock(published.snapshot().rule(), List.of());
            check(current.equals(published.snapshot()), "转换规则的单据结构已变化，请重新发布：" + published.number());
            writer.validatePublication(current);
        }
    }

    private record Published(String number, ConversionSnapshot snapshot) {
    }
}
