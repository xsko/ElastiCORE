package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.runtime.port.DbmsService;
import io.elasticore.springboot3.dbms.meta.DbmsServiceImpl;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

/** Where a DBMS port's SQL is read from: its YAML, a method's ref to another's SQL, and a jar taken apart. */
@DisplayName("A DBMS port's SQL source")
class SqlSourceTest {

    private static final DbmsService NOTES = new DbmsServiceImpl("test.NoteQuery", null, "port/notes_dbms_port.yml");

    private JdbcTemplate jdbc;
    private JdbcDbmsGateway gateway;

    @BeforeEach
    void notes() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource("jdbc:h2:mem:sqlsource;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE port_note (id INT PRIMARY KEY, title VARCHAR(20))");
        jdbc.execute("INSERT INTO port_note VALUES (1, 'one'), (2, 'two')");
        gateway = new JdbcDbmsGateway(dataSource);
    }

    @AfterEach
    void drop() {
        jdbc.execute("DROP TABLE port_note");
    }

    private List<String> titles(String method) throws Exception {
        return gateway.inqueryList(NOTES, method, Collections.emptyMap(), String.class);
    }

    @Test
    @DisplayName("a method's ref runs the other's SQL on every call")
    void aRefRunsOnEveryCall() throws Exception {
        for (int call = 0; call < 3; call++) {
            assertThat(titles("titlesAgain")).as("call " + call).containsExactly("one", "two");
            assertThat(titles("titlesOnceMore")).as("call " + call).containsExactly("one", "two");
        }
    }

    @Test
    @DisplayName("a ref that goes round, or names no method, says so")
    void aRefThatGoesNowhere() {
        for (int call = 0; call < 2; call++) {
            assertThatThrownBy(() -> titles("round"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("round")
                    .hasMessageContaining("ref");
            assertThatThrownBy(() -> titles("nowhere"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("noSuchMethod");
        }
    }

    /** A jar taken apart (jarmode=tools extract): the class loader has the file, but no directory "." to answer. */
    private static final class ExtractedJar extends ClassLoader {
        private final AtomicInteger opened = new AtomicInteger();

        ExtractedJar() {
            super(SqlSourceTest.class.getClassLoader());
        }

        @Override
        public URL getResource(String name) {
            return ".".equals(name) ? null : super.getResource(name);
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            opened.incrementAndGet();
            return getParent().getResourceAsStream(name);
        }
    }

    @Test
    @DisplayName("a class loader without a directory reads the SQL from the class path, once")
    void aJarTakenApart() throws Exception {
        ExtractedJar jar = new ExtractedJar();
        ReflectionTestUtils.setField(gateway, "classLoader", jar);
        try {
            assertThat(titles("titles")).containsExactly("one", "two");
            assertThat(titles("titles")).containsExactly("one", "two");
            assertThat(titles("titlesAgain")).containsExactly("one", "two");
            assertThat(jar.opened).hasValue(1);
        } finally {
            ReflectionTestUtils.setField(gateway, "classLoader", null);
        }
    }

    @Test
    @DisplayName("a file that is not there is named")
    void aFileThatIsNotThere() {
        DbmsService lost = new DbmsServiceImpl("test.NoteQuery", null, "port/no_such_port.yml");
        assertThatThrownBy(() -> gateway.inqueryList(lost, "titles", Collections.emptyMap(), String.class))
                .isInstanceOf(FileNotFoundException.class)
                .hasMessageContaining("port/no_such_port.yml");
    }
}
