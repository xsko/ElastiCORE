package io.elasticore.springboot3.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The rows the references in a value object name, looked up before the entity is saved. */
class ReferencedRowsTest {

    static class Clerk {
        final Object clerkId;

        Clerk(Object clerkId) {
            this.clerkId = clerkId;
        }
    }

    /** A key of two fields, with nothing but the fields. */
    static class CellKey {
        private final String area;
        private final Long no;

        CellKey(String area, Long no) {
            this.area = area;
            this.no = no;
        }
    }

    static class Cell {
        final CellKey key;

        Cell(String area, Long no) {
            this.key = new CellKey(area, no);
        }
    }

    /** What was asked for; the rows there are: Clerk 1, and the cell of area N with the number 1. */
    private final List<Object> asked = new ArrayList<>();

    private Object find(Class<?> type, Object id) {
        asked.add(id);
        if (type == Clerk.class) return Long.valueOf(1).equals(id) ? new Clerk(id) : null;
        CellKey key = (CellKey) id;
        return "N".equals(key.area) && key.no == 1 ? new Cell(key.area, key.no) : null;
    }

    private void clerk(Object reference) {
        ReferencedRows.require(
                this::find, "reference.Store.home.clerk", Clerk.class, reference, one -> one.clerkId, "clerkId");
    }

    private void cell(Object reference) {
        ReferencedRows.require(
                this::find, "reference.Store.home.cell", Cell.class, reference, one -> one.key, "area", "no");
    }

    @Test
    @DisplayName("a row that is there, or no reference, passes")
    void aRowThatIsThere() {
        clerk(new Clerk(1L));
        cell(new Cell("N", 1L));
        assertEquals(2, asked.size());
        clerk(null);
        clerk(List.of());
        clerk(Arrays.asList(new Clerk(1L), null));
        assertEquals(3, asked.size());
    }

    @Test
    @DisplayName("one that is not there is said by the way to it and by its key")
    void aRowThatIsNotThere() {
        InvariantViolationException no = assertThrows(InvariantViolationException.class, () -> clerk(new Clerk(99L)));
        assertEquals("reference.Store.home.clerk", no.getCode());
        assertEquals("Clerk 99 does not exist", no.getMessage());
        assertEquals("99", no.getArgs()[0]);

        no = assertThrows(InvariantViolationException.class, () -> cell(new Cell("N", 9L)));
        assertEquals("Cell N, 9 does not exist", no.getMessage());

        List<Clerk> helpers = List.of(new Clerk(1L), new Clerk(98L));
        no = assertThrows(InvariantViolationException.class, () -> clerk(helpers));
        assertEquals("Clerk 98 does not exist", no.getMessage());
    }

    @Test
    @DisplayName(
            "a key that is not whole names no row: the refusal says which fields are missing, and none is looked up")
    void aPartOfTheKey() {
        String[][] cases = {{"N", null, "no"}, {null, "1", "area"}, {"", "1", "area"}, {null, null, "area, no"}};
        for (String[] one : cases) {
            Cell part = new Cell(one[0], one[1] == null ? null : Long.valueOf(one[1]));
            BadRequestException no = assertThrows(BadRequestException.class, () -> cell(part));
            assertEquals("reference-incomplete", no.getCode());
            assertEquals(
                    "home.cell is named by all the fields of its key together; missing: " + one[2], no.getMessage());
        }
        for (Object none : new Object[] {null, ""}) {
            BadRequestException no = assertThrows(BadRequestException.class, () -> clerk(new Clerk(none)));
            assertEquals(
                    "home.clerk is named by all the fields of its key together; missing: clerkId", no.getMessage());
        }
        assertEquals(0, asked.size());
    }
}
