package sm.domain.sys.base.sysparam.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.common.model.vo.ReferenceVO;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.org.contract.OrgImpactContributor;
import sm.domain.sys.base.org.contract.OrgReferenceCount;
import sm.domain.sys.base.sysparam.contract.SystemParameterReader;
import sm.domain.sys.base.sysparam.mapper.SysParamMapper;
import sm.domain.sys.base.sysparam.model.BuiltinIntegerParameter;
import sm.domain.sys.base.sysparam.model.RegistrationPolicy;
import sm.domain.sys.base.sysparam.model.entity.SysParamEntity;
import sm.domain.sys.base.sysparam.model.form.SysParamListForm;
import sm.domain.sys.base.sysparam.model.form.SysParamSaveForm;
import sm.domain.sys.base.sysparam.model.vo.SysParamCreateNewDataVO;
import sm.domain.sys.base.sysparam.model.vo.SysParamDetailVO;
import sm.domain.sys.base.sysparam.model.vo.SysParamFeatureVO;
import sm.domain.sys.base.sysparam.model.vo.SysParamVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/**
 * 系统参数服务
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class SysParamService implements SystemParameterReader, OrgImpactContributor {
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.of(
            "number", ListSqlQuery.string("a.number", true),
            "name", ListSqlQuery.string("a.name", true),
            "featureName", ListSqlQuery.string("COALESCE(b.custom_name, b.default_name)", false),
            "appName", ListSqlQuery.string("c.name", false),
            "value", ListSqlQuery.string("a.value", false),
            "description", ListSqlQuery.string("a.description", false),
            "isSystem", ListSqlQuery.bool("a.is_system", false));
    private final SysParamMapper mapper;
    private final SysParamTxService txService;
    private final RegistrationPolicyAdminService registrationPolicyAdminService;
    private final SysParamCacheAccessor cacheAccessor;
    private final FeatureReferenceService featureReferenceService;

    public List<SysParamFeatureVO> directory() {
        return mapper.selectDirectory();
    }

    public PageData<SysParamFeatureVO> featurePage(SysParamListForm form) {
        Page<SysParamFeatureVO> result = mapper.selectFeaturePage(new Page<>(form.getPageNum(), form.getPageSize()), form);
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), result.getRecords());
    }

    /** 管理端分页列表 */
    public PageData<SysParamVO> listPage(SysParamListForm form) {
        Page<SysParamVO> result = mapper.selectListPage(
                new Page<>(form.getPageNum(), form.getPageSize()), form, ListSqlQuery.of(form, LIST_FIELDS));
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), result.getRecords());
    }

    /** 详情 */
    public SysParamDetailVO detail(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统参数ID不能为空");
        }
        SysParamEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "系统参数不存在");
        }
        SysParamDetailVO detail = new SysParamDetailVO();
        detail.setId(entity.getId());
        detail.setVersion(entity.getVersion());
        detail.setNumber(entity.getNumber());
        detail.setName(entity.getName());
        detail.setValue(entity.getValue());
        detail.setDescription(entity.getDescription());
        detail.setIsSystem(entity.getIsSystem());
        if (Boolean.TRUE.equals(entity.getIsSystem())) {
            detail.setIntegerRule(BuiltinIntegerParameter.find(entity.getNumber()));
        }
        if (entity.getFeatureId() != null) {
            FeatureEntity feature = featureReferenceService.require(entity.getFeatureId());
            String featureName = feature.getCustomName() == null ? feature.getDefaultName() : feature.getCustomName();
            detail.setFeature(new ReferenceVO(feature.getId(), feature.getFeatureKey(), featureName));
        }
        return detail;
    }

    /** 新增默认值 */
    public SysParamCreateNewDataVO createNewData() {
        return new SysParamCreateNewDataVO();
    }

    /** 新增/编辑，委托事务服务处理 */
    @BizLog("保存系统参数")
    public Long save(SysParamSaveForm form) {
        if (form.getId() != null) {
            SysParamEntity existing = mapper.selectById(form.getId());
            if (existing != null && RegistrationPolicy.PARAMETER.equals(existing.getNumber())) {
                return registrationPolicyAdminService.save(form);
            }
        }
        return txService.save(form);
    }

    /** 删除，委托事务服务处理 */
    @BizLog("删除系统参数")
    public void deleteById(Long id) {
        txService.deleteById(id);
    }

    /** 只提示注册默认组织受到影响，不向组织维护人员返回策略值和默认职位。 */
    @Override
    public List<OrgReferenceCount> countReferences(Collection<Long> orgIds) {
        var policy = getRegistrationPolicy();
        return policy.enabled() && policy.orgId() != null && orgIds.contains(policy.orgId())
                ? List.of(new OrgReferenceCount("注册默认组织", 1))
                : List.of();
    }

    /** 注册开关和归属使用数据库当前值，关闭后拒绝新提交。 */
    public RegistrationPolicy getRegistrationPolicy() {
        SysParamEntity entity = mapper.selectOne(new LambdaQueryWrapper<SysParamEntity>()
                .eq(SysParamEntity::getNumber, RegistrationPolicy.PARAMETER)
                .eq(SysParamEntity::getIsSystem, true));
        return RegistrationPolicy.parse(entity == null ? "DISABLED" : entity.getValue());
    }

    @Override
    public String getString(String number) {
        return cacheAccessor.getAll().get(number);
    }

    @Override
    public String getCurrentValue(String number) {
        return mapper.selectCurrentValue(number);
    }

    /** 获取整数值；参数不存在返回 null，参数格式错误直接暴露配置异常。 */
    public Integer getInt(String number) {
        return parseInt(number, getString(number));
    }

    /** 单次操作复用同一份共享快照。按业务分支延迟解析，不暴露原始参数表，也不跨操作持有。 */
    public Function<String, Integer> integerSnapshot() {
        Map<String, String> parameters = cacheAccessor.getAll();
        return number -> parseInt(number, parameters.get(number));
    }

    private static Integer parseInt(String number, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR,
                    "系统参数 " + number + " 的值无法转换为整数: " + value);
        }
    }

}
