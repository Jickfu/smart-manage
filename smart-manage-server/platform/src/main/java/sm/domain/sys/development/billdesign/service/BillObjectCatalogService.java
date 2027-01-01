package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.vo.BillObjectVO;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;
import static sm.domain.sys.development.billdesign.service.BillChecks.requireContext;

/** 只供管理员浏览对象声明。业务数据访问不能以结构目录的权限代替原单据权限。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillObjectCatalogService {
    private final BillDesignMapper mapper;
    private final BillDefinitionCodec codec;
    private final BillObjectDefinitions definitions;
    private final CodeBillCatalog codeBills;

    /** 发布器按解码后的设计判断是否变化。旧版裸定义重新保存、键顺序变化均不产生新版本。 */
    public boolean sameDefinition(String draft, String release) {
        return codec.read(draft).equals(codec.read(release));
    }

    public List<BillObjectVO> list() {
        return mapper.objects(codeBills.features()).stream().map(item -> {
            var code = codeBills.find(item.objectKey());
            check(code.isPresent() != (item.publishedVersion() != null), "业务对象归属冲突：" + item.objectKey());
            if (code.isPresent()) {
                var descriptor = code.get();
                return new BillObjectVO(item.objectKey(), descriptor.name(), item.domain(), item.domainName(), item.app(), item.appName(),
                        descriptor.version(), descriptor.definitionSource(), descriptor.supportsPushReceipt(), descriptor.operations(), descriptor.objectKind(), descriptor.masterData());
            }
            return new BillObjectVO(item.objectKey(), item.publishedName(), item.domain(), item.domainName(), item.app(), item.appName(),
                    item.publishedVersion(), "METADATA", item.masterData() == null, item.masterData() != null ? BillDescriptors.MASTER_OPERATIONS : BillDescriptors.operations(item.workflowEnabled()),
                    item.masterData() != null ? "MASTER_DATA" : "BILL", codec.spec(item.masterData()));
        }).toList();
    }

    /** 返回本环境装配的代码声明，工作台查询还需与当前启用的功能目录核对。 */
    /** 设计时批量读取同应用单据的发布结构，不以运行态列表的显示列替代完整字段目录。 */
    public List<BillDescriptor> publishedBills(String application) {
        return mapper.registeredReleases(application + ".").stream().map(item -> {
            check(item.definition() != null, "单据发布版本不存在：" + item.key());
            return BillDescriptors.published(codec.read(item.definition()), item.version());
        }).filter(item -> item.masterData() == null).toList();
    }

    public List<BillDescriptor> codeDefinitions(String application) {
        return codeBills.inApplication(application);
    }

    public BillDescriptor describe(String key) {
        return definitions.describe(key);
    }

    /** 固化版本依赖时锁住当前发布记录。代码声明在进程内不可变，只需复核归属、可用性和版本。 */
    public BillDescriptor lockDefinition(String key, int version) {
        requireContext(key, version);
        if (codeBills.contains(key)) {
            var descriptor = definitions.describe(key);
            current(descriptor.version() == version);
            return descriptor;
        }
        // 只锁已发布的设计结构。试算取数、生成目标等业务命令仍走运行目录和对象授权。
        var release = mapper.lockDesignRelease(key);
        current(release != null && release.publishedVersion() == version);
        return BillDescriptors.published(codec.read(release.definition()), version);
    }
}
