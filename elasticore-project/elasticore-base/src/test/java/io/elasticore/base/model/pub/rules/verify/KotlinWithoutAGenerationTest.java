package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Kotlin is 3.0 code in every architecture, and a Kotlin build names no generation: the plugin passes its language alone.
 * What it gets is what output = 'v3' gives, file by file, for the model of elasticore-behavior.
 */
class KotlinWithoutAGenerationTest {

    private static final Path BEHAVIOR = Paths.get("../elasticore-behavior");

    private static BuiltProject project(String store, String architecture) throws IOException {
        BuiltProject p = new BuiltProject(architecture, "kotlin", store);
        copy(BEHAVIOR.resolve("blueprint"), p);
        if ("jpa".equals(store)) copy(BEHAVIOR.resolve("blueprint-many-searches"), p);
        return p;
    }

    /** As behavior.gradle does it: the store is written into each env.yml. */
    private static void copy(Path model, BuiltProject p) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.walk(model)) {
            files = all.filter(Files::isRegularFile).collect(Collectors.toList());
        }
        assertTrue(files.size() > 1, model + " holds no model");
        for (Path f : files) {
            String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            p.write("src/main/resources/blueprint/" + model.relativize(f), text.replace("@mode@", p.mode));
        }
    }

    @Test
    @DisplayName(
            "a Kotlin build that names no generation writes what output = 'v3' writes, in each store and architecture")
    void theSameFiles() throws Exception {
        for (String store : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                try (BuiltProject asItIs = project(store, architecture);
                        BuiltProject chosen = project(store, architecture).set("elasticore.rules.v3", "true")) {
                    asItIs.build();
                    chosen.build();
                    Map<String, String> files = asItIs.texts("src");
                    Map<String, String> expected = chosen.texts("src");
                    String where = store + ", " + architecture + ": ";
                    assertTrue(files.keySet().stream().anyMatch(f -> f.endsWith(".kt")), where + files.keySet());
                    assertEquals(expected.keySet(), files.keySet(), where);
                    for (String file : files.keySet()) assertEquals(expected.get(file), files.get(file), where + file);
                }
            }
        }
    }
}
