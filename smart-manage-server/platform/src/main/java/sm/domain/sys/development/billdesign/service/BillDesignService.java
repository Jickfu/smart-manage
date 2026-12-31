package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.billdesign.model.vo.BillDesignVO;
import sm.domain.sys.development.common.PluginActivity;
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

    public List<BillDesignVO> list() {
        return mapper.summaries().stream().map(item -> assemble(item, false)).toList();
    }

    public BillDesignVO detail(BillDesignForm request) {
        var model = mapper.find(request.objectKey());
        BillChecks.check(model != null, "设计稿不存在");
        return assemble(model, true);
    }

    public BillCatalogVO catalog() {
        return new BillCatalogVO(tx.apps(), plugins.catalog(), plugins.commands.catalog());
    }

    public PluginActivity.Sample recentPlugin(PluginActivity.Host host, String binding) {
        return plugins.activity.recent(host, binding);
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
