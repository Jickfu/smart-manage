package sm.domain.sys.base.basicdata.service;

import java.util.List;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.form.BasicDataCommandForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataItemSaveForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataListForm;
import sm.domain.sys.base.basicdata.model.vo.BasicDataListVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataOptionVO;
import sm.domain.sys.base.basicdata.openapi.service.BasicDataOpenApiService;
import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用真实 PostgreSQL 行锁验证同一分类下的树结构写入会串行执行。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BasicDataConcurrencyPostgresTests {
    private static final long CATEGORY_ID = -9300001L;
    private JdbcTemplate jdbc;
    private PostgresWriteFixture database;
    private BasicDataCategoryMapper categoryMapper;
    private BasicDataItemMapper itemMapper;
    private BasicDataTxService writer;
    private BasicDataService reader;
    private Cache<Object, Object> cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        database = new PostgresWriteFixture(BasicDataCategoryMapper.class, BasicDataItemMapper.class);
        jdbc = database.jdbc;
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/basicdata/BasicDataItemMapper.xml");
        categoryMapper = session.getMapper(BasicDataCategoryMapper.class);
        itemMapper = session.getMapper(BasicDataItemMapper.class);
        var helper = mock(CacheHelper.class);
        cache = mock(Cache.class);
        var definition = BaseCacheCatalog.BASIC_DATA_OPTIONS;
        when(helper.getCache(definition.name(), definition.cacheType(), definition.expireSeconds())).thenReturn(cache);
        when(cache.REMOVE("verify-basic-data-lock")).thenReturn(CacheResult.SUCCESS_WITHOUT_MSG);
        writer = new BasicDataTxService(categoryMapper, itemMapper, null, helper, null, mock(CurrentUserContext.class));
        reader = new BasicDataService(categoryMapper, itemMapper, null, writer, null, null);
        Long domainId = jdbc.queryForObject("SELECT id FROM t_sys_domain ORDER BY id LIMIT 1", Long.class);
        jdbc.update("INSERT INTO t_sys_basic_data_category(id, number, name, domain_id) VALUES (?, ?, ?, ?)",
                CATEGORY_ID, "verify-basic-data-lock", "基础数据并发测试", domainId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM t_sys_basic_data_category WHERE id=?", CATEGORY_ID);
    }

    @Test
    void movingToRootClearsParentAndRebuildsTheWholeSubtree() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO t_sys_basic_data_item(id,category_id,number,name,parent_id,number_path,name_path,level,is_leaf,description)
                    VALUES (-9300111,?,'A','甲',NULL,'A','甲',1,false,NULL),
                           (-9300112,?,'B','乙',-9300111,'A/B','甲/乙',2,false,'旧描述'),
                           (-9300113,?,'C','丙',-9300112,'A/B/C','甲/乙/丙',3,true,NULL)
                    """, CATEGORY_ID, CATEGORY_ID, CATEGORY_ID);
            var form = new BasicDataItemSaveForm();
            form.setId(-9300112L);
            form.setCategoryId(CATEGORY_ID);
            form.setNumber("B");
            form.setName("乙");
            form.setVersion(0);
            writer.saveItem(form);
            var moved = itemMapper.selectById(-9300112L);
            assertNull(moved.getParentId());
            assertNull(moved.getDescription());
            assertEquals(1, moved.getLevel());
            assertEquals("B", moved.getNumberPath());
            assertTrue(itemMapper.selectById(-9300111L).getIsLeaf());
            var descendant = itemMapper.selectById(-9300113L);
            assertEquals(2, descendant.getLevel());
            assertEquals("B/C", descendant.getNumberPath());
            assertEquals("乙/丙", descendant.getNamePath());
        });
    }

    @Test
    void saveCannotRestoreAnItemConcurrentlyDisabled() throws Exception {
        long itemId = -9300120L;
        jdbc.update("""
                INSERT INTO t_sys_basic_data_item(id,category_id,number,name,number_path,name_path,level,is_leaf,enabled)
                VALUES (?,?,'A','甲','A','甲',1,true,true)
                """, itemId, CATEGORY_ID);
        try {
            // 等待分类锁后，旧版本必须被拒绝，不能覆盖已提交的禁用命令。
            database.verifyContention(() -> writer.updateItemEnabled(List.of(new BasicDataCommandForm(itemId, 0)), false), () -> {
                var snapshot = itemMapper.selectById(itemId);
                assertTrue(snapshot.getEnabled());
                var form = new BasicDataItemSaveForm();
                form.setId(itemId);
                form.setCategoryId(CATEGORY_ID);
                form.setNumber("A");
                form.setName("甲");
                form.setVersion(snapshot.getVersion());
                form.setDescription("修改说明");
                assertThrows(BizException.class, () -> writer.saveItem(form));
            });
            var result = itemMapper.selectById(itemId);
            assertEquals(Boolean.FALSE, result.getEnabled());
            assertNull(result.getDescription());
            assertEquals(1, result.getVersion());
            verify(cache).REMOVE("verify-basic-data-lock");
        } finally {
            jdbc.update("DELETE FROM t_sys_basic_data_item WHERE id=?", itemId);
        }
    }

    @Test
    void orderedTreeRetainsAncestorsDuringPagingAndPrunesUnavailableBranchesForBothConsumers() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO t_sys_basic_data_item(id,category_id,number,name,parent_id,number_path,name_path,level,is_leaf,sort)
                    VALUES (-9300111,?,'A','甲',NULL,'A','甲',1,true,20),
                           (-9300112,?,'B','乙',NULL,'B','乙',1,false,10),
                           (-9300113,?,'C','丙',-9300112,'B/C','乙/丙',2,true,5),
                           (-9300114,?,'D','丁',-9300112,'B/D','乙/丁',2,true,1)
                    """, CATEGORY_ID, CATEGORY_ID, CATEGORY_ID, CATEGORY_ID);
            var list = new BasicDataListForm();
            list.setCategoryId(CATEGORY_ID);
            list.setPageSize(2);
            assertEquals(List.of("B", "D"), reader.listPage(list).getRecords().stream().map(BasicDataListVO::getNumber).toList());
            list.setPageNum(2);
            assertEquals(List.of("C", "A"), reader.listPage(list).getRecords().stream().map(BasicDataListVO::getNumber).toList());
            list.setPageNum(1);
            list.setKeyword(" 丁 ");
            assertEquals(1L, reader.listPage(list).getTotal());
            assertEquals("D", reader.listPage(list).getRecords().getFirst().getNumber());
            assertEquals(List.of("B", "D", "C", "A"), reader.parentOptions(CATEGORY_ID, null).stream().map(BasicDataOptionVO::getNumber).toList());
            assertEquals(List.of("A"), reader.parentOptions(CATEGORY_ID, -9300112L).stream().map(BasicDataOptionVO::getNumber).toList());
            var external = new BasicDataOpenApiService(categoryMapper, itemMapper);
            String number = "verify-basic-data-lock";
            assertEquals(List.of("D", "C", "A"), reader.getOptionsByNumber(number).stream().map(BasicDataOptionVO::getNumber).toList());
            assertEquals(List.of("D", "C", "A"), external.queryByCategory(number).items().stream()
                    .map(BasicDataOpenApiService.BasicDataItem::number).toList());

            writer.updateItemEnabled(List.of(new BasicDataCommandForm(-9300112L, 0)), false);
            assertEquals(List.of("A"), reader.getOptionsByNumber(number).stream().map(BasicDataOptionVO::getNumber).toList());
            assertEquals(List.of("A"), external.queryByCategory(number).items().stream()
                    .map(BasicDataOpenApiService.BasicDataItem::number).toList());
            assertThrows(BizException.class, () -> writer.updateItemEnabled(List.of(new BasicDataCommandForm(-9300111L, 0),
                    new BasicDataCommandForm(-9300112L, 0)), false));
            assertTrue(itemMapper.selectById(-9300111L).getEnabled());
            writer.updateCategoryEnabled(new BasicDataCommandForm(CATEGORY_ID, 0), false);
            assertEquals(1, categoryMapper.selectById(CATEGORY_ID).getVersion());
            assertThrows(BizException.class, () -> writer.updateCategoryEnabled(new BasicDataCommandForm(CATEGORY_ID, 0), true));
            assertThrows(BizException.class, () -> reader.getOptionsByNumber(number));
            assertThrows(BizException.class, () -> external.queryByCategory(number));
        });
    }

    @Test
    void movingBelowDeepBranchRejectsOverlongDescendantAndRollsBackRoot() {
        jdbc.update("""
                WITH chain AS (
                    SELECT depth, lpad(depth::text, CASE WHEN depth = 16 THEN 37 ELSE 63 END, 'X') AS number
                    FROM generate_series(1, 16) depth
                )
                INSERT INTO t_sys_basic_data_item(id,category_id,number,name,parent_id,number_path,name_path,level,is_leaf)
                SELECT -9300200 - depth, ?, number, depth::text, CASE WHEN depth > 1 THEN -9300199 - depth END,
                       string_agg(number, '/') OVER (ORDER BY depth), string_agg(depth::text, '/') OVER (ORDER BY depth),
                       depth, depth = 16
                FROM chain
                """, CATEGORY_ID);
        jdbc.update("""
                INSERT INTO t_sys_basic_data_item(id,category_id,number,name,parent_id,number_path,name_path,level,is_leaf)
                VALUES (-9300112,?,'B','乙',NULL,'B','乙',1,false),
                       (-9300113,?,'C','丙',-9300112,'B/C','乙/丙',2,true)
                """, CATEGORY_ID, CATEGORY_ID);
        try {
            var form = new BasicDataItemSaveForm();
            form.setCategoryId(CATEGORY_ID);
            form.setId(-9300112L);
            form.setVersion(0);
            form.setNumber("B");
            form.setName("乙");
            // 目标长编码为 997 个字符，移入后的根节点 999、子节点 1001。
            form.setParentId(-9300216L);
            var error = assertThrows(BizException.class,
                    () -> database.transaction.executeWithoutResult(status -> writer.saveItem(form)));
            assertTrue(error.getMessage().contains("路径过长"));
            assertNull(itemMapper.selectById(-9300112L).getParentId());
            assertEquals("B/C", itemMapper.selectById(-9300113L).getNumberPath());
            assertEquals(0, itemMapper.selectById(-9300113L).getVersion());
        } finally {
            jdbc.update("DELETE FROM t_sys_basic_data_item WHERE category_id=?", CATEGORY_ID);
        }
    }

    @Test
    void categoryRowSerializesTreeWriters() throws Exception {
        database.verifyContention(() -> categoryMapper.selectForUpdate(CATEGORY_ID),
                () -> categoryMapper.selectForUpdate(CATEGORY_ID));
    }
}
