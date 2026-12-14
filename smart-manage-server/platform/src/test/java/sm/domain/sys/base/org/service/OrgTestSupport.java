package sm.domain.sys.base.org.service;

import org.mapstruct.factory.Mappers;

import sm.domain.sys.base.org.converter.OrgConverter;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.user.contract.UserAssignmentReader;

/** 用实际 Mapper 组装组织写命令，跨模块并发测试由调用方的 TransactionTemplate 控制提交时机。 */
public final class OrgTestSupport {
    private OrgTestSupport() {
    }

    public static OrgService commands(OrgMapper mapper, UserAssignmentReader assignments) {
        return new OrgService(mapper, new OrgTxService(mapper, assignments),
                Mappers.getMapper(OrgConverter.class), new OrgReferenceService(mapper));
    }
}
