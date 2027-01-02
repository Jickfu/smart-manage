package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import sm.domain.sys.base.role.model.vo.UserEffectivePermissionVO;
import sm.domain.sys.base.role.model.vo.UserEffectivePermissionVO.Permission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.billdesign.service.BillReadinessService.ObjectInfo;

/** 核对人员的只读快照，不设置会话、租户或流程执行身份。 */
record ReadinessSubject(long userId, long orgId, String name, boolean active, boolean admin, Map<String, String> grants, Set<Long> permissionIds) {
    static ReadinessSubject from(long id, UserEffectivePermissionVO user) {
        var assignment = user.getAssignments().stream().filter(item -> item.getOrgId().equals(user.getOrgId())).findFirst().orElseThrow();
        return new ReadinessSubject(id, user.getOrgId(), user.getName() + " / " + assignment.getOrgName(),
                user.getEnabled() && assignment.getEnabled() && !assignment.getArchived(), user.getAdministrator(),
                user.getPermissions().stream().collect(Collectors.toMap(Permission::getNumber, Permission::getRoleNames)),
                user.getPermissions().stream().map(Permission::getId).collect(Collectors.toSet()));
    }

    List<String> missing(String key, List<String> actions) {
        var prefix = key.replace('.', ':') + ":";
        return actions.stream().filter(item -> !admin && !grants.containsKey(prefix + item)).toList();
    }

    String sources(String key, List<String> actions) {
        var prefix = key.replace('.', ':') + ":";
        return admin ? "内置管理员" : actions.stream().map(action -> grants.get(prefix + action)).distinct().collect(Collectors.joining("、"));
    }

    static List<String> actions(Scenario scenario) {
        return switch (scenario) {
            case READ -> List.of("listPage", "detail");
            case CREATE, EDIT, COMMAND -> List.of("listPage", "detail", "save");
            case BILL_PRINT -> List.of("listPage", "detail", "print");
            case MANUAL -> List.of("listPage", "detail");
            case SUBMIT, PUSH -> List.of("listPage", "detail", "save", "submit");
            case DELETE -> List.of("listPage", "delete");
            case CONFIG, REPORT, DRILL, HOME, REPORT_PRINT, REPORT_EXPORT -> List.of();
        };
    }

    static List<String> scopes(ObjectInfo info, Scenario scenario) {
        if (info.master()) {
            return List.of();
        }
        return switch (scenario) {
            case READ, BILL_PRINT, MANUAL -> List.of("read");
            case CREATE, EDIT, COMMAND -> List.of("read", "save");
            case SUBMIT, PUSH -> List.of("read", "save", "submit");
            case DELETE -> List.of("read", "delete");
            case CONFIG, REPORT, DRILL, HOME, REPORT_PRINT, REPORT_EXPORT -> List.of();
        };
    }
}
