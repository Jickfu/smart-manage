package sm.domain.sys.monitor.common.util;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.monitor.loginlog.model.form.LoginLogListForm;
import sm.domain.sys.monitor.operatelog.model.form.OperateLogListForm;
import sm.domain.sys.monitor.script.model.form.ScriptLogListForm;
import sm.domain.sys.monitor.sql.model.form.SqlLogListForm;
import sm.infrastructure.json.JsonConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LogQueryValidatorTests {
    @Test
    void auditLogFormsReadDesktopTimeRangeAndIncludeWholeEndSecond() {
        var builder = JsonMapper.builder();
        new JsonConfig().customizer().customize(builder);
        var mapper = builder.build();
        String range = """
                {"beginTime":"2026-12-31 23:59:59","endTime":"2026-12-31 23:59:59"}
                """;
        String executionRange = range.replace("beginTime", "startTime");
        var end = LocalDateTime.of(2026, 12, 31, 23, 59, 59);
        assertEquals(end, mapper.readValue(range, LoginLogListForm.class).getBeginTime());
        assertEquals(end, mapper.readValue(range, OperateLogListForm.class).getEndTime());
        assertEquals(end, mapper.readValue(executionRange, ScriptLogListForm.class).getStartTime());
        assertEquals(end, mapper.readValue(executionRange, SqlLogListForm.class).getEndTime());
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0), LogQueryValidator.exclusiveEnd(end));
        assertNull(LogQueryValidator.exclusiveEnd(null));
    }

    @Test
    void restrictedBeginTimeCannotBeRelaxedByClient() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 8, 8, 12, 0);

        assertEquals(cutoff, LogQueryValidator.resolveRestrictedBeginTime(null, cutoff));
        assertEquals(cutoff, LogQueryValidator.resolveRestrictedBeginTime(cutoff.minusDays(30), cutoff));
        assertEquals(cutoff.plusDays(1),
                LogQueryValidator.resolveRestrictedBeginTime(cutoff.plusDays(1), cutoff));
    }
}
