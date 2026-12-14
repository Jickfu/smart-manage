package sm.domain.sys.base.basicdata.service;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.entity.BasicDataItemEntity;
import sm.domain.sys.base.basicdata.model.form.BasicDataItemSaveForm;
import sm.system.util.EnabledCommandUtil;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 使用真实 PostgreSQL 行锁验证同一分类下的树结构写入会串行执行。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BasicDataConcurrencyPostgresTests {
    private static final long CATEGORY_ID = -9300001L;
    private JdbcTemplate jdbc;
    private PostgresWriteFixture database;
    private BasicDataCategoryMapper categoryMapper;
    private BasicDataItemMapper itemMapper;

    @BeforeEach
    void setUp() throws Exception {
        database = new PostgresWriteFixture(BasicDataCategoryMapper.class, BasicDataItemMapper.class);
        jdbc = database.jdbc;
        var session = database.session();
        categoryMapper = session.getMapper(BasicDataCategoryMapper.class);
        itemMapper = session.getMapper(BasicDataItemMapper.class);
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
            new BasicDataTxService(categoryMapper, itemMapper, null, null, null).saveItem(form);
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
            // 普通查询仍读到已启用快照，更新时等待独立停用事务提交。
            database.verifyContention(() -> EnabledCommandUtil.update(itemMapper,
                    BasicDataItemEntity::getId, BasicDataItemEntity::getEnabled, List.of(itemId), false, "资料"), () -> {
                        var snapshot = itemMapper.selectById(itemId);
                        assertTrue(snapshot.getEnabled());
                        snapshot.setDescription("修改说明");
                        assertEquals(1, itemMapper.updateById(snapshot));
                    });
            var result = itemMapper.selectById(itemId);
            assertEquals(Boolean.FALSE, result.getEnabled());
            assertEquals("修改说明", result.getDescription());
        } finally {
            jdbc.update("DELETE FROM t_sys_basic_data_item WHERE id=?", itemId);
        }
    }

    @Test
    void categoryRowSerializesTreeWriters() throws Exception {
        database.verifyContention(() -> categoryMapper.selectForUpdate(CATEGORY_ID),
                () -> categoryMapper.selectForUpdate(CATEGORY_ID));
    }
}
