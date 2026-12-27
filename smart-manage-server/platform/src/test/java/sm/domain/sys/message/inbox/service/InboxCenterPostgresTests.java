package sm.domain.sys.message.inbox.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.apache.ibatis.session.LocalCacheScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.base.user.apppin.mapper.UserAppPinMapper;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.mapper.InboxMessageMapper;
import sm.domain.sys.message.inbox.mapper.InboxRecipientMapper;
import sm.domain.sys.message.inbox.model.form.InboxCursorListForm;
import sm.domain.sys.message.inbox.model.form.InboxMarkReadForm;
import sm.domain.sys.message.inbox.model.form.InboxMessageListForm;
import sm.domain.sys.message.inbox.model.form.InboxMessageSaveForm;
import sm.domain.sys.message.inbox.model.form.InboxMessageVersionForm;
import sm.domain.sys.message.inbox.model.form.InboxReceiptKeyForm;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 空库迁移后的真实SQL验证：内置固定偏好不串用户，时间和类型筛选发生在游标截取前。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class InboxCenterPostgresTests {
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private UserAppPinMapper pinMapper;
    private InboxRecipientMapper recipientMapper;
    private InboxMessageMapper messageMapper;
    private final CurrentUserContext context = mock(CurrentUserContext.class);
    private InboxMessageAdminService admin;
    private InboxService inbox;

    @BeforeEach
    void setUp() throws Exception {
        var fixture = new PostgresWriteFixture(UserAppPinMapper.class, InboxRecipientMapper.class, InboxMessageMapper.class);
        jdbc = fixture.jdbc;
        transaction = fixture.transaction;
        var session = fixture.session("mapper/sys/base/user/UserAppPinMapper.xml",
                "mapper/sys/message/inbox/InboxRecipientMapper.xml", "mapper/sys/message/inbox/InboxMessageMapper.xml",
                "mapper/common/ListSqlQueryMapper.xml");
        // JDBC 夹具与真实 Mapper 共用事务，开启分页总数与审计填充，关闭跨语句一级缓存。
        var configuration = session.getConfiguration();
        configuration.setLocalCacheScope(LocalCacheScope.STATEMENT);
        var pagination = new MybatisPlusInterceptor();
        pagination.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        configuration.addInterceptor(pagination);
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenAnswer(invocation -> context.getUserId());
        GlobalConfigUtils.getGlobalConfig(configuration).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        messageMapper = session.getMapper(InboxMessageMapper.class);
        pinMapper = session.getMapper(UserAppPinMapper.class);
        recipientMapper = session.getMapper(InboxRecipientMapper.class);
        var writes = new InboxMessageTxService(messageMapper, recipientMapper, mock(UserReferenceReader.class), context);
        admin = new InboxMessageAdminService(messageMapper, writes);
        inbox = new InboxService(recipientMapper, writes, context, null);
    }

    @Test
    void repeatedSystemNotificationInOneTransactionKeepsTheOriginalReceipts() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long recipientId = jdbc.queryForObject("SELECT id FROM t_sys_user WHERE enabled ORDER BY id LIMIT 1", Long.class);
            var publisher = new InboxNotificationService(new InboxMessageTxService(messageMapper, recipientMapper,
                    mock(UserReferenceReader.class), null));
            var command = new InboxNotificationCommand("verify-inbox", "repeat", List.of(recipientId),
                    "幂等验证", "正文", "NORMAL", LocalDateTime.now().plusDays(1), null, null, null, null);
            Long messageId = publisher.publish(command);
            assertEquals(messageId, publisher.publish(command));
            assertEquals(1, jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_inbox_recipient a JOIN t_sys_inbox_message b ON b.id = a.message_id
                    WHERE a.message_id = ? AND a.user_id = ? AND a.audience_type = 'USERS' AND a.expire_time = b.expire_time
                    """, Integer.class, messageId, recipientId));
        });
    }

    @Test
    void broadcastManagementExcludesTargetedAndOtherSceneMessagesFromQueriesAndCommands() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            LocalDateTime received = LocalDateTime.now().withNano(123456000);
            insertMessage(9300000061L, "USERS", received, false, 9300000060L);
            insertMessage(9300000062L, "ALL_ENABLED_USERS", received, false, 9300000060L);
            insertMessage(9300000063L, "USERS", received, false, 9300000060L);
            // 单独满足场景或范围的记录也不属于全站公告。
            jdbc.update("UPDATE t_sys_inbox_message SET scene_key = 'admin.broadcast' WHERE id = 9300000063");
            var form = new InboxMessageListForm();
            form.setKeyword("正文");
            assertEquals(0, admin.listPage(form).getTotal());
            assertTrue(admin.listPage(form).getRecords().isEmpty());
            for (Long messageId : List.of(9300000061L, 9300000062L, 9300000063L)) {
                var command = new InboxMessageVersionForm(messageId, 0);
                var save = draft();
                save.setId(messageId);
                save.setVersion(0);
                int notFound = ResultEnum.NOT_FOUND.getCode();
                assertEquals(notFound, assertThrows(BizException.class, () -> admin.detail(messageId)).getCode());
                assertEquals(notFound, assertThrows(BizException.class, () -> admin.save(save)).getCode());
                assertEquals(notFound, assertThrows(BizException.class, () -> admin.publish(command)).getCode());
                assertEquals(notFound, assertThrows(BizException.class, () -> admin.retry(command)).getCode());
            }
            var key = receipt(9300000061L, received);
            when(context.getUserId()).thenReturn(9300000060L);
            assertEquals("正文", inbox.detail(key).getContent());
            when(context.getUserId()).thenReturn(9300000069L);
            assertThrows(BizException.class, () -> inbox.detail(key));
        });
    }

    @Test
    void broadcastDraftAndPublishIdentitiesRemainSeparateAndPrivateAfterRetry() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            when(context.getUserId()).thenReturn(9300000070L);
            when(context.getUsernameOrDefault(null)).thenReturn("verify-drafter");
            Long id = admin.save(draft());
            var draft = admin.detail(id);
            assertEquals("verify-drafter", draft.getDrafterName());
            assertNull(draft.getSenderName());
            when(context.getUserId()).thenReturn(9300000071L);
            when(context.getUsernameOrDefault("administrator")).thenReturn("verify-publisher");
            admin.publish(new InboxMessageVersionForm(id, draft.getVersion()));
            var pending = messageMapper.selectById(id);
            assertEquals(9300000070L, pending.getCreateUser());
            assertEquals(9300000071L, pending.getSenderUserId());
            var first = messageMapper.claimPending(LocalDateTime.now().minusHours(1), 1).getFirst();
            assertEquals(1, messageMapper.markFailed(id, first.getAttemptCount(), "验证重试"));
            when(context.getUsernameOrDefault("administrator")).thenReturn("verify-retry");
            admin.retry(new InboxMessageVersionForm(id, admin.detail(id).getVersion()));
            assertEquals(1, admin.dispatchPending(1));
            var published = admin.detail(id);
            assertEquals("PUBLISHED", published.getStatus());
            assertEquals("verify-drafter", published.getDrafterName());
            assertEquals("verify-publisher", published.getSenderName());
            var adminForm = new InboxMessageListForm();
            adminForm.setKeyword("公告测试正文");
            adminForm.setFilters("""
                    [{"field":"status","operator":"IN","values":["PUBLISHED"]},
                     {"field":"publishTime","operator":"EQ","value":"%s"},
                     {"field":"drafterName","operator":"EQ","value":"verify-drafter"}]
                    """.formatted(published.getPublishTime().toLocalDate()));
            var page = admin.listPage(adminForm);
            assertEquals(1, page.getTotal());
            assertEquals("verify-publisher", page.getRecords().getFirst().getSenderName());
            assertEquals("verify-drafter", page.getRecords().getFirst().getDrafterName());

            Long recipient = jdbc.queryForObject("SELECT min(id) FROM t_sys_user WHERE enabled", Long.class);
            when(context.getUserId()).thenReturn(recipient);
            var personalForm = new InboxCursorListForm();
            personalForm.setAudienceType("ALL_ENABLED_USERS");
            personalForm.setFilters("""
                    [{"field":"senderName","operator":"EQ","value":"系统公告"}]
                    """);
            var item = inbox.list(personalForm).records().getFirst();
            assertEquals(id, item.getMessageId());
            assertEquals("系统公告", item.getSenderName());
            assertEquals(published.getExpireTime(), item.getExpireTime());
            assertEquals("系统公告", inbox.detail(new InboxReceiptKeyForm(id, item.getReceivedTime())).getSenderName());
            personalForm.setFilters("""
                    [{"field":"senderName","operator":"CONTAINS","value":"verify-publisher"}]
                    """);
            assertTrue(inbox.list(personalForm).records().isEmpty());
        });
    }

    @Test
    void readCommandsDeduplicateReceiptKeysAndRejectExpiredOrForeignMessagesAtomically() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            LocalDateTime received = LocalDateTime.now().minusDays(2).withNano(123456000);
            long userId = 9300000080L;
            when(context.getUserId()).thenReturn(userId);
            insertMessage(9300000081L, "USERS", received, false, userId);
            insertMessage(9300000082L, "USERS", received, false, userId);
            insertMessage(9300000083L, "USERS", received, false, 9300000089L);
            jdbc.update("""
                    UPDATE t_sys_inbox_message SET create_time = ?, publish_time = ?, expire_time = now() - interval '1 day'
                    WHERE id = 9300000082
                    """, received, received);
            jdbc.update("UPDATE t_sys_inbox_recipient SET expire_time = now() - interval '1 day' WHERE message_id = 9300000082");
            var active = receipt(9300000081L, received);
            var expired = receipt(9300000082L, received);
            var foreign = receipt(9300000083L, received);
            assertEquals(1, inbox.list(new InboxCursorListForm()).records().size());
            assertEquals(1, recipientMapper.countUnreadByAudience(userId, received, 100).business());
            assertThrows(BizException.class, () -> inbox.detail(expired));
            var duplicate = new InboxMarkReadForm(List.of(active, active));
            inbox.markRead(duplicate);
            LocalDateTime readTime = inbox.detail(active).getReadTime();
            assertTrue(inbox.detail(active).getReadStatus());
            inbox.markRead(duplicate);
            assertEquals(readTime, inbox.detail(active).getReadTime());
            inbox.markUnread(duplicate);
            assertNull(inbox.detail(active).getReadTime());

            // 夹具直接调用 Service，嵌套事务模拟整批命令失败后回滚，外层继续检查状态。
            var nested = new TransactionTemplate(transaction.getTransactionManager());
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            for (var denied : List.of(expired, foreign)) {
                var mixed = new InboxMarkReadForm(List.of(active, denied));
                assertThrows(BizException.class, () -> nested.executeWithoutResult(batch -> inbox.markRead(mixed)));
                assertFalse(inbox.detail(active).getReadStatus());
            }
            inbox.markAllRead();
            assertTrue(inbox.detail(active).getReadStatus());
            assertEquals(0, jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_inbox_recipient WHERE message_id IN (9300000082, 9300000083) AND read_status
                    """, Integer.class));
        });
    }

    private static InboxMessageSaveForm draft() {
        var form = new InboxMessageSaveForm();
        form.setTitle("全站公告");
        form.setContent("公告测试正文");
        form.setLevel("NORMAL");
        form.setExpireTime(LocalDateTime.now().plusDays(1));
        return form;
    }

    private static InboxReceiptKeyForm receipt(long id, LocalDateTime received) {
        return new InboxReceiptKeyForm(id, received.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS")));
    }

    @Test
    void reclaimedBroadcastRejectsOldWorkerAndRetryClearsError() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long messageId = 9300000051L;
            jdbc.update("""
                    INSERT INTO t_sys_inbox_message (id,scene_key,idempotency_key,title,content,status,create_time,expire_time)
                    VALUES (?, 'admin.broadcast','reclaim','重领测试','正文','PENDING',now(),now()+interval '1 day')
                    """, messageId);
            var service = new InboxMessageTxService(messageMapper, recipientMapper,
                    org.mockito.Mockito.mock(sm.domain.sys.base.user.contract.UserReferenceReader.class),
                    org.mockito.Mockito.mock(sm.system.security.context.CurrentUserContext.class));
            var staleBefore = LocalDateTime.now().minusHours(1);
            var first = messageMapper.claimPending(staleBefore, 1).getFirst();
            jdbc.update("UPDATE t_sys_inbox_message SET claimed_time = now() - interval '2 hours' WHERE id = ?", messageId);
            var second = messageMapper.claimPending(staleBefore, 1).getFirst();
            assertEquals(messageId, second.getId());
            assertEquals(1, first.getAttemptCount());
            assertEquals(2, second.getAttemptCount());

            service.distribute(messageId, first.getAttemptCount());
            service.markFailed(messageId, first.getAttemptCount(), "旧任务");
            assertEquals(0, messageMapper.completePublish(messageId, first.getAttemptCount(), LocalDateTime.now(), 0));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM t_sys_inbox_recipient WHERE message_id = ?", Integer.class, messageId));
            assertEquals("PUBLISHING", messageMapper.selectById(messageId).getStatus());

            service.markFailed(messageId, second.getAttemptCount(), "本次失败");
            var failed = messageMapper.selectById(messageId);
            assertEquals("本次失败", failed.getErrorMessage());
            service.retry(messageId, failed.getVersion());
            var pending = messageMapper.selectById(messageId);
            assertEquals("PENDING", pending.getStatus());
            assertNull(pending.getErrorMessage());
            var third = messageMapper.claimPending(staleBefore, 1).getFirst();
            service.distribute(messageId, third.getAttemptCount());
            var published = messageMapper.selectById(messageId);
            assertEquals("PUBLISHED", published.getStatus());
            assertTrue(published.getRecipientCount() > 0);
            assertEquals(published.getRecipientCount(), jdbc.queryForObject(
                    "SELECT count(*) FROM t_sys_inbox_recipient WHERE message_id = ?", Long.class, messageId));
        });
    }

    @Test
    void builtinPinIsVisibleWithoutApplicationPermissionAndDoesNotCrossUsers() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password,enabled) VALUES (9300000010,'verify-inbox-pin','固定测试','verify-inbox-pin',?,false)",
                    sm.system.helper.Argon2Helper.encode(java.util.UUID.randomUUID().toString()));
            jdbc.update("INSERT INTO t_sys_user_app_pin(id,user_id,builtin_key,seq,create_time) VALUES (9300000011,9300000010,'builtin:inbox',1,now())");
            jdbc.update("INSERT INTO t_sys_user_app_pin(id,user_id,app_id,seq,create_time) VALUES (9300000014,9300000010,31,2,now())");
            // 无组织时仍应恢复消息中心，原有业务应用偏好保留且不在个人范围中展示。
            var personalPins = pinMapper.selectUserPins(9300000010L, null, false);
            assertEquals(1, personalPins.size());
            assertEquals("builtin:inbox", personalPins.getFirst().getNumber());
            var pins = pinMapper.selectUserPins(9300000010L, 9300000000L, false);
            assertEquals(1, pins.size());
            assertEquals("builtin:inbox", pins.getFirst().getNumber());
            assertTrue(pinMapper.selectUserPins(9300000012L, 9300000000L, false).isEmpty());
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
                    "INSERT INTO t_sys_user_app_pin(id,user_id,builtin_key,seq,create_time) VALUES (9300000013,9300000010,'builtin:unknown',2,now())"));
        });
    }

    @Test
    void actualQueryCombinesUnreadCategoryAndMonthWithoutLosingMicroseconds() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            LocalDateTime month = LocalDateTime.now().withDayOfMonth(1).toLocalDate().atStartOfDay();
            insertMessage(9300000021L, "ALL_ENABLED_USERS", month.plusSeconds(1).withNano(123456000), false, 9300000020L);
            insertMessage(9300000022L, "USERS", month.plusSeconds(2), false, 9300000020L);
            insertMessage(9300000023L, "ALL_ENABLED_USERS", month.minusDays(1), false, 9300000020L);
            insertMessage(9300000024L, "ALL_ENABLED_USERS", month.plusSeconds(3), true, 9300000020L);
            insertMessage(9300000025L, "ALL_ENABLED_USERS", month.plusSeconds(4), false, 9300000029L);
            // 分类摘要独立于本月列表，且必须排除已读与其他收件人。
            LocalDateTime lowerBound = month.minusMonths(1);
            var unread = recipientMapper.countUnreadByAudience(9300000020L, lowerBound, 100);
            assertEquals(2, unread.announcements());
            assertEquals(1, unread.business());
            var capped = recipientMapper.countUnreadByAudience(9300000020L, lowerBound, 1);
            assertEquals(1, capped.announcements());
            assertEquals(1, capped.business());
            var form = new InboxCursorListForm();
            form.setUnreadOnly(true);
            form.setAudienceType("ALL_ENABLED_USERS");
            var rows = recipientMapper.selectCursorPage(9300000020L, month, form, 10, new sm.system.query.ListSqlQuery(java.util.List.of(), null, null));
            assertEquals(1, rows.size());
            assertEquals(9300000021L, rows.getFirst().getMessageId());
            assertTrue(rows.getFirst().getReceivedTime().endsWith(".123456"));
            form.setCursorTime(rows.getFirst().getReceivedTime());
            form.setCursorMessageId(rows.getFirst().getMessageId());
            assertTrue(recipientMapper.selectCursorPage(9300000020L, month, form, 10, new sm.system.query.ListSqlQuery(java.util.List.of(), null, null)).isEmpty());
        });
    }

    @Test
    void headerFiltersUseFullContentAndApplyBeforeCursorLimit() {
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            LocalDateTime received = LocalDateTime.now().withNano(123456000);
            insertMessage(9300000041L, "USERS", received, false, 9300000040L);
            insertMessage(9300000042L, "USERS", received.plusSeconds(1), false, 9300000040L);
            insertMessage(9300000043L, "USERS", received, false, 9300000049L);
            jdbc.update("UPDATE t_sys_inbox_message SET title=?, content=?, sender_name=? WHERE id IN (9300000041,9300000043)",
                    "过滤目标", "前".repeat(170) + "正文尾部", "测试发送人");
            var context = org.mockito.Mockito.mock(sm.system.security.context.CurrentUserContext.class);
            org.mockito.Mockito.when(context.getUserId()).thenReturn(9300000040L);
            var service = new InboxService(recipientMapper, org.mockito.Mockito.mock(InboxMessageTxService.class),
                    context, org.mockito.Mockito.mock(sm.domain.sys.base.sysparam.service.SysParamService.class));
            var form = new InboxCursorListForm();
            form.setPageSize(1);
            form.setFilters("""
                    [{"field":"title","type":"string","operator":"EQ","value":"过滤目标"},
                     {"field":"summary","type":"string","operator":"CONTAINS","value":"正文尾部"},
                     {"field":"senderName","type":"string","operator":"STARTS_WITH","value":"测试"},
                     {"field":"receivedTime","type":"date","operator":"EQ","value":"%s"}]
                    """.formatted(received.toLocalDate()));
            var page = service.list(form);
            assertEquals(1, page.records().size());
            assertEquals(9300000041L, page.records().getFirst().getMessageId());
            assertFalse(page.records().getFirst().getSummary().contains("正文尾部"));
            assertFalse(page.hasMore());
            form.setCursorTime(page.nextCursorTime());
            form.setCursorMessageId(page.nextCursorMessageId());
            assertTrue(service.list(form).records().isEmpty());
            form.setCursorTime(null);
            form.setCursorMessageId(null);
            form.setPageSize(20);
            insertMessage(9300000044L, "USERS", received.withDayOfMonth(1).minusDays(1), true, 9300000040L);
            form.setFilters("""
                    [{"field":"readStatus","type":"enum","operator":"IN","values":[true]}]
                    """);
            var readPage = service.list(form);
            assertEquals(1, readPage.records().size());
            assertEquals(9300000044L, readPage.records().getFirst().getMessageId());
            form.setFilters("""
                    [{"field":"readStatus","type":"enum","operator":"IN","values":[false]}]
                    """);
            assertEquals(2, service.list(form).records().size());
            form.setFilters("[{\"field\":\"userId\",\"operator\":\"EQ\",\"value\":9300000049}]");
            assertThrows(sm.system.exception.BizException.class, () -> service.list(form));
        });
    }

    private void insertMessage(long messageId, String audience, LocalDateTime received, boolean read, long userId) {
        jdbc.update("""
                INSERT INTO t_sys_inbox_message(id,scene_key,idempotency_key,title,content,status,audience_type,
                    publish_time,expire_time,create_time)
                VALUES (?,'verify-inbox',?,'验证消息','正文','PUBLISHED',?,now(),now()+interval '1 day',now())
                """, messageId, String.valueOf(messageId), audience);
        jdbc.update("""
                INSERT INTO t_sys_inbox_recipient(message_id,user_id,received_time,read_status,read_time,audience_type,expire_time)
                SELECT id, ?, ?, ?, ?, audience_type, expire_time FROM t_sys_inbox_message WHERE id = ?
                """, userId, received, read, read ? received : null, messageId);
    }
}
