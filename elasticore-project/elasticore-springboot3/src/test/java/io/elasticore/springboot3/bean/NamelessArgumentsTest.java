package io.elasticore.springboot3.bean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NamelessArgumentsTest {

    interface Port {
        String find(String code);
    }

    private final JdbcDbmsGateway gateway = new JdbcDbmsGateway(org.mockito.Mockito.mock(javax.sql.DataSource.class));
    private final Map<String, Object> input;

    NamelessArgumentsTest() throws Exception {
        input = new NamelessArguments(Port.class.getDeclaredMethod("find", String.class));
    }

    @BeforeEach
    void anArgument() {
        input.put("arg0", "A");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "select 1 from t where code = :code",
                "select 1 from ${code}",
                "select 1 from t\nwhere a = 1 /* if:code */",
                "select 1 from t\nwhere a = 1 /* if:input.code != null */"
            })
    @DisplayName("a statement that asks for a name the class has not kept is refused, with the method and what to do")
    void refused(String sql) {
        IllegalStateException said = assertThrows(IllegalStateException.class, () -> run(sql, input));
        assertTrue(said.getMessage().contains("NamelessArgumentsTest$Port.find asks for \"code\""), said.getMessage());
        assertTrue(said.getMessage().contains("-parameters"), said.getMessage());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "select 1 from t where code = :arg0",
                "select 1 from t where at > '10:30' and c = 'a:b' and d = x::text",
                "select 1 from t\nwhere a = 1 /* if:arg0 */"
            })
    @DisplayName("one that asks for none, or for what the argument is called, runs")
    void taken(String sql) {
        assertDoesNotThrow(() -> run(sql, input));
    }

    @Test
    @DisplayName("a map of the caller's own may leave a name out, as before")
    void aMap() {
        assertEquals(
                "{code=null}",
                String.valueOf(
                        gateway.parameters("select 1 from t where code = :code", new HashMap<String, Object>())));
    }

    private void run(String sql, Object asked) {
        gateway.parameters(gateway.processConditionalQuery(sql, asked), asked);
    }
}
