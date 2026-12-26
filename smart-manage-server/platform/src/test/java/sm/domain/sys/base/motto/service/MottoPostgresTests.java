package sm.domain.sys.base.motto.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;

import sm.domain.sys.base.motto.converter.MottoConverter;
import sm.domain.sys.base.motto.mapper.MottoMapper;
import sm.domain.sys.base.motto.model.form.MottoDeleteForm;
import sm.domain.sys.base.motto.model.form.MottoListForm;
import sm.domain.sys.base.motto.model.form.MottoSaveForm;
import sm.domain.sys.base.motto.model.vo.MottoVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MottoPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(MottoMapper.class);
    private MottoMapper mapper;
    private MottoService service;

    @BeforeEach
    void setUp() throws Exception {
        mapper = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/motto/MottoMapper.xml")
                .getMapper(MottoMapper.class);
        service = new MottoService(mapper, Mappers.getMapper(MottoConverter.class), new MottoTxService(mapper));
    }

    @Test
    void seedAndRandomLookupRespectTheSamePeriodsAsTheList() {
        var counts = service.periodCounts();
        assertEquals(4, counts.size());
        for (var group : Map.of("MORNING", 20, "NOON", 2, "AFTERNOON", 7, "EVENING", 19).entrySet()) {
            var query = new MottoListForm();
            query.setPageSize(50);
            query.setFilters("""
                    [{"field":"period","operator":"IN","values":["%s"]}]
                    """.formatted(group.getKey()));
            List<String> texts = service.listPage(query).getRecords().stream().map(MottoVO::getContent).toList();
            assertEquals(group.getValue(), texts.size());
            assertEquals(group.getValue(), counts.stream().filter(item -> group.getKey().equals(item.getPeriod())).findFirst().orElseThrow().getTotal());
            assertTrue(texts.contains(mapper.selectRandomContent(group.getKey())));
        }
    }

    @Test
    void editsBecomeVisibleImmediatelyAndStaleCommandsAreRejected() {
        database.transaction.executeWithoutResult(status -> {
            // 仅清理本事务中测试的时段，结束时回滚，保留其他测试依赖的初始化数据。
            status.setRollbackOnly();
            database.jdbc.update("DELETE FROM t_sys_motto WHERE period = 'NOON'");
            assertNull(mapper.selectRandomContent("NOON"));
            var form = new MottoSaveForm();
            form.setPeriod("NOON");
            form.setContent(" 午间休息 ");
            Long id = service.save(form);
            var saved = service.detail(id);
            assertEquals("午间休息", mapper.selectRandomContent("NOON"));
            form.setId(id);
            form.setVersion(saved.getVersion());
            form.setContent("午后再出发");
            service.save(form);
            assertEquals("午后再出发", mapper.selectRandomContent("NOON"));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());

            var deletion = new MottoDeleteForm();
            deletion.setId(id);
            deletion.setVersion(saved.getVersion());
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.delete(deletion)).getCode());
            deletion.setVersion(service.detail(id).getVersion());
            service.delete(deletion);
            assertNull(mapper.selectRandomContent("NOON"));
        });
    }

    @Test
    void duplicateContentIsOnlyRejectedWithinOnePeriod() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var form = new MottoSaveForm();
            form.setContent("跨时段重复测试");
            form.setPeriod("NOON");
            service.save(form);
            form.setPeriod("EVENING");
            service.save(form);
            assertEquals(ResultEnum.UNIQUE_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
        });
    }
}
