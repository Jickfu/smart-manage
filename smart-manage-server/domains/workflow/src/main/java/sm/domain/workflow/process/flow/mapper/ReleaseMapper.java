package sm.domain.workflow.process.flow.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;

@Mapper
public interface ReleaseMapper extends BaseMapper<ReleaseEntity> {
    record Dependencies(Long bindingId, String name, String code, int version, String business, String services) {
    }

    // 目录和影响分析只取已冻结服务的编码。脚本正文、人员及布局不随目录加载，逐版完整校验留给所选流程。
    String DEPENDENCIES = """
        release.code,release.published_version AS version,release.business_type AS business,
        CASE WHEN release.model LIKE '%"serviceRevision"%' AND release.model IS JSON OBJECT
             THEN jsonb_path_query_array(release.model::jsonb, '$.nodes[*] ? (exists (@.serviceRevision)).service')::text
             ELSE '[]' END AS services
        """;

    @Select("""
        <script>
        SELECT NULL::bigint AS binding_id,release.name,
        """ + DEPENDENCIES + """
        FROM t_workflow_release release
        WHERE release.business_type IN
        <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
        ORDER BY release.code,release.published_version DESC
        </script>
        """)
    List<Dependencies> catalog(@Param("keys") Set<String> keys);
}
