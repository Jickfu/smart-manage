package sm.domain.sys.development.report.contract;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 一张报表只有一个主粒度。进度按本行或其直接子行的指定规则汇总，分配报表直接展开一笔分配，不能同时展开其他集合。 */
public record LineReport(String mode, String entryId, List<String> columns, String unitFieldId, String ruleNumber,
        String measuredEntryId, String measureFieldId, String sortFieldId, boolean descending, boolean drill) {
    public Set<String> fields(String metric) {
        var selected = new LinkedHashSet<>(columns);
        if (metric != null) {
            selected.add(metric);
        }
        if (measureFieldId != null) {
            selected.add(measureFieldId);
        }
        if (unitFieldId != null) {
            selected.add(unitFieldId);
        }
        return Set.copyOf(selected);
    }

    public boolean chain() {
        return !"DETAIL".equals(mode);
    }

    public LineReport copyWithRule(String rule) {
        return new LineReport(mode, entryId, columns, unitFieldId, rule, measuredEntryId, measureFieldId, sortFieldId, descending, drill);
    }
}
