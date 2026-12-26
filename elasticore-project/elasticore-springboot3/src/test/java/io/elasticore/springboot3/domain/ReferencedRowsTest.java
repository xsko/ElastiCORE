package io.elasticore.springboot3.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.InvariantViolationException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** The rows the references in a value object name, looked up before the entity is saved. */
class ReferencedRowsTest {

    static class Clerk {
        final Object clerkId;

        Clerk(Object clerkId) {
            this.clerkId = clerkId;
        }
    }

    /** The proxy of a clerk that has looked for its row in vain: it knows its key, and answers nothing else. */
    static class GoneClerk extends Clerk implements HibernateProxy {
        private final Object id;

        GoneClerk(Object id) {
            super(null);
            this.id = id;
        }

        @Override
        public LazyInitializer getHibernateLazyInitializer() {
            return (LazyInitializer) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {LazyInitializer.class}, (proxy, method, args) -> {
                        if (method.getName().equals("isUninitialized")) return false;
                        if (method.getName().equals("getInternalIdentifier")) return id;
                        throw new IllegalStateException(method.getName());
                    });
        }

        @Override
        public Object writeReplace() {
            return this;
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

    /** Knows the rows of the test, and that the entity is stored with clerk 7 at the given path. */
    private Lookup storedWith7(String path) {
        return new Lookup() {
            @Override
            public Object find(Class<?> type, Object id) {
                return ReferencedRowsTest.this.find(type, id);
            }

            @Override
            public boolean stored(Object entity, String at, Object value) {
                return "the store".equals(entity)
                        && path.equals(at)
                        && Long.valueOf(7).equals(value);
            }
        };
    }

    @Test
    @DisplayName("the row the entity is stored with passes, though the lookup does not find it any more")
    void theRowItIsStoredWith() {
        Lookup lookup = storedWith7("home.clerk.clerkId");
        for (Object clerk : new Object[] {new Clerk(7L), new Clerk(1L), List.of(new Clerk(7L))}) {
            ReferencedRows.requireOrStored(
                    lookup,
                    "the store",
                    "reference.Store.home.clerk",
                    Clerk.class,
                    clerk,
                    (Clerk one) -> one.clerkId,
                    "clerkId");
        }
        assertThrows(
                InvariantViolationException.class,
                () -> ReferencedRows.requireOrStored(
                        lookup,
                        "the store",
                        "reference.Store.home.clerk",
                        Clerk.class,
                        new Clerk(8L),
                        (Clerk one) -> one.clerkId,
                        "clerkId"));
        assertThrows(
                InvariantViolationException.class,
                () -> ReferencedRows.require(
                        lookup,
                        "reference.Store.home.clerk",
                        Clerk.class,
                        new Clerk(7L),
                        one -> one.clerkId,
                        "clerkId"));
    }

    @Test
    @DisplayName("a reference that found no row is asked for its key alone")
    void aProxyWithoutItsRow() {
        for (long id : new long[] {7, 8}) {
            Executable check = () -> ReferencedRows.requireOrStored(
                    storedWith7("home.clerk.clerkId"),
                    "the store",
                    "reference.Store.home.clerk",
                    Clerk.class,
                    new GoneClerk(id),
                    (Clerk one) -> {
                        throw new IllegalStateException("its row is read");
                    },
                    "clerkId");
            if (id == 7) assertDoesNotThrow(check);
            else
                assertEquals(
                        "Clerk 8 does not exist",
                        assertThrows(InvariantViolationException.class, check).getMessage());
        }
    }

    @Test
    @DisplayName("a key of two fields: the row the entity is stored with is the one both fields name")
    void theRowItIsStoredWithByTwoFields() {
        Lookup lookup = new Lookup() {
            @Override
            public Object find(Class<?> type, Object id) {
                return null;
            }

            @Override
            public boolean stored(Object entity, String at, Object value) {
                return at.equals("home.cell.area")
                        ? "S".equals(value)
                        : at.equals("home.cell.no") && Long.valueOf(2).equals(value);
            }
        };
        for (Cell cell : new Cell[] {new Cell("S", 2L), new Cell("S", 3L), new Cell("N", 2L)}) {
            Executable check = () -> ReferencedRows.requireOrStored(
                    lookup,
                    "the store",
                    "reference.Store.home.cell",
                    Cell.class,
                    cell,
                    (Cell one) -> one.key,
                    "area",
                    "no");
            if ("S".equals(cell.key.area) && cell.key.no == 2) assertDoesNotThrow(check);
            else assertThrows(InvariantViolationException.class, check);
        }
    }

    @Test
    @DisplayName("a row named by its key alone, in a field of the entity's own or of a value")
    void aKeyAlone() {
        Lookup lookup = storedWith7("home.clerkNo");
        String code = "reference.Store.home.clerk";
        for (Object id : new Object[] {null, 1L, 7L})
            ReferencedRows.requireKey(lookup, "the store", code, Clerk.class, id, "home.clerkNo");
        InvariantViolationException no = assertThrows(
                InvariantViolationException.class,
                () -> ReferencedRows.requireKey(lookup, "the store", code, Clerk.class, 8L, "home.clerkNo"));
        assertEquals(code, no.getCode());
        assertEquals("Clerk 8 does not exist", no.getMessage());
        assertEquals("8", no.getArgs()[0]);
        assertThrows(
                InvariantViolationException.class,
                () -> ReferencedRows.requireKey(lookup, "the store", code, Clerk.class, 7L, "work.clerkNo"));
    }

    @Test
    @DisplayName("the key alone is asked for where the store says whether the row is there")
    void theKeyAlone() {
        for (Object fine : new Object[] {null, new Clerk(99L), List.of(new Clerk(98L))})
            ReferencedRows.requireKey("owner", Clerk.class, fine, one -> one.clerkId, "clerkId");
        for (Object none : new Object[] {new Clerk(null), Arrays.asList(new Clerk(1L), new Clerk(""))}) {
            BadRequestException no = assertThrows(
                    BadRequestException.class,
                    () -> ReferencedRows.requireKey("owner", Clerk.class, none, one -> one.clerkId, "clerkId"));
            assertEquals("owner is named by all the fields of its key together; missing: clerkId", no.getMessage());
        }
    }
}
