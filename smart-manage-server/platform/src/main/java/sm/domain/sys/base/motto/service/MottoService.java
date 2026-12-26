package sm.domain.sys.base.motto.service;

import java.time.Clock;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.motto.converter.MottoConverter;
import sm.domain.sys.base.motto.mapper.MottoMapper;
import sm.domain.sys.base.motto.model.MottoPeriod;
import sm.domain.sys.base.motto.model.form.MottoDeleteForm;
import sm.domain.sys.base.motto.model.form.MottoListForm;
import sm.domain.sys.base.motto.model.form.MottoSaveForm;
import sm.domain.sys.base.motto.model.vo.MottoPeriodCountVO;
import sm.domain.sys.base.motto.model.vo.MottoVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.time.BusinessTime;

/** 所有登录用户可读取当前时段的一句箴言，管理入口另行校验真实管理员身份。 */
@Service
@RequiredArgsConstructor
public class MottoService {
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.of(
            "period", ListSqlQuery.enumeration("a.period", true),
            "content", ListSqlQuery.string("a.content", true),
            "updateTime", ListSqlQuery.dateTime("a.update_time", true));

    private final MottoMapper mapper;
    private final MottoConverter converter;
    private final MottoTxService txService;

    public String current() {
        return current(Clock.systemUTC());
    }

    String current(Clock clock) {
        LocalTime time = LocalTime.now(clock.withZone(BusinessTime.ZONE));
        return mapper.selectRandomContent(MottoPeriod.at(time).name());
    }

    @AdministratorOnly
    public PageData<MottoVO> listPage(MottoListForm form) {
        Page<MottoVO> result = mapper.selectListPage(new Page<>(form.getPageNum(), form.getPageSize()),
                form, ListSqlQuery.of(form, LIST_FIELDS));
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), result.getRecords());
    }

    @AdministratorOnly
    public List<MottoPeriodCountVO> periodCounts() {
        return mapper.selectPeriodCounts();
    }

    @AdministratorOnly
    public MottoVO detail(Long id) {
        var entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "箴言不存在");
        }
        return converter.toVO(entity);
    }

    @AdministratorOnly
    @BizLog("保存箴言")
    public Long save(MottoSaveForm form) {
        return txService.save(form);
    }

    @AdministratorOnly
    @BizLog("删除箴言")
    public void delete(MottoDeleteForm form) {
        txService.delete(form);
    }
}
