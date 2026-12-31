package io.elasticore.springboot3.dbms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.elasticore.runtime.port.DbmsService;
import io.elasticore.springboot3.bean.JdbcDbmsGateway;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** A port's method runs as a write or a query by its SQL; its name decides only where the SQL does not say. */
@DisplayName("A DBMS port's method runs as its SQL says")
class DbmsStatementTest {

    public static class Input {
        private final Integer id;
        private final String title;

        Input(Integer id, String title) {
            this.id = id;
            this.title = title;
        }

        public Integer getId() {
            return id;
        }

        public String getTitle() {
            return title;
        }
    }

    @DbmsService(id = "test.VerbQuery", sqlSource = "port/verbs_dbms_port.yml")
    interface Verbs {
        Integer add(Input input);

        Long addAll(List<Input> items);

        void drop(Input input);

        Integer countUpdated(Input input);

        Page<String> page(Input input, Pageable pageable);
    }

    private final DriverManagerDataSource database =
            new DriverManagerDataSource("jdbc:h2:mem:port-verbs;DB_CLOSE_DELAY=-1", "sa", "");
    private final JdbcTemplate jdbc = new JdbcTemplate(database);

    @BeforeEach
    void table() {
        jdbc.execute("DROP TABLE IF EXISTS port_verb");
        jdbc.execute("CREATE TABLE port_verb (id INT PRIMARY KEY, title VARCHAR(20))");
    }

    private Verbs port(DbmsSqlExecutor executor) {
        BeanFactory beans = mock(BeanFactory.class);
        when(beans.getBean(DbmsSqlExecutor.class)).thenReturn(executor);
        return DbmsServiceProxyFactory.createService(
                Verbs.class, Verbs.class.getAnnotation(DbmsService.class), beans, mock(Environment.class));
    }

    @Test
    @DisplayName("a write is counted and a query read, whatever the name")
    void theStatementDecides() {
        Verbs port = port(new JdbcDbmsGateway(database));
        assertThat(port.add(new Input(1, "one"))).isEqualTo(1);
        assertThat(port.addAll(List.of(new Input(2, "two"), new Input(3, "two"))))
                .isEqualTo(2L);
        assertThat(port.addAll(List.of())).isZero();
        assertThat(port.countUpdated(new Input(0, "two"))).isEqualTo(2);
        port.drop(new Input(1, null));
        assertThat(port.countUpdated(new Input(0, "one"))).isZero();
    }

    @Test
    @DisplayName("the fields of an input are bound beside its Pageable")
    void anInputAndItsPage() {
        Verbs port = port(new JdbcDbmsGateway(database));
        port.addAll(List.of(new Input(1, "a"), new Input(2, "a"), new Input(3, "b")));
        Page<String> page = port.page(new Input(0, "a"), PageRequest.of(0, 1));
        assertThat(page.getContent()).containsExactly("a");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    @DisplayName("an executor that does not say is asked by the name, as before")
    void anExecutorOfYourOwn() throws Exception {
        DbmsSqlExecutor own = mock(DbmsSqlExecutor.class);
        when(own.statement(any(), any())).thenCallRealMethod();
        port(own).countUpdated(new Input(1, "x"));
        verify(own).executeUpdate(any(), eq("countUpdated"), any());
        port(own).add(new Input(1, "x"));
        verify(own).inqueryFirst(any(), eq("add"), any(), any());
    }
}
