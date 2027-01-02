package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.vo.BillPublicationVO;
import sm.domain.sys.development.common.PublicationLimits;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 设计修订锁保护草稿声明。发布时把本次使用的声明移入版本记录，后续保存不再沿用。 */
@Component
@RequiredArgsConstructor
class BillEvolutionStore {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final BillDefinitionCodec codec;
    private final CurrentUserContext user;

    List<Fill> visibleDraft(Long design) {
        var fills = draft(design);
        return fills.isEmpty() || StpUtil.hasPermission(BillDesignPermission.BACKFILL) ? fills : List.of();
    }

    List<Fill> draft(Long design) {
        if (design == null) {
            return List.of();
        }
        return jdbc.query("SELECT fills FROM t_sys_bill_evolution WHERE design_id=? AND published_version=0",
                (row, index) -> read(row.getString(1)), design).stream().findFirst().orElse(List.of());
    }

    private List<Fill> read(String text) {
        return text == null ? List.of() : List.of(json.readValue(text, Fill[].class));
    }

    void save(BillDesignEntity entity, List<Fill> fills) {
        if (fills == null) {
            return;
        }
        var normalized = BillEvolution.normalize(fills);
        if (normalized.equals(draft(entity.getId()))) {
            return;
        }
        StpUtil.checkPermission(BillDesignPermission.BACKFILL);
        clear(entity.getId());
        write(entity.getId(), 0, normalized);
    }

    void release(BillDesignEntity entity, List<Fill> fills) {
        clear(entity.getId());
        write(entity.getId(), entity.getPublishedVersion(), fills);
    }

    private void clear(Long design) {
        jdbc.update("DELETE FROM t_sys_bill_evolution WHERE design_id=? AND published_version=0", design);
    }

    private void write(Long design, int version, List<Fill> fills) {
        if (!fills.isEmpty()) {
            String text = json.writeValueAsString(fills);
            check(text.length() <= 65536, "回填声明超过容量，请分步处理");
            jdbc.update("INSERT INTO t_sys_bill_evolution(design_id,published_version,fills) VALUES(?,?,?)", design, version, text);
        }
    }

    void visitHistory(Set<String> keys, BiConsumer<String, BillDelivery.Revision> visitor) {
        jdbc.query("""
            SELECT design.object_key,release.published_version,release.definition,evolution.fills
            FROM t_sys_bill_design design JOIN t_sys_bill_release release ON release.design_id=design.id
            LEFT JOIN t_sys_bill_evolution evolution ON evolution.design_id=design.id AND evolution.published_version=release.published_version
            WHERE design.object_key=ANY(?) ORDER BY design.object_key,release.published_version
            """, statement -> {
            statement.setObject(1, keys.toArray(String[]::new));
            // 组包已持有全部成员的发布锁。单版正文可达百万字符，按游标分批，避免每个成员保留整段历史正文。
            statement.setFetchSize(8);
        }, row -> {
            var definition = BillDeliveryDefinition.write(codec.read(row.getString(3)));
            visitor.accept(row.getString(1), new BillDelivery.Revision(row.getInt(2), definition, read(row.getString(4))));
        });
    }

    private UUID id(BillDesignForm form) {
        check(form.requestId() != null && form.requestId().matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"), "请提供有效的发布请求号");
        return UUID.fromString(form.requestId());
    }

    BillPublicationVO receipt(BillDesignForm form, boolean replay) {
        UUID request = id(form);
        if (replay) {
            check(form.version() != null && form.fingerprint() != null && form.fingerprint().matches("[0-9a-f]{64}"), "请先完成发布预检");
            PublicationLimits.limitLockWait(jdbc);
            jdbc.queryForObject("SELECT pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?,1))", Object.class, request.toString());
        }
        return jdbc.query("SELECT receipt,draft_version,fingerprint,object_key,actor_id FROM t_sys_bill_publication WHERE request_id=?",
                (row, index) -> {
                    check(Objects.equals(row.getString(4), form.objectKey()) && row.getLong(5) == user.getUserId(), "发布请求与当前对象不符");
                    check(!replay || row.getInt(2) == form.version() && row.getString(3).equals(form.fingerprint()), "发布请求号已用于其他预检");
                    return json.readValue(row.getString(1), BillPublicationVO.class);
                }, request).stream().findFirst().orElse(null);
    }

    List<BillPublicationVO> receipts(String key) {
        return jdbc.query("SELECT receipt FROM t_sys_bill_publication WHERE object_key=? AND actor_id=? ORDER BY create_time DESC LIMIT 30",
                (row, index) -> json.readValue(row.getString(1), BillPublicationVO.class), key, user.getUserId());
    }

    void record(BillDesignForm form, int previous, int published, String status, String message, BillEvolution evolution) {
        var receipt = new BillPublicationVO(form.objectKey(), form.requestId(), previous, published, status, message, evolution == null ? null : evolution.redacted());
        jdbc.update("""
            INSERT INTO t_sys_bill_publication(request_id,object_key,actor_id,draft_version,fingerprint,receipt)
            VALUES(?,?,?,?,?,?)
            """, id(form), form.objectKey(), user.getUserId(), form.version(), form.fingerprint(), json.writeValueAsString(receipt));
    }
}
