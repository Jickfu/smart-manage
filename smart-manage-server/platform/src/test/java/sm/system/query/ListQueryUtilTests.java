package sm.system.query;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.model.form.AppListForm;
import sm.system.exception.BizException;
import sm.system.form.PageForm;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ListQueryUtilTests {
    @ParameterizedTest
    @ValueSource(strings = {
            "[] []",
            "[{\"field\":\"name\",\"operator\":0,\"value\":\"test\"}]",
            "[{\"field\":\"name\",\"operator\":\"EQ\",\"value\":{\"name\":\"test\"}}]",
            "[{\"field\":\"name\",\"operator\":\"CONTAINS\",\"value\":[\"test\"]}]"
    })
    void invalidFilterPayloadsMustNotBecomeValidConditions(String filters) {
        var form = new PageForm();
        form.setFilters(filters);
        var wrapperError = assertThrows(BizException.class, () -> ListQueryUtil.apply(
                new LambdaQueryWrapper<AppEntity>(), form,
                Map.of("name", ListQueryUtil.string(AppEntity::getName, true))));
        var sqlError = assertThrows(BizException.class, () -> ListSqlQuery.of(form,
                Map.of("name", ListSqlQuery.string("a.name", true))));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), wrapperError.getCode());
        assertEquals(wrapperError.getCode(), sqlError.getCode());
    }

    @Test
    void numericComparisonKeepsAllDigitsOfTheSuppliedId() {
        PageForm form = new PageForm();
        form.setFilters("[{\"field\":\"id\",\"operator\":\"EQ\",\"value\":1987654321098765432.0}]");
        var query = ListSqlQuery.of(form, Map.of("id", ListSqlQuery.number("a.id", true)));
        assertEquals(new BigDecimal("1987654321098765432.0"), query.conditions().getFirst().value());

        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new MybatisConfiguration(), "number-test"),
                AppEntity.class);
        var wrapper = new LambdaQueryWrapper<AppEntity>();
        ListQueryUtil.apply(wrapper, form, Map.of("id", ListQueryUtil.number(AppEntity::getId, false)));
        wrapper.getSqlSegment();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(query.conditions().getFirst().value()));
    }

    @Test
    void pageFormNormalizesMissingAndOutOfRangeValues() {
        PageForm form = new PageForm();
        form.setPageNum(null);
        form.setPageSize(null);
        assertEquals(1, form.getPageNum());
        assertEquals(10, form.getPageSize());
        form.setPageNum(-1);
        form.setPageSize(0);
        assertEquals(1, form.getPageNum());
        assertEquals(10, form.getPageSize());
        form.setPageNum(3);
        form.setPageSize(101);
        assertEquals(3, form.getPageNum());
        assertEquals(100, form.getPageSize());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "[{\"field\":\"createdAt\",\"operator\":\"EQ\",\"value\":\"+999999999-12-31\"}]",
            "[{\"field\":\"createdAt\",\"operator\":\"BETWEEN\",\"values\":[\"2026-08-01\",\"+999999999-12-31\"]}]"
    })
    void bothQueryPathsRejectNullFiltersAndUnrepresentableDateBounds(String filters) {
        var form = new PageForm();
        form.setFilters(filters);
        var wrapperError = assertThrows(BizException.class, () -> ListQueryUtil.apply(
                new LambdaQueryWrapper<AppEntity>(), form,
                Map.of("createdAt", ListQueryUtil.dateTime(AppEntity::getCreateTime, false))));
        var sqlError = assertThrows(BizException.class, () -> ListSqlQuery.of(form,
                Map.of("createdAt", ListSqlQuery.dateTime("a.create_time", false))));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), wrapperError.getCode());
        assertEquals(wrapperError.getCode(), sqlError.getCode());
        assertEquals(wrapperError.getMsg(), sqlError.getMsg());
    }

    @Test
    void dateTimeBoundsAgreeAcrossQueryPathsAndIncludeLastSecond() {
        var form = new PageForm();
        form.setFilters("""
                [{"field":"createdAt","operator":"BETWEEN","values":["2031-01-01T12:30","2031-01-01 23:59:59"]},
                 {"field":"createdAt","operator":"EQ","value":"2031-01-01 08:05:10"}]
                """);
        var query = ListSqlQuery.of(form, Map.of("createdAt", ListSqlQuery.dateTime("a.create_time", false)));
        assertEquals(LocalDateTime.of(2031, 1, 1, 12, 30), query.conditions().getFirst().begin());
        assertEquals(LocalDateTime.of(2031, 1, 2, 0, 0), query.conditions().getFirst().endExclusive());
        assertEquals(LocalDateTime.of(2031, 1, 1, 8, 5, 11), query.conditions().getLast().endExclusive());
        var wrapper = new LambdaQueryWrapper<AppEntity>();
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new MybatisConfiguration(), "time-test"), AppEntity.class);
        ListQueryUtil.apply(wrapper, form, Map.of("createdAt", ListQueryUtil.dateTime(AppEntity::getCreateTime, false)));
        wrapper.getSqlSegment();
        for (var condition : query.conditions()) {
            assertTrue(wrapper.getParamNameValuePairs().containsValue(condition.begin()));
            assertTrue(wrapper.getParamNameValuePairs().containsValue(condition.endExclusive()));
        }
        form.setFilters("""
                [{"field":"createdAt","operator":"BETWEEN","values":["2031-01-02 00:00:00","2031-01-01 23:59:59"]}]
                """);
        assertThrows(BizException.class, () -> ListSqlQuery.of(form, Map.of("createdAt", ListSqlQuery.dateTime("a.create_time", false))));
    }

    @Test
    void relativeRangesUseOneBeijingDateDespiteHostAndClockZone() {
        var clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-31T16:00:00Z"),
                java.time.ZoneId.of("America/Los_Angeles"));
        PageForm form = new PageForm();
        form.setFilters("[{\"field\":\"createdAt\",\"operator\":\"TODAY\"},"
                + "{\"field\":\"createdAt\",\"operator\":\"THIS_MONTH\"}]");
        var query = ListSqlQuery.of(form,
                Map.of("createdAt", ListSqlQuery.dateTime("a.create_time", false)), clock);
        assertEquals(LocalDate.of(2027, 1, 1), ListQueryUtil.businessToday(clock));
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0), query.conditions().getFirst().begin());
        assertEquals(LocalDateTime.of(2027, 2, 1, 0, 0), query.conditions().getLast().endExclusive());

        var wrapper = new LambdaQueryWrapper<AppEntity>();
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new MybatisConfiguration(), "date-test"),
                AppEntity.class);
        ListQueryUtil.apply(wrapper, form, Map.of("createdAt", ListQueryUtil.dateTime(AppEntity::getCreateTime, false)), clock);
        wrapper.getSqlSegment();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(LocalDateTime.of(2027, 1, 1, 0, 0)));
        assertTrue(wrapper.getParamNameValuePairs().containsValue(LocalDateTime.of(2027, 2, 1, 0, 0)));
    }

    @Test
    void sqlQueryUsesServerWhitelistAndNormalizesDateRange() {
        AppListForm form = new AppListForm();
        form.setFilters("[{\"field\":\"createdAt\",\"type\":\"date\","
                + "\"operator\":\"BETWEEN\",\"values\":[\"2026-08-01\",\"2026-08-18\"]}]");
        form.setSortField("name");
        form.setSortOrder("DESC");
        ListSqlQuery query = ListSqlQuery.of(form, Map.of(
                "createdAt", ListSqlQuery.dateTime("a.create_time", false),
                "name", ListSqlQuery.string("a.name", true)));

        assertEquals("a.name", query.sortColumn());
        assertEquals("DESC", query.sortOrder());
        assertEquals(LocalDateTime.of(2026, 8, 1, 0, 0), query.conditions().getFirst().begin());
        assertEquals(LocalDateTime.of(2026, 8, 19, 0, 0), query.conditions().getFirst().endExclusive());
    }

    @Test
    void rejectsUnknownClientFieldAndInvalidSortDirection() {
        PageForm unknownField = new PageForm();
        unknownField.setFilters("[{\"field\":\"name desc; drop table x\",\"type\":\"string\","
                + "\"operator\":\"EQ\",\"value\":\"x\"}]");
        assertThrows(BizException.class, () -> ListSqlQuery.of(unknownField,
                Map.of("name", ListSqlQuery.string("a.name", true))));

        PageForm invalidOrder = new PageForm();
        invalidOrder.setSortField("name");
        invalidOrder.setSortOrder("DESC NULLS FIRST");
        assertThrows(BizException.class, () -> ListSqlQuery.of(invalidOrder,
                Map.of("name", ListSqlQuery.string("a.name", true))));
    }

    @Test
    void sharedSqlFragmentResolvesForAllJoinMappers() throws Exception {
        MybatisConfiguration configuration = new MybatisConfiguration();
        List<String> resources = List.of(
                "mapper/common/ListSqlQueryMapper.xml",
                "mapper/sys/base/app/AppMapper.xml",
                "mapper/sys/base/feature/FeatureMapper.xml",
                "mapper/sys/base/numberrule/NumberRuleMapper.xml",
                "mapper/sys/base/permission/PermissionMapper.xml",
                "mapper/sys/base/sysparam/SysParamMapper.xml",
                "mapper/sys/base/weakpassword/WeakPasswordMapper.xml",
                "mapper/sys/message/inbox/InboxMessageMapper.xml",
                "mapper/sys/scheduler/JobMapper.xml",
                "mapper/sys/base/user/UserMapper.xml");
        for (String resource : resources) {
            try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
                assertNotNull(stream, resource);
                new XMLMapperBuilder(stream, configuration, resource, configuration.getSqlFragments()).parse();
            }
        }
        assertTrue(configuration.hasStatement("sm.domain.sys.base.app.mapper.AppMapper.selectListPage"));
        AppListForm form = new AppListForm();
        form.setFilters("[{\"field\":\"name\",\"type\":\"string\",\"operator\":\"CONTAINS\",\"value\":\"系统\"}]");
        ListSqlQuery listQuery = ListSqlQuery.of(form,
                Map.of("name", ListSqlQuery.string("a.name", true)));
        String sql = configuration.getMappedStatement("sm.domain.sys.base.app.mapper.AppMapper.selectListPage")
                .getBoundSql(Map.of("form", form, "listQuery", listQuery)).getSql();
        assertTrue(sql.contains("a.name LIKE CONCAT"));
        assertFalse(sql.contains("${"));

        // 快速搜索和列筛选走两套绑定路径，按真实 XML 检查所有关键字占位符。
        var quickSearch = Map.of("form", Map.of("keyword", "业务_10%\\"), "listQuery", ListSqlQuery.of(new PageForm(), Map.of()));
        for (String statement : List.of(
                "base.app.mapper.AppMapper.selectListPage",
                "base.feature.mapper.FeatureMapper.selectListPage",
                "base.numberrule.mapper.NumberRuleMapper.selectListPage",
                "base.permission.mapper.PermissionMapper.selectListPage",
                "base.permission.mapper.PermissionMapper.selectPage",
                "base.sysparam.mapper.SysParamMapper.selectListPage",
                "base.weakpassword.mapper.WeakPasswordMapper.selectListPage",
                "message.inbox.mapper.InboxMessageMapper.selectAdminListPage",
                "scheduler.mapper.JobMapper.selectListPage")) {
            var bound = configuration.getMappedStatement("sm.domain.sys." + statement).getBoundSql(quickSearch);
            assertEquals("业务\\_10\\%\\\\", bound.getAdditionalParameter("likeKeyword"), statement);
            assertFalse(bound.getParameterMappings().isEmpty(), statement);
            assertTrue(bound.getParameterMappings().stream().allMatch(binding -> "likeKeyword".equals(binding.getProperty())), statement);
        }
    }
}
