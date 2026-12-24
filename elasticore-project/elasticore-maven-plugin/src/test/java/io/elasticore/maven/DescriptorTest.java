package io.elasticore.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.plugin.Mojo;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.Parameter;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugin.descriptor.PluginDescriptorBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** META-INF/maven/plugin.xml, which is written by hand, against the classes it describes and the Gradle plugin's settings. */
class DescriptorTest {

    /** What a pom.xml has besides the settings of elasticore { }: Maven's own, and what a Gradle task takes itself. */
    private static final Set<String> NOT_SETTINGS =
            Set.of("project", "session", "execution", "skip", "systemProperties");

    private static PluginDescriptor descriptor() throws Exception {
        try (InputStreamReader in = new InputStreamReader(
                DescriptorTest.class.getResourceAsStream("/META-INF/maven/plugin.xml"), StandardCharsets.UTF_8)) {
            return new PluginDescriptorBuilder().build(in);
        }
    }

    @Test
    @DisplayName("each goal has its class, its phase and the same parameters")
    void theGoals() throws Exception {
        PluginDescriptor plugin = descriptor();
        assertEquals("elasticore", plugin.getGoalPrefix());
        assertEquals("io.elasticore:elasticore-maven-plugin", plugin.getPluginLookupKey());
        assertEquals(System.getProperty("elasticore.it.version"), plugin.getVersion());

        Map<String, String> phases = new TreeMap<>();
        for (MojoDescriptor mojo : plugin.getMojos()) {
            Class<?> type = Class.forName(mojo.getImplementation());
            assertTrue(Mojo.class.isAssignableFrom(type), type + " is no goal");
            assertTrue(mojo.isThreadSafe(), mojo.getGoal());
            phases.put(mojo.getGoal(), String.valueOf(mojo.getPhase()));

            Map<String, String> fields = new TreeMap<>();
            for (Class<?> c = ElasticoreMojo.class; c != Object.class; c = c.getSuperclass()) {
                if (!c.getPackage().equals(ElasticoreMojo.class.getPackage())) continue;
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()))
                        fields.put(f.getName(), f.getType().getName());
                }
            }
            Map<String, String> parameters = new TreeMap<>();
            for (Parameter p : mojo.getParameters()) parameters.put(p.getName(), p.getType());
            assertEquals(fields, parameters, mojo.getGoal());
            // Maven fills the first field of the name it meets on its way up from the goal's class.
            for (Class<?> c = type; c != ElasticoreMojo.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    assertFalse(parameters.containsKey(f.getName()), c + "." + f.getName() + " hides the parameter");
                }
            }
        }
        assertEquals(
                Map.of(
                        "generate", "generate-sources",
                        "graphql", "process-classes",
                        "ts", "generate-sources",
                        "ddl", "generate-sources",
                        "validate", "validate",
                        "migration-check", "null"),
                phases);
        assertEquals("runtime", plugin.getMojo("graphql").getDependencyResolutionRequired());
    }

    @Test
    @DisplayName("the settings are those of the Gradle plugin's elasticore { }, by the same names")
    void theSettingsAreTheGradlePluginsOwn() throws Exception {
        Set<String> settings = new TreeSet<>();
        for (Parameter p : descriptor().getMojo("generate").getParameters()) {
            if (!NOT_SETTINGS.contains(p.getName())) settings.add(p.getName());
        }
        assertEquals(
                settingsOf("ElastiCoreExtension"),
                settings,
                "a setting of one plugin only - add it to the other: a field of ElasticoreMojo, src/main/plugin"
                        + "/parameters.xml, and what it means in BuildSettings");

        assertEquals(settingsOf("DdlSpec"), fieldsOf(Ddl.class));
        assertEquals(settingsOf("NamingSpec"), fieldsOf(Naming.class));
    }

    private static Set<String> fieldsOf(Class<?> type) {
        Set<String> names = new TreeSet<>();
        for (Field f : type.getDeclaredFields()) names.add(f.getName());
        return names;
    }

    /** The properties a type of the Gradle plugin declares, read off its source: its classes are another build's. */
    private static Set<String> settingsOf(String type) throws Exception {
        Path source = Path.of("..", "elasticore-gradle-plugin/src/main/java/io/elasticore/gradle", type + ".java");
        Matcher getter = Pattern.compile("public abstract \\S+(?:<[^;(]*>)? get(\\w+)\\(\\);")
                .matcher(new String(Files.readAllBytes(source), StandardCharsets.UTF_8));
        List<String> found = new ArrayList<>();
        while (getter.find()) {
            String name = getter.group(1);
            found.add(Character.toLowerCase(name.charAt(0)) + name.substring(1));
        }
        assertTrue(found.size() > 3, "no setting found in " + source);
        return new TreeSet<>(found);
    }
}
