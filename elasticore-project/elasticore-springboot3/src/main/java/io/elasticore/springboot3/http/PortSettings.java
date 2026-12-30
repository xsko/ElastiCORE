package io.elasticore.springboot3.http;

import java.util.Locale;
import org.springframework.core.env.Environment;

/** Reads a setting of the ports in either spelling: connectTimeout, as it always was, or connect-timeout. */
final class PortSettings {

    private PortSettings() {}

    /**
     * A setting's value, the camel-case spelling first.
     *
     * @param prefix the port's id, or elasticore.http for all ports
     * @param name the setting's name in camel case
     * @return the setting, or null when it is set in neither spelling
     */
    static String get(Environment environment, String prefix, String name) {
        String value = environment.getProperty(prefix + "." + name);
        if (value != null) return value;
        String kebab = name.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
        return kebab.equals(name) ? null : environment.getProperty(prefix + "." + kebab);
    }
}
