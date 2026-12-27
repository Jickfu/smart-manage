package sm.infrastructure.json;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.user.model.form.CurrentUserProfileForm;
import sm.domain.sys.monitor.common.model.form.AuditLogDetailForm;
import sm.system.response.PageData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonConfigTests {
    private final JsonMapper mapper;

    JsonConfigTests() {
        var builder = JsonMapper.builder();
        new JsonConfig().customizer().customize(builder);
        mapper = builder.build();
    }

    @Test
    void profileBirthdayMustNotBeSilentlyMovedToTheEndOfTheMonth() {
        assertThrows(DatabindException.class, () -> mapper.readValue(
                "{\"birthday\":\"2026-02-29\"}", CurrentUserProfileForm.class));
        assertEquals(LocalDate.of(2024, 2, 29), mapper.readValue(
                "{\"birthday\":\"2024-02-29\"}", CurrentUserProfileForm.class).getBirthday());
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-04-31 20:00:00", "2026-12-31 24:00:00"})
    void invalidAuditTimeMustNotBeMovedToAnotherSecond(String time) {
        assertThrows(DatabindException.class, () -> mapper.readValue(
                "{\"id\":\"123\",\"createTime\":\"" + time + "\"}", AuditLogDetailForm.class));
    }

    @Test
    void snowflakeIdIsTextButPageNumbersRemainNumeric() {
        var detail = new AuditLogDetailForm(1987654321098765432L, LocalDateTime.of(2024, 2, 29, 23, 59, 59));
        var page = mapper.readTree(mapper.writeValueAsString(PageData.of(1, 1, 20, List.of(detail))));
        assertTrue(page.get("total").isIntegralNumber());
        assertTrue(page.get("pageNum").isIntegralNumber());
        assertTrue(page.get("pageSize").isIntegralNumber());
        var record = page.get("records").get(0);
        assertEquals("1987654321098765432", record.get("id").stringValue());
        assertEquals("2024-02-29 23:59:59", record.get("createTime").stringValue());
        assertEquals(detail, mapper.treeToValue(record, AuditLogDetailForm.class));
    }
}
