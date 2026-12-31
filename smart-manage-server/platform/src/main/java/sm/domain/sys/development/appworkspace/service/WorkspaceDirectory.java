package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper.Membership;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceGroupEntity;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceAppVO;
import sm.domain.sys.development.common.DesignApplications;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Component
@RequiredArgsConstructor
class WorkspaceDirectory {
    private final JdbcTemplate jdbc;
    private final WorkspaceGroupMapper groups;

    List<WorkspaceAppVO> catalog() {
        return DesignApplications.list(jdbc).stream()
                .map(item -> new WorkspaceAppVO(item.domain(), item.domainName(), item.app(), item.appName(), item.id(), item.domainId(), item.managed(), item.enabled(), item.launched(), item.version())).toList();
    }

    /** 业务对象键与流程功能路径均以“领域.应用.”标识所属应用。 */
    static String owner(String key) {
        return key.substring(0, key.indexOf('.', key.indexOf('.') + 1));
    }

    long require(String application) {
        return applicationId(application, false);
    }

    private long applicationId(String application, boolean lock) {
        var parts = application == null ? new String[0] : application.split("\\.", -1);
        if (parts.length != 2) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择有效的领域和应用");
        }
        return DesignApplications.require(jdbc, parts[0], parts[1], lock);
    }

    long lock(String application) {
        long appId = applicationId(application, true);
        // 单行版本无法排除两个分组同时互设为上级。按应用串行修改树和归属，锁内重新读取父链与成员关系。
        jdbc.queryForObject("SELECT pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))", Object.class, "workspace-directory:" + appId);
        return appId;
    }

    Map<String, Long> memberships(long appId, String kind) {
        return groups.memberships(appId, kind).stream().collect(Collectors.toMap(Membership::resourceId, Membership::groupId));
    }

    void requireGroup(long appId, Long groupId) {
        if (groupId != null && !groups.exists(new LambdaQueryWrapper<WorkspaceGroupEntity>()
                .eq(WorkspaceGroupEntity::getAppId, appId).eq(WorkspaceGroupEntity::getId, groupId))) {
            throw new BizException(ResultEnum.PARAM_ERROR, "分组不存在或不属于所选应用，请刷新后重试");
        }
    }
}
