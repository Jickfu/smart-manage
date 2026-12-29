package sm.domain.sys.development.billdesign.contract;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillDocumentTests {
    @Test
    void snapshotsRetainExplicitNullsAndIsolateMultiSelectAndEntryValues() {
        var selected = new ArrayList<>(List.of("TRAFFIC", "HOTEL"));
        var values = new HashMap<String, Object>();
        values.put("options", selected);
        values.put("notes", null);
        var input = new BillDraft(1L, LocalDate.of(2030, 2, 3), values, Map.of("costs", List.of(values)));
        var output = new BillDocument.Data(values, Map.of());
        selected.clear();
        values.clear();
        assertTrue(output.values().containsKey("notes"));
        assertFalse(output.values().containsKey("absent"));
        assertEquals(List.of("TRAFFIC", "HOTEL"), output.values().get("options"));
        assertEquals(output.values(), input.values());
        assertEquals(output.values(), input.entries().get("costs").getFirst());
        assertThrows(UnsupportedOperationException.class, () -> input.entries().get("costs").getFirst().clear());
        assertThrows(UnsupportedOperationException.class, () -> ((List<?>) output.values().get("options")).clear());
    }

    @Test
    void rejectsEntitiesAndMixedTypeCollectionsInBusinessValues() {
        for (Object value : List.of(new Object(), List.of("1", 2L), Map.of("id", 1L))) {
            assertThrows(IllegalArgumentException.class, () -> new BillDocument.Data(Map.of("owner", value), Map.of()));
        }
    }
}
