package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Row;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Usage;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Detail;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Plan;
import sm.domain.sys.development.billconversion.service.ConversionCompiler.Rows;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Entry;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Field;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushQuantityLedgerTests {
    private static final Field LIMIT = new Field("ordered", "limit", "申请量", "DECIMAL", null, null, List.of(), true, true, null, 19, 6, null);
    private static final Field AMOUNT = new Field("received", "amount", "接收量", "DECIMAL", null, null, List.of(), true, true, null, 18, 6, null);
    private static final Entry ITEMS = new Entry("items", "items", "申请明细", List.of(LIMIT));
    private static final Entry LINES = new Entry("lines", "lines", "接收明细", List.of(AMOUNT));
    private static final BillLookup VISIBLE = new BillLookup("收货", Map.of(), Map.of("lines", Set.of("received")));
    private static final BillLookup HIDDEN = new BillLookup("收货", Map.of(), Map.of("lines", Set.of("other")));
    private static final Usage ACTIVE = new Usage(13L, "items", 21L, "lines", "ordered", "received", new BigDecimal("4.000001"));
    private final BillPushMapper mapper = mock(BillPushMapper.class);
    private final BillObjectGateway gateway = mock(BillObjectGateway.class);
    private final PushQuantityLedger ledger = new PushQuantityLedger(mapper, gateway);

    private static Plan plan(boolean measured) {
        var detail = new Detail(LINES, new Rows(ITEMS, null), measured ? LIMIT : null, measured ? AMOUNT : null);
        return new Plan(null, null, Map.of(LINES.id(), detail), Map.of(), Map.of());
    }

    @Test
    void rejectsIncompatibleHistoryInBothDirectionsAndHonorsCurrentFieldAccess() {
        var legacy = new Usage(13L, "items", 21L, "lines", null, null, null);
        var other = new Usage(13L, "items", 21L, "lines", "prior", "received", BigDecimal.ONE);
        when(gateway.lookup("target", Set.of())).thenReturn(VISIBLE);
        var targets = new HashMap<String, BillLookup>();
        assertThrows(BizException.class, () -> ledger.used(plan(true), "target", List.of(legacy), targets));
        assertThrows(BizException.class, () -> ledger.used(plan(true), "target", List.of(other), targets));
        assertThrows(BizException.class, () -> ledger.used(plan(false), "target", List.of(ACTIVE), targets));
        assertEquals(Map.of(), ledger.used(plan(false), "target", List.of(legacy), targets));
        assertEquals(Map.of("items", Map.of(21L, ACTIVE.quantity())), ledger.used(plan(true), "target", List.of(ACTIVE), targets));
        verify(gateway).lookup("target", Set.of());
        when(gateway.lookup("target", Set.of())).thenReturn(HIDDEN);
        assertThrows(BizException.class, () -> ledger.used(plan(true), "target", List.of(ACTIVE), new HashMap<>()));
    }

    @Test
    void preservesOriginalSelectionAfterChangesAndRowRemovalButRechecksBothSides() {
        var changed = new Row(11L, "items", 21L, "lines", 22L, false, "ordered", "received", new BigDecimal("4.000000"), new BigDecimal("3.5"));
        var removed = new Row(11L, "items", 24L, "lines", 25L, true, "ordered", "received", new BigDecimal("2.30"), new BigDecimal("2.5"));
        var ordinary = new Row(11L, "notes", 27L, "notes", 28L, false, null, null, null, null);
        when(mapper.rows(11L)).thenReturn(List.of(changed, removed, ordinary));
        when(gateway.lookup("source", Set.of())).thenReturn(new BillLookup("申请", Map.of(), Map.of("items", Set.of("ordered"))));
        when(gateway.lookup("target", Set.of())).thenReturn(VISIBLE);
        assertEquals(Map.of("items", Map.of(21L, new BigDecimal("4"), 24L, new BigDecimal("2.3"))), PushQuantityLedger.original(ledger.requireReadable(11L, "source", "target")));
        when(gateway.lookup("target", Set.of())).thenReturn(HIDDEN);
        assertThrows(BizException.class, () -> ledger.requireReadable(11L, "source", "target"));
        when(gateway.lookup("target", Set.of())).thenReturn(VISIBLE);
        when(gateway.lookup("source", Set.of())).thenReturn(new BillLookup("申请", Map.of(), Map.of()));
        assertThrows(BizException.class, () -> ledger.requireReadable(11L, "source", "target"));
    }
}
