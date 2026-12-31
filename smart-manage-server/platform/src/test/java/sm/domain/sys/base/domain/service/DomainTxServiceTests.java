package sm.domain.sys.base.domain.service;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.domain.mapper.DomainMapper;
import sm.domain.sys.base.domain.model.entity.DomainEntity;
import sm.domain.sys.base.domain.model.form.DomainSaveForm;
import sm.domain.sys.development.common.ApplicationUseCheck;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DomainTxServiceTests {
    @Test
    void changingNameMustPreserveDomainNumber() {
        var mapper = mock(DomainMapper.class);
        var service = new DomainTxService(mapper, mock(ApplicationUseCheck.class));
        var domain = new DomainEntity();
        domain.setId(1L);
        domain.setNumber("sys");
        domain.setVersion(2);
        when(mapper.selectById(domain.getId())).thenReturn(domain);
        when(mapper.updateById(domain)).thenReturn(1);

        var form = new DomainSaveForm();
        form.setId(domain.getId());
        form.setVersion(domain.getVersion());
        form.setName("系统配置");
        form.setNumber("renamed");
        var error = assertThrows(BizException.class, () -> service.save(form));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), error.getCode());
        verify(mapper, never()).updateById(domain);

        form.setNumber("sys");
        assertEquals(1L, service.save(form));
        verify(mapper).updateById(domain);
        assertEquals("系统配置", domain.getName());
        assertEquals("sys", domain.getNumber());
    }
}
