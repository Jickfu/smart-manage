package sm.domain.sys.development.billprint.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.billprint.model.vo.PrintDesignVO;
import sm.domain.sys.development.common.DesignApplications;
import sm.domain.sys.development.common.DraftConflict;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 模板键和绑定来源不可更换。只有发布时切换默认项，停用、换版和草稿不混用。 */
@Component
@RequiredArgsConstructor
class PrintStore implements PrintDelivery {
    private static final String SELECT = """
        SELECT draft.version,draft.published_version,draft.draft,published.definition
          FROM t_sys_print_template draft LEFT JOIN t_sys_print_version published
            ON published.template_key=draft.template_key AND published.published_version=draft.published_version
        """;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final CurrentUserContext user;
    private final BillObjectGateway bills;
    private final ReportDelivery reports;

    record State(int version, int revision, PrintTemplate draft, PrintTemplate released) {
        PrintDesignVO view() {
            return new PrintDesignVO(draft, version, revision, !draft.equals(released), null);
        }
    }

    static void check(boolean valid, String message) {
        if (!valid) {
            throw new BizException(ResultEnum.PARAM_ERROR, message);
        }
    }

    static void current(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "打印模板、来源版本或内容已变化，请刷新重试");
        }
    }

    void application(String app) {
        var names = app == null ? new String[0] : app.split("\\.", -1);
        check(names.length == 2, "请选择应用");
        DesignApplications.require(jdbc, names[0], names[1], false);
    }

    private State row(ResultSet row, int index) throws SQLException {
        String body = row.getString("definition");
        return new State(row.getInt("version"), row.getInt("published_version"), json.readValue(row.getString("draft"), PrintTemplate.class), body == null ? null : json.readValue(body, PrintTemplate.class));
    }

    List<State> designs(String app) {
        application(app);
        return jdbc.query(SELECT + " WHERE starts_with(draft.template_key,?) ORDER BY draft.template_key", this::row, app + ".");
    }

    PrintDesignVO compare(String app, String key) {
        application(app);
        check(key.startsWith(app + "."), "打印模板不属于当前应用");
        var state = find(key);
        current(state != null);
        return new PrintDesignVO(state.draft(), state.version(), state.revision(), !state.draft().equals(state.released()), state.released());
    }

    /** 只恢复所选模板的草稿。已停用模板的旧来源可能已换版，不能重发、重绑或改写默认项。 */
    PrintDesignVO restore(PrintTemplate model, int version, int publishedVersion) {
        check(DesignApplications.pageKey(model.key()), "请核对打印模板编码");
        var names = model.key().split("\\.");
        DesignApplications.require(jdbc, names[0], names[1], true);
        var state = lock(model.key());
        current(state != null && state.version() == version && state.revision() == publishedVersion && model.equals(state.released()));
        check(!model.equals(state.draft()), "草稿与正式版相同，无需恢复");
        current(jdbc.update("""
                UPDATE t_sys_print_template SET draft=?,version=version+1,update_user=?,update_time=now()
                 WHERE template_key=? AND version=? AND published_version=?
                """, json.writeValueAsString(state.released()), user.getUserId(), model.key(), version, publishedVersion) == 1);
        return new PrintDesignVO(state.released(), version + 1, publishedVersion, false, null);
    }

    List<PrintDesignVO.Choice> choices(String key, int version, String purpose) {
        return jdbc.query(SELECT + " WHERE draft.source_key=? AND draft.purpose=? ORDER BY draft.active_default DESC,draft.template_key", this::row, key, purpose)
                .stream().filter(state -> state.released() != null && state.released().enabled() && state.released().sourceVersion() == version)
                .map(state -> new PrintDesignVO.Choice(state.released().key(), state.released().name(), state.revision(), state.released().preferred())).toList();
    }

    private State find(String key) {
        check(DesignApplications.pageKey(key), "请核对打印模板编码");
        return jdbc.query(SELECT + " WHERE draft.template_key=?", this::row, key).stream().findFirst().orElse(null);
    }

    State lockForSave(PrintTemplate template) {
        check(template != null, "请提供打印模板");
        // 与整包升级遵循相同顺序。先锁来源发布记录，再锁模板并重查版本，避免两个独立发布同时成功却留下失效模板。
        if (template.report()) {
            check(DesignApplications.pageKey(template.sourceKey()), "请选择有效报表");
            reports.lock(Set.of(template.sourceKey()), null);
        } else {
            validateLocal(template);
        }
        return lock(template.key());
    }

    State lockForPublish(String key) {
        var snapshot = find(key);
        current(snapshot != null);
        return lockForSave(snapshot.draft());
    }

    State lock(String key) {
        check(TransactionSynchronizationManager.isActualTransactionActive(), "打印模板保存需要事务");
        check(DesignApplications.pageKey(key), "请核对打印模板编码");
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", row -> {
        }, "print-template:" + key);
        return find(key);
    }

    PrintTemplate runtime(String key, int revision) {
        // 可重复读事务保证来源和模板属于同一快照。避免在发布者取得来源锁后反向持有模板锁，下载时再复核。
        var state = find(key);
        current(state != null && state.released() != null && state.revision() == revision && state.released().enabled());
        return state.released();
    }

    static void validate(PrintTemplate template, BillDescriptor descriptor, Integer reportVersion) {
        check(template != null && DesignApplications.pageKey(template.key()) && DesignApplications.pageKey(template.sourceKey()) &&
                template.key().substring(0, template.key().lastIndexOf('.') + 1).equals(template.sourceKey().substring(0, template.sourceKey().lastIndexOf('.') + 1)), "模板与来源应在同一应用，编码须符合页面编码规范");
        check(template.name() != null && !template.name().isBlank() && template.name().length() <= 60 && template.title() != null && template.title().length() <= 80 &&
                template.footer() != null && template.footer().length() <= 100 && template.watermark() != null && template.watermark().length() <= 40, "请核对模板名称、标题、页脚及水印");
        check(List.of(template.name(), template.title(), template.footer(), template.watermark()).stream().noneMatch(value -> value.chars().anyMatch(Character::isISOControl)), "模板文字不可含控制字符");
        check(("A4".equals(template.paper()) || "A5".equals(template.paper())) && template.margin() >= 6 && template.margin() <= 35 &&
                template.fontSize() >= 8 && template.fontSize() <= 16 && template.rowHeight() >= template.fontSize() + 4 && template.rowHeight() <= 60, "请核对纸张、边距、字号和最小行高");
        check(!template.preferred() || template.enabled(), "停用模板不能设为默认");
        check(template.head() != null && template.columns() != null && template.children() != null, "请指定模板字段");
        PrintGraphics.validate(template);
        check(template.widths().entrySet().stream().allMatch(item -> item.getValue() != null && item.getValue() >= 1 && item.getValue() <= 12
                && (template.columns().contains(item.getKey()) || template.children().contains(item.getKey()))), "请为已选表格列设置 1 至 12 份的宽度");
        if (template.report()) {
            current(Objects.equals(reportVersion, template.sourceVersion()));
            check(template.entryId() == null && template.childId() == null && template.head().isEmpty() && template.columns().isEmpty() && template.children().isEmpty(), "报表使用其发布的输出列");
            return;
        }
        check("BILL".equals(template.purpose()) && descriptor != null && descriptor.objectKey().equals(template.sourceKey()) &&
                descriptor.masterData() == null && "METADATA".equals(descriptor.definitionSource()), "请选择已发布的设计单据");
        current(descriptor.version() == template.sourceVersion());
        checkFields(template.head(), descriptor.fields());
        check(template.entryId() != null || template.childId() == null, "子表必须绑定父分录");
        for (boolean child : List.of(false, true)) {
            var id = child ? template.childId() : template.entryId();
            var selected = child ? template.children() : template.columns();
            if (id == null) {
                check(selected.isEmpty(), "请先绑定对应的表格");
                continue;
            }
            var entry = descriptor.entries().stream().filter(item -> id.equals(item.id())).findFirst().orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "模板分录已失效：" + id));
            check(Objects.equals(entry.parentEntryId(), child ? template.entryId() : null) && !selected.isEmpty(), "请检查模板父子行归属及表格列");
            checkFields(selected, entry.fields());
        }
    }

    private static void checkFields(List<String> selected, List<BillDescriptor.Field> fields) {
        var allowed = fields.stream().map(BillDescriptor.Field::id).toList();
        check(selected.size() <= 16 && selected.stream().distinct().count() == selected.size() && allowed.containsAll(selected), "模板含有重复、失效或跨分录的字段，请核对后保存");
    }

    BillDescriptor validateLocal(PrintTemplate template) {
        check(template != null && DesignApplications.pageKey(template.sourceKey()), "请选择已发布的来源");
        var bill = template.report() ? null : bills.lockDefinition(template.sourceKey(), template.sourceVersion());
        var report = template.report() ? reports.find(template.sourceKey()) : null;
        validate(template, bill, report == null ? null : report.version());
        return bill;
    }

    private void defaultAvailable(PrintTemplate model, boolean lock) {
        if (model.enabled() && model.preferred()) {
            if (lock) {
                jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", row -> {
                }, "print-default:" + model.sourceKey());
            }
            check(jdbc.queryForList("SELECT template_key FROM t_sys_print_template WHERE source_key=? AND purpose=? AND active_default AND template_key<>?", String.class, model.sourceKey(), model.purpose(), model.key()).isEmpty(), "来源已有默认模板，请先发布取消默认的版本");
        }
    }

    PrintDesignVO save(PrintTemplate model, State state, boolean publish) {
        check(TransactionSynchronizationManager.isActualTransactionActive(), "打印模板保存需要事务");
        validateLocal(model);
        int version = state == null ? 1 : state.version() + 1;
        int revision = state == null ? 0 : state.revision();
        boolean preferred = publish ? model.enabled() && model.preferred() : state != null && state.released() != null && state.released().preferred();
        String body = json.writeValueAsString(model);
        long actor = user.getUserId();
        if (publish) {
            defaultAvailable(model, true);
            revision++;
        }
        if (state == null) {
            jdbc.update("INSERT INTO t_sys_print_template(template_key,source_key,purpose,draft,version,published_version,active_default,update_user) VALUES(?,?,?,?,?,?,?,?)",
                    model.key(), model.sourceKey(), model.purpose(), body, version, revision, preferred, actor);
        } else {
            check(state.draft().sourceKey().equals(model.sourceKey()) && state.draft().purpose().equals(model.purpose()), "已保存模板不能更换来源，请新建模板");
            current(jdbc.update("UPDATE t_sys_print_template SET draft=?,version=?,published_version=?,active_default=?,update_user=?,update_time=now() WHERE template_key=? AND version=?",
                    body, version, revision, preferred, actor, model.key(), state.version()) == 1);
        }
        if (publish) {
            jdbc.update("INSERT INTO t_sys_print_version(template_key,published_version,definition,create_user) VALUES(?,?,?,?)", model.key(), revision, body, actor);
        }
        return new PrintDesignVO(model, version, revision, !publish && (state == null || !model.equals(state.released())), null);
    }

    @Override
    public List<String> affected(Set<String> sources) {
        if (sources.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList("""
                SELECT draft.template_key FROM t_sys_print_template draft
                JOIN t_sys_print_version release ON release.template_key=draft.template_key AND release.published_version=draft.published_version
                WHERE draft.source_key=ANY(?) AND release.definition::jsonb->>'enabled'='true'
                ORDER BY draft.template_key
                """, String.class, (Object) sources.toArray(String[]::new));
    }

    @Override
    public Published findPublished(String key, boolean lock) {
        var state = lock ? lock(key) : find(key);
        return state == null || state.released() == null ? null : new Published(state.revision(), state.released(), !state.draft().equals(state.released()));
    }

    @Override
    public List<Published> published() {
        return jdbc.query(SELECT + " WHERE draft.published_version>0 ORDER BY draft.template_key", this::row).stream().filter(state -> state.released() != null).map(state -> new Published(state.revision(), state.released(), !state.released().equals(state.draft()))).toList();
    }

    @Override
    public Plan plan(PrintTemplate template, BillDescriptor bill, Integer reportVersion) {
        check(template != null && (template.report() ? reportVersion != null : bill != null), "方案缺少打印模板绑定的来源");
        var bound = template.bind(template.key(), template.sourceKey(), template.report() ? reportVersion : bill.version());
        validate(bound, bill, reportVersion);
        var existing = find(bound.key());
        check(existing == null || existing.draft().sourceKey().equals(bound.sourceKey()) && existing.draft().purpose().equals(bound.purpose()), "已保存模板不能更换来源或用途：" + bound.key());
        DraftConflict.require(existing == null || existing.draft().equals(existing.released()), existing == null ? 0 : existing.revision(), "打印模板存在现场草稿：" + bound.key());
        defaultAvailable(bound, false);
        int previous = existing == null ? 0 : existing.revision();
        var old = existing == null ? null : existing.released();
        return new Plan(previous, old, previous + (bound.equals(old) ? 0 : 1), bound);
    }

    @Override
    public Plan planDraft(String key, BillDescriptor bill, Integer reportVersion) {
        var state = find(key);
        check(state != null, "打印模板不存在：" + key);
        var model = state.draft();
        check(model.report() ? reportVersion != null : bill != null, "模板依赖的单据或报表未选入计划");
        var bound = model.bind(key, model.sourceKey(), model.report() ? reportVersion : bill.version());
        validate(bound, bill, reportVersion);
        defaultAvailable(bound, false);
        return new Plan(state.revision(), state.released(), state.revision() + (bound.equals(state.released()) ? 0 : 1), bound);
    }

    @Override
    public void publishDraft(Plan plan) {
        var model = plan.definition();
        var state = lock(model.key());
        current(state != null && state.revision() == plan.previousVersion() && Objects.equals(state.released(), plan.previous()) &&
                state.draft().bind(model.key(), model.sourceKey(), model.sourceVersion()).equals(model));
        if (plan.previousVersion() != plan.version()) {
            save(model, state, true);
        }
    }

    @Override
    public void install(Plan plan) {
        var state = lock(plan.definition().key());
        current(state == null ? plan.previousVersion() == 0 : state.revision() == plan.previousVersion() && state.draft().equals(plan.previous()) && state.released().equals(plan.previous()));
        if (plan.version() != plan.previousVersion()) {
            save(plan.definition(), state, true);
        }
    }
}
