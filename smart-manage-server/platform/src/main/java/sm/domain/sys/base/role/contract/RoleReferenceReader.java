package sm.domain.sys.base.role.contract;

import java.util.Map;
import java.util.Set;

/** 角色跨环境引用只读契约。按唯一业务编码核对目标候选，不读取或授予权限、任职和成员关系。 */
public interface RoleReferenceReader {
    Map<Long, String> numbersByIds(Set<Long> ids);

    Set<String> findNumbers(Set<String> numbers);

    /** 仅供目标环境回显同编码建议和已选角色，不包含成员。 */
    record Role(Long id, String number, String name) {
    }

    Map<Long, Role> references(Set<Long> ids, Set<String> numbers);
}
