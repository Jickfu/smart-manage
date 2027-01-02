package sm.domain.sys.development.billconversion.mapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.development.billconversion.model.entity.BillPushEntity;

@Mapper
public interface BillPushMapper extends BaseMapper<BillPushEntity> {
    @Insert("""
        <script>
        INSERT INTO t_sys_bill_push_field(push_id, field_id) VALUES
        <foreach collection="fields" item="field" separator=",">(#{pushId},#{field})</foreach>
        </script>
        """)
    int protect(long pushId, List<String> fields);

    @Select("""
        SELECT DISTINCT field.field_id FROM t_sys_bill_push relation
        JOIN t_sys_bill_push_field field ON field.push_id=relation.id
        WHERE relation.target_key=#{objectKey} AND relation.target_id=#{id} AND relation.deleted_at IS NULL
        ORDER BY field.field_id
        """)
    List<String> lockedFields(String objectKey, long id);

    @Select("""
        SELECT DISTINCT field.field_id FROM t_sys_bill_push relation
        JOIN t_sys_bill_push_field field ON field.push_id=relation.id
        WHERE relation.target_key=#{objectKey} AND relation.deleted_at IS NULL
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Set<String> frozenFieldIds(String objectKey);

    record FrozenField(long targetId, String fieldId) {
    }

    @Select("""
        SELECT relation.target_id,field.field_id FROM t_sys_bill_push relation
        JOIN t_sys_bill_push_field field ON field.push_id=relation.id
        WHERE relation.target_key=#{objectKey} AND relation.deleted_at IS NULL
          AND relation.target_id = ANY(#{ids,typeHandler=org.apache.ibatis.type.ArrayTypeHandler})
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<FrozenField> frozenFields(String objectKey, Long[] ids);

    @Select("""
        SELECT relation.target_id,amount.target_field AS field_id FROM t_sys_bill_push relation
        JOIN t_sys_bill_push_amount amount ON amount.push_id=relation.id
        WHERE relation.target_key=#{objectKey} AND relation.deleted_at IS NULL
          AND relation.target_id = ANY(#{ids,typeHandler=org.apache.ibatis.type.ArrayTypeHandler})
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<FrozenField> contributionFields(String objectKey, Long[] ids);

    record FieldUse(String fieldId, boolean receiver) {
    }

    @Select("""
        SELECT DISTINCT amount.source_field AS field_id,true AS receiver FROM t_sys_bill_push relation
        JOIN t_sys_bill_push_amount amount ON amount.push_id=relation.id
        WHERE relation.deleted_at IS NULL AND relation.source_key=#{objectKey}
        UNION ALL
        SELECT DISTINCT amount.target_field AS field_id,false AS receiver FROM t_sys_bill_push relation
        JOIN t_sys_bill_push_amount amount ON amount.push_id=relation.id
        WHERE relation.deleted_at IS NULL AND relation.target_key=#{objectKey}
        """)
    List<FieldUse> activeFields(String objectKey);

    record Release(long ruleId, int publishedVersion, String number, String name, String definition) {
    }

    record Row(long pushId, String sourceEntry, long sourceRowId, String targetEntry, long targetRowId, boolean deleted,
            String sourceQuantityField, String targetQuantityField, BigDecimal originalQuantity, BigDecimal quantity) {
    }

    record Usage(long ruleId, String sourceEntry, long sourceRowId, String targetEntry, String sourceQuantityField, String targetQuantityField, BigDecimal quantity) {
    }

    record QuantityField(String entryId, String fieldId, boolean target) {
    }

    record QuantityChange(String targetEntry, long targetRowId, BigDecimal quantity) {
    }

    record Contribution(String sourceField, String targetField, BigDecimal contribution) {
    }

    @Select("""
        <script>
        SELECT release.rule_id,release.published_version,rule.number,release.name,release.definition
        FROM t_sys_bill_conversion rule
        JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
        WHERE rule.source_key IN
        <foreach collection="sourceKeys" item="source" open="(" separator="," close=")">#{source}</foreach>
        ORDER BY rule.number
        </script>
        """)
    List<Release> candidates(@Param("sourceKeys") Set<String> sourceKeys);

    @Select("""
        <script>
        SELECT release.rule_id,release.published_version,rule.number,release.name,release.definition
        FROM (
            SELECT id,published_version,number FROM t_sys_bill_conversion WHERE target_key=#{targetKey}
            <if test="ruleId != null">AND id=#{ruleId} AND published_version=#{version} FOR SHARE</if>
        ) rule
        JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
        ORDER BY rule.number
        </script>
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Release> drawCandidates(String targetKey, Long ruleId, Integer version);

    @Select("""
        SELECT release.rule_id,release.published_version,rule.number,release.name,release.definition
        FROM (
            SELECT id,published_version,number FROM t_sys_bill_conversion
            WHERE id=#{ruleId} AND source_key=#{sourceKey} AND published_version=#{version} FOR SHARE
        ) rule
        JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id AND release.published_version=rule.published_version
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Release published(long ruleId, int version, String sourceKey);

    @Select("""
        SELECT release.rule_id,release.published_version,rule.number,release.name,release.definition
        FROM t_sys_bill_conversion rule
        JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id
        WHERE rule.number=#{number} AND rule.source_key=#{objectKey} AND release.published_version=#{version}
        """)
    Release serviceRelease(String objectKey, String number, int version);

    @Select("""
        SELECT release.rule_id,release.published_version,rule.number,release.name,release.definition
        FROM t_sys_bill_conversion rule
        JOIN t_sys_bill_conversion_release release ON release.rule_id=rule.id
        JOIN (
            SELECT DISTINCT rule_id,published_version FROM t_sys_bill_push
            WHERE id = ANY(#{ids,typeHandler=org.apache.ibatis.type.ArrayTypeHandler})
        ) used ON used.rule_id=release.rule_id AND used.published_version=release.published_version
        """)
    List<Release> history(@Param("ids") Long[] ids);

    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(#{scope}, 0))")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int serialize(String scope);

    @Select("""
        SELECT * FROM t_sys_bill_push WHERE org_id=#{orgId} AND source_key=#{objectKey}
          AND source_id=#{id} AND workflow_instance_id=#{instanceId} AND rule_id=#{ruleId}
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    BillPushEntity workflow(long orgId, String objectKey, long id, long instanceId, long ruleId);

    @Select("SELECT * FROM t_sys_bill_push WHERE org_id=#{orgId} AND create_user=#{userId} AND request_id=#{requestId}")
    BillPushEntity request(long orgId, long userId, String requestId);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM t_sys_bill_push
         WHERE org_id=#{orgId} AND source_key=#{objectKey} AND source_id=#{id} AND rule_id=#{ruleId} AND deleted_at IS NULL)
        """)
    boolean active(long orgId, String objectKey, long id, long ruleId);

    @Select("""
        SELECT * FROM t_sys_bill_push WHERE org_id=#{orgId} AND
        ((source_key=#{objectKey} AND source_id=#{id}) OR (target_key=#{objectKey} AND target_id=#{id}))
        ORDER BY create_time DESC,id DESC
        """)
    List<BillPushEntity> relations(long orgId, String objectKey, long id);

    @Select("SELECT * FROM t_sys_bill_push WHERE org_id=#{orgId} AND target_key=#{objectKey} AND target_id=#{id} AND deleted_at IS NULL ORDER BY source_key,source_id,rule_id,id FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<BillPushEntity> lockIncoming(long orgId, String objectKey, long id);

    @Select("SELECT EXISTS(SELECT 1 FROM t_sys_bill_push WHERE org_id=#{orgId} AND source_key=#{objectKey} AND source_id=#{id} AND deleted_at IS NULL)")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    boolean hasDownstream(long orgId, String objectKey, long id);

    // 校验源单时查全部规则，下推时只查当前规则。未计量的历史行也参与绑定冲突和源行保护。
    @Select("""
        <script>
        SELECT head.rule_id,link.source_entry,link.source_row_id,link.target_entry,
               link.source_quantity_field,link.target_quantity_field,sum(link.quantity) AS quantity
        FROM t_sys_bill_push head JOIN t_sys_bill_push_row link ON head.id=link.push_id
        WHERE head.org_id=#{orgId} AND head.source_key=#{objectKey} AND head.source_id=#{id}
          AND head.deleted_at IS NULL AND link.deleted_at IS NULL
          <if test="ruleId != null">AND head.rule_id=#{ruleId}</if>
        GROUP BY head.rule_id,link.source_entry,link.source_row_id,link.target_entry,link.source_quantity_field,link.target_quantity_field
        </script>
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Usage> usages(long orgId, String objectKey, long id, Long ruleId);

    @Select("""
        SELECT DISTINCT link.source_entry AS entry_id, link.source_quantity_field AS field_id, false AS target
        FROM t_sys_bill_push head JOIN t_sys_bill_push_row link ON head.id=link.push_id
        WHERE head.source_key=#{objectKey} AND head.deleted_at IS NULL AND link.deleted_at IS NULL AND link.quantity IS NOT NULL
        UNION ALL
        SELECT DISTINCT link.target_entry AS entry_id, link.target_quantity_field AS field_id, true AS target
        FROM t_sys_bill_push head JOIN t_sys_bill_push_row link ON head.id=link.push_id
        WHERE head.target_key=#{objectKey} AND head.deleted_at IS NULL AND link.deleted_at IS NULL AND link.quantity IS NOT NULL
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<QuantityField> activeQuantityFields(String objectKey);

    @Select("""
        SELECT push_id,source_entry,source_row_id,target_entry,target_row_id,deleted_at IS NOT NULL AS deleted,
               source_quantity_field,target_quantity_field,original_quantity,quantity
        FROM t_sys_bill_push_row WHERE push_id = ANY(#{ids,typeHandler=org.apache.ibatis.type.ArrayTypeHandler})
        ORDER BY push_id,target_entry,target_row_id
        """)
    List<Row> rows(@Param("ids") Long... ids);

    @Insert("""
        <script>
        INSERT INTO t_sys_bill_push_row(push_id,source_entry,source_row_id,target_entry,target_row_id,
              source_quantity_field,target_quantity_field,original_quantity,quantity) VALUES
        <foreach collection="rows" item="item" separator=",">
          (#{item.pushId},#{item.sourceEntry},#{item.sourceRowId},#{item.targetEntry},#{item.targetRowId},
           #{item.sourceQuantityField},#{item.targetQuantityField},#{item.originalQuantity},#{item.quantity})
        </foreach>
        </script>
        """)
    int connect(List<Row> rows);

    @Update("""
        <script>
        UPDATE t_sys_bill_push_row AS link SET quantity=changed.quantity
        FROM (VALUES
          <foreach collection="changes" item="item" separator=",">
             (#{item.targetEntry},#{item.targetRowId},#{item.quantity})
          </foreach>
        ) AS changed(entry_id, row_id, quantity)
        WHERE link.push_id=#{pushId} AND link.target_entry=changed.entry_id AND link.target_row_id=changed.row_id
          AND link.deleted_at IS NULL AND link.quantity IS NOT NULL
        </script>
        """)
    int changeQuantities(long pushId, List<QuantityChange> changes);

    @Update("""
        <script>
        UPDATE t_sys_bill_push_row SET deleted_at=LOCALTIMESTAMP WHERE push_id=#{pushId} AND deleted_at IS NULL
        AND target_row_id IN <foreach collection="removed" item="id" open="(" separator="," close=")">#{id}</foreach>
        </script>
        """)
    int detach(long pushId, List<Long> removed);

    @Update("""
        UPDATE t_sys_bill_push SET deleted_at=LOCALTIMESTAMP, deleted_by=#{userId}, version=version+1
        WHERE id=#{id} AND version=#{version} AND deleted_at IS NULL
        """)
    int markDeleted(long id, int version, long userId);

    @Select("SELECT source_field,target_field,contribution FROM t_sys_bill_push_amount WHERE push_id=#{pushId} ORDER BY source_field")
    List<Contribution> amounts(long pushId);

    @Insert("INSERT INTO t_sys_bill_push_amount(push_id,source_field,target_field,contribution) VALUES(#{pushId},#{sourceField},#{targetField},#{amount})")
    int contribute(long pushId, String sourceField, String targetField, BigDecimal amount);

    @Update("""
        UPDATE t_sys_bill_push_amount SET contribution=#{amount}
        WHERE push_id=#{pushId} AND source_field=#{previous.sourceField} AND contribution=#{previous.contribution}
        """)
    int adjust(long pushId, Contribution previous, BigDecimal amount);

    record Batch(long id, String fingerprint) {
    }

    record ResultGroup(long id, String targetKey, long targetId) {
    }

    record Allocation(long allocationId, long pushId, long ruleId, String sourceKey, long sourceId, String sourceEntry, long sourceRowId,
            String targetKey, long targetId, String targetEntry, long targetRowId, String sourceQuantityField, String targetQuantityField,
            BigDecimal original, BigDecimal quantity, boolean billDeleted, boolean rowDeleted) {
    }

    @Select("SELECT id,fingerprint FROM t_sys_bill_push_request WHERE org_id=#{orgId} AND create_user=#{userId} AND request_id=#{requestId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Batch batch(long orgId, long userId, String requestId);

    @Insert("INSERT INTO t_sys_bill_push_request (id,org_id,create_user,request_id,fingerprint) VALUES(#{id},#{orgId},#{userId},#{requestId},#{fingerprint})")
    int insertRequest(long id, long orgId, long userId, String requestId, String fingerprint);

    @Insert("""
        INSERT INTO t_sys_bill_push_group(id,parent_id,sort,target_key,target_id,target_version,appended)
        VALUES (#{id},#{parent},#{sort},#{key},#{target},#{version},#{appended})
        """)
    int insertGroup(long id, long parent, int sort, String key, long target, int version, boolean appended);

    @Select("SELECT id,target_key,target_id FROM t_sys_bill_push_group WHERE parent_id=#{parent} ORDER BY sort")
    List<ResultGroup> resultGroups(long parent);

    @Select("""
        <script>
        SELECT b.allocation_id,a.id AS push_id,a.rule_id,a.source_key,a.source_id,b.source_entry,b.source_row_id,
               a.target_key,a.target_id,b.target_entry,b.target_row_id,b.source_quantity_field,b.target_quantity_field,
               b.original_quantity AS original,b.quantity,a.deleted_at IS NOT NULL AS bill_deleted,b.deleted_at IS NOT NULL AS row_deleted
          FROM t_sys_bill_push a JOIN t_sys_bill_push_row b ON a.id=b.push_id
         WHERE a.org_id=#{orgId}
         <choose>
          <when test="targetId != null">
            AND a.target_key=#{key} AND a.target_id=#{targetId} AND a.deleted_at IS NULL AND b.deleted_at IS NULL
          </when>
          <otherwise>
            AND a.source_key=#{key} AND a.rule_id=#{ruleId} AND b.source_entry=#{entry}
            AND a.source_id=ANY(#{sources,typeHandler=org.apache.ibatis.type.ArrayTypeHandler})
          </otherwise>
         </choose>
         ORDER BY a.source_key,a.source_id,a.rule_id,a.id,b.allocation_id
        <if test="targetId == null">LIMIT 5001</if>
        </script>
        """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Allocation> allocations(long orgId, String key, Long targetId, Long ruleId, String entry, Long[] sources);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM t_sys_bill_push head
          JOIN t_sys_bill_push_amount amount ON head.id=amount.push_id
         WHERE head.org_id=#{orgId} AND head.target_key=#{key} AND head.target_id=#{id}
           AND head.deleted_at IS NULL)
        """)
    boolean hasContributions(long orgId, String key, long id);

    @Select("""
        SELECT head.id FROM t_sys_bill_push head
        JOIN t_sys_bill_push_group grouped ON grouped.id=head.batch_group_id
        WHERE grouped.parent_id=#{parent} ORDER BY head.id
        """)
    List<Long> requestLinks(long parent);
}
