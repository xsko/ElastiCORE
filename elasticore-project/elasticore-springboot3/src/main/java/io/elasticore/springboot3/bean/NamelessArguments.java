package io.elasticore.springboot3.bean;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The arguments of a port method whose class was compiled without its parameter names ({@code -parameters}): they are
 * called arg0, arg1. A statement that asks for one by its name (:code) used to get null, so a query found nothing and an
 * update changed no row, without a word. It is refused; a statement that asks for no name, or for :arg0, runs.
 */
public final class NamelessArguments extends HashMap<String, Object> {

    private static final long serialVersionUID = 1L;

    private static final Pattern TEXT = Pattern.compile("'(?:[^']|'')*'");

    private final String method;

    public NamelessArguments(Method method) {
        this.method = method.getDeclaringClass().getName() + "." + method.getName();
    }

    /** Refuses the names the pattern finds in the statement, or a part of it, where the input has none of that name. */
    static void refuse(Object input, String statement, Pattern names) {
        if (!(input instanceof NamelessArguments arguments)) return;
        Matcher m = names.matcher(TEXT.matcher(statement).replaceAll("''"));
        while (m.find()) {
            String name = m.group(1);
            if (!Character.isJavaIdentifierStart(name.charAt(0)) || arguments.containsKey(name)) continue;
            throw new IllegalStateException("The SQL of " + arguments.method + " asks for \"" + name
                    + "\", and the class has not kept the names of its parameters: compile it with -parameters"
                    + " (Kotlin: -java-parameters), as the Gradle and Maven plugins of Spring Boot do");
        }
    }
}
