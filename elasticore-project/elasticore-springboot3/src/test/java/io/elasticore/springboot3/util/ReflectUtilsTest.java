package io.elasticore.springboot3.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The fields a port's rows are filled into, found by name - by several requests at once, for a class just loaded. */
@DisplayName("ReflectUtils.getField")
class ReflectUtilsTest {

    /** A row with enough columns for a second request to come while they are being read. */
    static class Row {
        String a1;
        String a2;
        String a3;
        String a4;
        String a5;
        String a6;
        String a7;
        String a8;
        String lastColumn;
    }

    /** Loads Row anew, as DevTools does on a restart. */
    private static final class Fresh extends ClassLoader {
        Fresh() {
            super(ReflectUtilsTest.class.getClassLoader());
        }

        Class<?> row() throws IOException {
            String name = Row.class.getName();
            try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                byte[] bytes = in.readAllBytes();
                return defineClass(name, bytes, 0, bytes.length);
            }
        }
    }

    @Test
    @DisplayName("the first calls for a class, all at once, find its fields")
    void theFirstCallsAtOnce() throws Exception {
        int callers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            int lost = 0;
            for (int round = 0; round < 400; round++) {
                Class<?> row = new Fresh().row();
                CyclicBarrier start = new CyclicBarrier(callers);
                List<Future<Object>> found = new ArrayList<>();
                for (int i = 0; i < callers; i++) {
                    found.add(pool.submit(() -> {
                        start.await();
                        return ReflectUtils.getField(row, "LASTCOLUMN");
                    }));
                }
                for (Future<Object> field : found) if (field.get() == null) lost++;
            }
            assertThat(lost).as("fields not found").isZero();
        } finally {
            pool.shutdown();
        }
    }

    static class Base {
        static final String KIND = "base";
        String kept;
        String told;
    }

    static class Below extends Base {
        String told;
    }

    @Test
    @DisplayName("a field of the class above, the class's own first, and no constant")
    void inherited() {
        assertThat(ReflectUtils.getField(Below.class, "KEPT").getDeclaringClass())
                .isEqualTo(Base.class);
        assertThat(ReflectUtils.getField(Below.class, "told").getDeclaringClass())
                .isEqualTo(Below.class);
        assertThat(ReflectUtils.getField(Below.class, "kind")).isNull();
    }

    @Test
    @DisplayName("a name in any case, and none")
    void byName() {
        assertThat(ReflectUtils.getField(Row.class, "lastcolumn").getName()).isEqualTo("lastColumn");
        assertThat(ReflectUtils.getField(Row.class, "missing")).isNull();
        // A JDK class whose module is not open: its fields cannot be set, so none is answered.
        assertThat(ReflectUtils.getField(java.time.LocalDate.class, "year")).isNull();
    }
}
