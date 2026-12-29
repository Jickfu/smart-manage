package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.vo.BillObjectVO;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 只供管理员浏览对象声明。业务数据访问不能以结构目录的权限代替原单据权限。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillObjectCatalogService {
    private final BillDesignMapper mapper;
    private final BillObjectDefinitions definitions;
    private final CodeBillCatalog codeBills;

    public List<BillObjectVO> list() {
        return mapper.objects(codeBills.features()).stream().map(item -> {
            var code = codeBills.find(item.objectKey());
            check(code.isPresent() != (item.publishedVersion() != null), "业务对象归属冲突：" + item.objectKey());
            if (code.isPresent()) {
                var descriptor = code.get();
                return new BillObjectVO(item.objectKey(), descriptor.name(), item.domain(), item.domainName(), item.app(), item.appName(),
                        descriptor.version(), descriptor.definitionSource(), descriptor.operations());
            }
            return new BillObjectVO(item.objectKey(), item.publishedName(), item.domain(), item.domainName(), item.app(), item.appName(),
                    item.publishedVersion(), "METADATA", List.of(BillDescriptor.Operation.values()));
        }).toList();
    }

    public BillDescriptor describe(String key) {
        return definitions.describe(key);
    }
}
