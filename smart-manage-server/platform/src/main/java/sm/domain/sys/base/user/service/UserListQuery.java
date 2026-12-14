package sm.domain.sys.base.user.service;

import java.util.List;
import java.util.Map;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.model.form.UserListForm;
import sm.system.query.ListQueryUtil;
import sm.system.query.ListSqlQuery;

/** 列表和导出共用用户筛选条件。导出仍需组装全部任职，保证模板可回导。 */
record UserListQuery(String keyword, List<Long> orgIds, boolean unassigned, ListSqlQuery conditions) {
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.of(
            "name", ListSqlQuery.string("a.name", true),
            "number", ListSqlQuery.string("a.number", true),
            "username", ListSqlQuery.string("a.username", true),
            "enabled", ListSqlQuery.bool("a.enabled", true));

    static UserListQuery from(UserListForm form, OrgReferenceReader organizations) {
        boolean unassigned = Boolean.TRUE.equals(form.getUnassigned());
        List<Long> orgIds = unassigned || form.getOrgId() == null
                ? null
                : organizations.requireScopeIds(form.getOrgId(), Boolean.TRUE.equals(form.getIncludeDescendants()));
        String keyword = form.getKeyword() == null ? null : ListQueryUtil.escapeLike(form.getKeyword().trim());
        return new UserListQuery(keyword, orgIds, unassigned, ListSqlQuery.of(form, LIST_FIELDS));
    }
}
