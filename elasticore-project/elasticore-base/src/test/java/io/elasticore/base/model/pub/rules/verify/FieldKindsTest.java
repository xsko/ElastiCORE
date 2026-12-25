package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Lines of a field's own type and name that did not compile: a default, a getter, a search, an event, a word of the language. */
public class FieldKindsTest {

    private static final String[] MODES = {"jpa", "mybatis", "mongo"};

    private static String thing(String meta, String... fields) {
        StringBuilder model =
                new StringBuilder("entity:\n  Thing:\n    meta: entity @root " + meta + "\n    fields:\n");
        model.append("      thingId: int @id @sequence\n");
        for (String field : fields) model.append("      ").append(field).append('\n');
        return model
                + "enumeration:\n  Kind:\n    meta: enum @db(code) @json(code)\n    fields:\n      code: string(1) @code\n"
                + "    enum:\n      WOOD: W\n      IRON: I\n";
    }

    private static void has(String text, String line, String at) {
        assertTrue(text.contains(line), at + ": " + line + "\n" + text);
    }

    @Test
    @DisplayName("Kotlin: an event and a factory name an int as Kotlin does")
    public void anEventAndAFactoryOfAnInt() throws Exception {
        String model = thing("@factory(open) @expose(20) @event(Made(count))", "count: int! @editable", "on: boolean!");
        for (String mode : MODES) {
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", mode, "", model)) {
                String event = p.file("ThingMadeEvent");
                has(event, "val thingId: Int?,", mode);
                has(event, "val count: Int?,", mode);
                String factory = p.file("ThingFactory");
                has(factory, "count: Int", mode);
                assertFalse((event + factory).contains("Integer"), mode + "\n" + event + factory);
            }
        }
    }

    @Test
    @DisplayName("an event compares its own o and other, and has one occurredOn")
    public void anEventOfFieldsCalledAsItsOwn() throws Exception {
        String model = thing(
                "@expose(20) @event(Made(o, other, note, occurredOn))",
                "o: string(20)",
                "other: string(20)",
                "note: string(20)",
                "occurredOn: datetime");
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("ddd", language, "jpa", "", model)) {
                String event = p.file("ThingMadeEvent");
                assertFalse(
                        event.matches("(?s).*(LocalDateTime occurredOn|occurredOn: java.time.LocalDateTime).*"), event);
                if ("kotlin".equals(language)) continue;
                // Said once a JVM.
                has(
                        p.log,
                        "[Crm] Thing.@event(Made(...)): 'occurredOn' is what every event calls the moment it was raised; give the"
                                + " field another name",
                        language);
                has(event, "java.util.Objects.equals(this.o, other.o) && ", language);
                has(event, "java.util.Objects.equals(this.other, other.other) && ", language);
                has(event, "java.util.Objects.equals(note, other.note) && ", language);
            }
        }
    }

}
