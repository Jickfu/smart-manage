package sm.domain.sys.development.report.service;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.common.DesignApplications;
import sm.domain.sys.development.common.PublishedPages;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.vo.HomeDesignVO;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.report.service.ReportChecks.application;
import static sm.domain.sys.development.report.service.ReportChecks.check;
import static sm.domain.sys.development.report.service.ReportChecks.current;
import static sm.domain.sys.development.report.service.ReportChecks.parts;

/** 单个报表或首页的持久化入口。方案和本地发布复用同一组校验、功能登记与不可变版本写入。 */
@Component
@RequiredArgsConstructor
class ReportWriter {
    private final JdbcTemplate jdbc;
    private final ReportStore store;
    private final ReportLines lines;
    private final sm.domain.sys.development.billdesign.contract.BillProjection projection;
    private final BillObjectGateway bills;
    private final JsonMapper json;
    private final CurrentUserContext user;

    static void transaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("报表发布需要可写事务");
        }
    }

    void lockHome(String application) {
        transaction();
        parts(application);
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", row -> {
        }, "app-home:" + application);
    }

    void lock(String key) {
        transaction();
        application(key);
        PublishedPages.reserve(jdbc, key);
    }

    /** 批量升级不能持有部分排他锁再等待正在查看首页的事务释放其余报表。 */
    void lockDelivery(Set<String> keys, String home) {
        transaction();
        try {
            if (home != null) {
                lockHome(home);
                jdbc.queryForList("SELECT application FROM t_sys_app_home WHERE application=? FOR UPDATE NOWAIT", String.class, home);
            }
            for (String key : keys.stream().sorted().toList()) {
                lock(key);
                jdbc.queryForList("SELECT id FROM t_sys_report WHERE report_key=? FOR UPDATE NOWAIT", Long.class, key);
            }
        } catch (CannotAcquireLockException conflict) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "报表或首页正在使用，请稍后重试", conflict);
        }
    }

    long appId(String app, boolean lock) {
        var names = parts(app);
        return DesignApplications.require(jdbc, names[0], names[1], lock);
    }

    /** 单独保存与批量发布共用真实来源校验。协同换版时草稿仍可能记录上一版来源。 */
    ReportDefinition resolve(ReportDefinition model, int sourceVersion, ReportStore.State state) {
        var source = bills.lockDefinition(model.objectKey(), sourceVersion);
        var definition = ReportChecks.bind(model, source);
        if (definition.lines() != null) {
            check(projection.supports(source), "单据提供方未开放批量投影");
            lines.binding(definition);
        }
        catalog(definition, state, null, true);
        return definition;
    }

    void catalog(ReportDefinition definition, ReportStore.State state, String creating, boolean lock) {
        String key = definition.reportKey();
        String app = application(key);
        check(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT FROM t_sys_bill_design WHERE object_key=?)", Boolean.class, key)), "报表编码已被单据占用：" + key);
        if (app.equals(creating)) {
            check(state == null, "待创建应用已存在同名报表");
            PublishedPages.checkPendingApplication(jdbc, key, app);
            PublishedPages.checkNew(jdbc, key, null);
        } else {
            long appId = appId(app, lock);
            if (state == null || state.featureId() == null) {
                PublishedPages.checkNew(jdbc, key, appId);
            } else {
                PublishedPages.verifyReport(jdbc, key, appId, state.featureId());
            }
        }
    }

    ReportDesignVO save(ReportDefinition model, ReportStore.State state, boolean publish) {
        transaction();
        String key = model.reportKey();
        String encoded = json.writeValueAsString(model);
        long actor = user.getUserId();
        long id = state == null ? IdWorker.getId() : state.id();
        int version = state == null ? 1 : state.version() + 1;
        int revision = state == null ? 0 : state.publishedVersion();
        Long featureId = state == null ? null : state.featureId();
        if (publish) {
            revision++;
            featureId = PublishedPages.registerReport(jdbc, key, model.name(), appId(application(key), true), featureId,
                    state == null || state.released() == null ? null : state.released().name(), actor);
        }
        if (state == null) {
            jdbc.update("""
                INSERT INTO t_sys_report(id,report_key,name,source_key,source_version,draft,feature_id,version,published_version,create_user,update_user)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, id, key, model.name(), model.objectKey(), model.sourceVersion(), encoded, featureId, version, revision, actor, actor);
        } else {
            current(jdbc.update("""
                UPDATE t_sys_report SET name=?,source_key=?,source_version=?,draft=?,feature_id=?,version=?,published_version=?,update_time=now(),update_user=?
                 WHERE id=? AND report_key=? AND version=?
                """, model.name(), model.objectKey(), model.sourceVersion(), encoded, featureId, version, revision, actor, id, key, state.version()) == 1);
        }
        if (publish) {
            jdbc.update("""
                INSERT INTO t_sys_report_version(report_id,published_version,name,source_key,source_version,definition,create_user)
                VALUES (?,?,?,?,?,?,?)
                """, id, revision, model.name(), model.objectKey(), model.sourceVersion(), encoded, actor);
        }
        return new ReportDesignVO(id, version, revision, !publish && (state == null || !model.equals(state.released())), model, null);
    }

    Map<String, ReportDefinition> reports(String application) {
        return store.applicationReports(application, true).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().definition()));
    }

    HomeDesignVO saveHome(String app, HomeLayout model, ReportStore.Home state, boolean publish) {
        transaction();
        appId(app, true);
        String encoded = json.writeValueAsString(model);
        long actor = user.getUserId();
        int version = state.version() + 1;
        int revision = state.publishedVersion() + (publish ? 1 : 0);
        if (state.version() == 0) {
            jdbc.update("INSERT INTO t_sys_app_home(application,draft,version,published_version,create_user,update_user) VALUES (?,?,?,?,?,?)", app, encoded, version, revision, actor, actor);
        } else {
            current(jdbc.update("""
                UPDATE t_sys_app_home SET draft=?,version=?,published_version=?,update_user=?,update_time=now()
                 WHERE application=? AND version=?
                """, encoded, version, revision, actor, app, state.version()) == 1);
        }
        if (publish) {
            jdbc.update("INSERT INTO t_sys_app_home_version(application,published_version,definition,create_user) VALUES (?,?,?,?)", app, revision, encoded, actor);
        }
        return new HomeDesignVO(version, revision, !publish && !model.equals(state.released()), model, null);
    }
}
