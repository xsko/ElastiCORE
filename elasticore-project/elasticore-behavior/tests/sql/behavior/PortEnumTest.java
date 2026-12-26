package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ClassUtils;

/**
 * An enumeration in the SQL of a database port ({@code port:} with {@code meta: dbms}). No request reaches a port, so its
 * bean is called. The SQL compares and writes a column of codes, and the port has the constants.
 */
class PortEnumTest extends Behavior {

    @Autowired
    private ApplicationContext context;

    private String signal(String name, String phase, int degree) {
        post(VISITOR, "/shop/signal", of("name", name, "phase", phase, "degree", degree))
                .is(200);
        return name;
    }

    @Test
    @DisplayName("a port finds rows by a constant alone, in a list and in an object")
    void aConditionComparesTheCode() throws Exception {
        String mild = signal("port-mild", "RSE", 1);
        String sharp = signal("port-sharp", "FLL", 2);

        assertThat(call("namesIn", "RISING")).asList().contains(mild).doesNotContain(sharp);
        assertThat(call("namesOf", List.of("MILD", "SHARP"))).asList().contains(mild, sharp);
        assertThat(call("namesOf", List.of("SHARP"))).asList().contains(sharp).doesNotContain(mild);

        Class<?> search = method("namesLike").getParameterTypes()[0];
        Object input = search.getDeclaredConstructor().newInstance();
        set(input, "Phase", "FALLING");
        set(input, "Degree", "SHARP");
        assertThat(method("namesLike").invoke(port(), input))
                .asList()
                .contains(sharp)
                .doesNotContain(mild);
    }

    @Test
    @DisplayName("an update writes the code, and the row is read as before")
    void anUpdateWritesTheCode() throws Exception {
        String name = signal("port-update", "RSE", 1);
        assertThat(call("updateBoth", name, "FALLING", "SHARP")).isEqualTo(1);
        assertThat(String.valueOf(call("degreeOf", name))).isEqualTo("SHARP");

        Answer found = post(VISITOR, "/shop/signal/search", of("phase", "FLL", "degree", 2))
                .is(200);
        assertThat(found.at("content"))
                .anyMatch(row -> name.equals(row.path("name").asText()));
    }

    private Object port() throws ClassNotFoundException {
        return context.getBean(type());
    }

    /** The port's interface, wherever the architecture keeps it: of the beans' interfaces the one called SignalDb. */
    private Class<?> type() {
        for (String bean : context.getBeanDefinitionNames()) {
            Class<?> type = context.getType(bean);
            if (type == null) continue;
            if (type.isInterface() && type.getSimpleName().equals("SignalDb")) return type;
            for (Class<?> each : ClassUtils.getAllInterfacesForClass(type)) {
                if (each.getSimpleName().equals("SignalDb")) return each;
            }
        }
        throw new IllegalStateException("no bean of the port SignalDb");
    }

    private Method method(String name) {
        for (Method m : type().getMethods()) if (m.getName().equals(name)) return m;
        throw new IllegalStateException("no method " + name);
    }

    private Object call(String name, Object... values) throws Exception {
        Method m = method(name);
        Object[] args = new Object[values.length];
        for (int i = 0; i < args.length; i++) {
            Class<?> type = m.getParameterTypes()[i];
            if (values[i] instanceof List<?> all) {
                List<Object> constants = new ArrayList<>();
                for (Object one : all) constants.add(constant(degree(), one));
                args[i] = constants;
            } else {
                args[i] = type.isEnum() ? constant(type, values[i]) : values[i];
            }
        }
        return m.invoke(port(), args);
    }

    private Class<?> degree() {
        return method("degreeOf").getReturnType();
    }

    private static Object constant(Class<?> type, Object name) {
        for (Object one : type.getEnumConstants()) if (((Enum<?>) one).name().equals(name)) return one;
        throw new IllegalArgumentException(type + " has no " + name);
    }

    private static void set(Object target, String property, String name) {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals("set" + property))
                ReflectionTestUtils.invokeMethod(target, "set" + property, constant(m.getParameterTypes()[0], name));
        }
    }
}
