package sm.domain.sys.base.motto.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import sm.domain.sys.base.motto.mapper.MottoMapper;
import sm.domain.sys.base.motto.model.entity.MottoEntity;
import sm.domain.sys.base.motto.model.form.MottoSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MottoTxServiceTests {
    private final MottoMapper mapper = mock(MottoMapper.class);
    private final MottoTxService transaction = new MottoTxService(mapper);

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"morning", "NIGHT", " MORNING"})
    void rejectsUnknownPeriodsBeforeWriting(String period) {
        var form = new MottoSaveForm();
        form.setPeriod(period);
        form.setContent("清晨");
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> transaction.save(form)).getCode());
        verifyNoInteractions(mapper);
    }

    @ParameterizedTest(name = "非法箴言 [{index}]")
    @NullAndEmptySource
    @ValueSource(strings = {"　 ", "\u00a0\uFEFF", "第一句\n第二句", "内容\u0000", "句\u2028子", "内容\ud800",
            "\u200B", "\u200e　\u2060", "\u200D\uFE0F"})
    void rejectsInvalidTextBeforeWriting(String content) {
        var form = new MottoSaveForm();
        form.setPeriod("NOON");
        form.setContent(content);
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> transaction.save(form)).getCode());
        verifyNoInteractions(mapper);
    }

    @Test
    void countsSupplementaryCharactersAfterTrimming() {
        String content = "𠮷".repeat(97) + "👩\u200D💻";
        var form = new MottoSaveForm();
        form.setPeriod("EVENING");
        form.setContent(content + "字");
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> transaction.save(form)).getCode());
        verifyNoInteractions(mapper);

        form.setContent("　\u00a0" + content + "\uFEFF ");
        when(mapper.insert(any(MottoEntity.class))).thenAnswer(invocation -> {
            MottoEntity entity = invocation.getArgument(0);
            assertEquals(content, entity.getContent());
            assertEquals("EVENING", entity.getPeriod());
            entity.setId(12L);
            return 1;
        });
        assertEquals(12L, transaction.save(form));
    }
}
