package sm.domain.demo.office.travel.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.demo.office.travel.mapper.ExpenseMapper;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAction;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ExpenseResourceTests {
    @ParameterizedTest
    @ValueSource(strings = {"001", "+1", "abc"})
    void attachmentBindingRejectsIdentifiersThatDoNotMatchTheBillKey(String resourceId) {
        var mapper = mock(ExpenseMapper.class);
        var resource = new ExpenseResource(mock(DataScopeResolver.class), mapper);

        var failure = assertThrows(BizException.class, () -> resource.requireAllowed(resourceId, BusinessResourceAction.ATTACH));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), failure.getCode());
        verifyNoInteractions(mapper);
    }
}
