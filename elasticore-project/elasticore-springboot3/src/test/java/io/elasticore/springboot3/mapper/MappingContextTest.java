package io.elasticore.springboot3.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** How deep a mapping goes: a nested row takes a level, a value kept in the columns of its row takes none. */
public class MappingContextTest {

    @Test
    @DisplayName("a nested row takes a level, and the nesting ends")
    public void aRowTakesALevel() {
        MappingContext order = MappingContext.withGuard(1, null);
        assertTrue(order.getChild().checkEnable());
        assertFalse(order.getChild().getChild().checkEnable());
    }

    @Test
    @DisplayName("a value takes none, however deep the values are in one another")
    public void aValueTakesNone() {
        MappingContext row = MappingContext.withGuard(0, null);
        MappingContext value = row;
        for (int i = 0; i < 5; i++) value = value.forValue().getChild();
        assertTrue(value.checkEnable());
        assertEquals(0, value.getRemainDepth());
        // The row a value refers to is a row again.
        assertFalse(value.getChild().checkEnable());
        assertEquals(0, row.getRemainDepth(), "the row's own context is as it was");
    }

    @Test
    @DisplayName("the guard is asked for a value too, with the field it is mapped to")
    public void theGuardIsAsked() {
        List<String> asked = new ArrayList<>();
        MappingContext row = MappingContext.withGuard(2, c -> {
            asked.add(c.getFieldName());
            return !"exit".equals(c.getFieldName());
        });
        assertTrue(row.fd("geo").forValue().getChild().checkEnable());
        assertFalse(row.fd("exit").forValue().getChild().checkEnable());
        assertEquals(List.of("geo", "exit"), asked);
    }
}
