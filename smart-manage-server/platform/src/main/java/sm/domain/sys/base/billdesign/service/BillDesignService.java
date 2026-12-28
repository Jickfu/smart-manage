package sm.domain.sys.base.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.billdesign.contract.BillDescriptor;
import sm.domain.sys.base.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.base.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.base.billdesign.model.form.BillDesignForm;
import sm.domain.sys.base.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.base.billdesign.model.vo.BillDesignVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillDesignService {
    private final BillDesignMapper mapper;
    private final BillDefinitionCodec codec;
    private final BillDesignTxService tx;
    private final BillPlugins plugins;
    private final CodeBillCatalog codeBills;

    /** 查询两种来源时只返回公开结构。设计中的改动在发布前不会进入这个目录。 */
    public BillDescriptor describe(BillDesignForm request) {
        String key = request.objectKey();
        BillChecks.check(key != null && !key.isBlank(), "请选择业务单据");
        var code = codeBills.find(key);
        var release = mapper.published(key);
        BillChecks.check(code.isEmpty() || release == null, "存在重复的代码定义和已发布单据");
        if (code.isPresent()) {
            return code.get();
        }
        BillChecks.check(release != null, "未找到单据定义");
        var model = codec.read(release.definition());
        var fields = model.entities().getFirst().fields().stream()
                .map(field -> new BillDescriptor.Field(field.id(), field.key(), field.name(), field.type(), "BASIC".equals(field.type()) ? field.category() : null)).toList();
        return new BillDescriptor(key, model.name(), release.publishedVersion(), "METADATA", fields);
    }

    public List<BillDesignVO> list() {
        return mapper.summaries().stream().map(item -> assemble(item, false)).toList();
    }

    public BillDesignVO detail(BillDesignForm request) {
        var model = mapper.find(request.objectKey());
        BillChecks.check(model != null, "设计稿不存在");
        return assemble(model, true);
    }

    public BillCatalogVO catalog() {
        return new BillCatalogVO(tx.apps(), plugins.catalog());
    }

    @BizLog(value = "保存单据设计", recordRequest = false, recordResponse = false)
    public BillDesignVO save(BillDesignForm request) {
        return assemble(tx.save(request), true);
    }

    public List<String> plan(BillDesignForm request) {
        return tx.plan(request);
    }

    @BizLog(value = "发布单据设计", recordResponse = false)
    public BillDesignVO publish(BillDesignForm request) {
        return assemble(tx.publish(request), true);
    }

    private BillDesignVO assemble(BillDesignEntity item, boolean detail) {
        BillDefinitionForm installed = null;
        if (detail && item.getPublishedVersion() > 0) {
            var release = mapper.release(item.getId(), item.getPublishedVersion());
            BillChecks.check(release != null, "已发布定义不存在，请核对发布记录");
            installed = codec.read(release);
        }
        return new BillDesignVO(item.getObjectKey(), item.getName(), item.getVersion(), item.getPublishedVersion(), detail ? codec.read(item.getDraft()) : null, installed);
    }
}
