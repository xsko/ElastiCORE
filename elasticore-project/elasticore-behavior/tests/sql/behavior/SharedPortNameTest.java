package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;

/** Two domains with a database port of one name: the application starts, and each port runs its own domain's SQL. */
class SharedPortNameTest extends Behavior {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("two ports of one name are two beans, each with its own SQL")
    void eachPortIsItsOwn() throws Exception {
        post(VISITOR, "/shop/signal", of("name", "port-roll", "phase", "RSE", "degree", 1))
                .is(200);
        Map<String, Class<?>> ports = new TreeMap<>();
        for (String bean : context.getBeanDefinitionNames()) {
            Class<?> type = context.getType(bean);
            if (type == null) continue;
            for (Class<?> each : ClassUtils.getAllInterfacesForClass(type)) {
                if (each.getSimpleName().equals("RollDb")) ports.put(each.getName(), each);
            }
        }
        assertThat(ports).hasSize(2);
        for (Class<?> port : ports.values()) {
            Object said = port.getMethod("called", String.class).invoke(context.getBean(port), "port-roll");
            assertThat(said).isEqualTo(List.of(port.getName().contains(".shop.") ? "shop" : "account"));
        }
    }
}
