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
    @DisplayName("MyBatis: a searched field called by a word of OGNL is read by index in a test, a bind and a list")
    public void aSearchedFieldCalledAsOgnlSays() throws Exception {
        String model = thing(
                "@editable @expose(20)",
                "in: int @s(eq) @column(in_count)",
                "not: string(20) @s(like) @column(not_text)",
                "gt: string(20) @s(eq) @column(gt_text)",
                "inner: int @s(eq)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            String xml = p.named("ThingRepository.xml");
            has(xml, "<if test=\"s['in'] != null\">AND t.in_count = #{s.in,jdbcType=INTEGER}</if>", "eq");
            has(xml, "<if test=\"@io.elasticore.springboot3.mapper.Words@hasText(s['not'])\">", "like");
            has(xml, "Rows@like(s['not'].trim(), ", "like");
            has(xml, "<if test=\"s.inner != null\">", "no word");
            assertFalse(xml.matches("(?s).*(test|value|collection)=\"[^\"]*\\bs\\.(in|not|gt)\\b.*"), xml);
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

    @Test
    @DisplayName("a field called by a word of the language stops the build, by the other language's it does not")
    public void aWordOfTheLanguage() throws Exception {
        String model = thing("@editable @expose(20)", "default: boolean", "object: string(20)", "record: string(20)")
                + "dto:\n  LooseDTO:\n    meta: dto\n    fields:\n      package: string(20)\n      when: string(20)\n";
        String[][] refused = {
            {"java", "default", "Java"}, {"kotlin", "object", "Kotlin"},
        };
        for (String[] r : refused) {
            try (GeneratedProject p = GeneratedProject.of("layered", r[0], "jpa", "3", "", model)) {
                assertEquals(1, p.code, p.log);
                String failures = p.failures.toString();
                has(
                        failures,
                        "[crm] Thing." + r[1] + ": " + r[1] + " is a word of " + r[2]
                                + ", and no field of a class can be called" + " that - give it another name; @column("
                                + r[1] + ") keeps the name of its column",
                        r[0]);
                has(failures, "[crm] LooseDTO.package: package is a word of " + r[2] + ", ", r[0]);
                assertEquals("java".equals(r[0]) ? 2 : 3, p.failures.size(), failures);
                assertFalse(failures.contains("record"), failures);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "jpa", "", thing("@editable @expose(20)", "object: string(20)"))) {
            has(p.file("Thing"), "private String object;", "java");
        }
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "kotlin", "jpa", "", thing("@editable @expose(20)", "default: string(20)"))) {
            has(p.file("Thing"), "var default: String?", "kotlin");
        }
    }

    /** What the model calls something, by a word of Java alone, of Kotlin alone or of both. */
    private static final String WORDS = String.join(
            "\n",
            "entity:",
            "  Loan:",
            "    meta: entity @root @expose(20) @factory(open, new)",
            "    fields:",
            "      loanId: long @id @sequence",
            "      size: Size @Embedded",
            "      state: Phase",
            "    states:",
            "      state:",
            "        initial: LENT",
            "        return: LENT -> BACK",
            "        goto: BACK -> LENT",
            "    commands:",
            "      switch:",
            "        when: date!",
            "        case: string(20)!",
            "  Size:",
            "    meta: entity @embeddable",
            "    fields:",
            "      long: int",
            "      object: int",
            "  record:",
            "    meta: entity @root",
            "    fields:",
            "      recordId: long @id",
            "enumeration:",
            "  Phase:",
            "    meta: enum",
            "    fields:",
            "      char: string",
            "    enum:",
            "      LENT: L",
            "      BACK: B",
            "      new: N",
            "      fun: F",
            "port:",
            "  StockPort:",
            "    meta: http @url(http://127.0.0.1)",
            "    methods:",
            "      import:",
            "        meta: method @get(/import)",
            "        params:",
            "          in: string",
            "          default: string",
            "        return: string",
            "repository:",
            "  Loan:",
            "    methods:",
            "      - id: findByLoanId",
            "        params:",
            "          super: long",
            "        return: List<Loan>",
            "");

    @Test
    @DisplayName(
            "so does a constant, a method, a parameter, a command, a class or a package called by one, each with its line")
    public void aWordOfTheLanguageAnywhere() throws Exception {
        String config = "  namespace:\n    port: io.acme.new.port\n";
        String[] ofBoth = {
            ":11: [crm] Loan states.state.return: return is a word of %s, and no command can be called that",
            ":49: [crm] repository Loan.findByLoanId.super: super is a word of %s, and no parameter of a method can be called that",
        };
        String[] ofJava = {
            ":3: [crm] Loan @factory(open, new).new: new is a word of Java, and no method can be called that",
            ":12: [crm] Loan states.state.goto: goto is a word of Java, and no command can be called that",
            ":14: [crm] Loan.switch: switch is a word of Java, and no command can be called that",
            ":16: [crm] LoanSwitchCommand.case: case is a word of Java, and no field of a class can be called that",
            ":20: [crm] Size.long: long is a word of Java, and no field of a class can be called that",
            ":22: [crm] record: record is a word of Java, and no class can be called that",
            ":30: [crm] Phase.char: char is a word of Java, and no field of a class can be called that",
            ":34: [crm] enum Phase.new: new is a word of Java, and no constant of an enumeration can be called that",
            ":40: [crm] StockPort.import: import is a word of Java, and no method can be called that",
            ":40: [crm] StockPort.import.default: default is a word of Java, and no parameter of a method can be called that",
            "[crm] namespace.port (io.acme.new.port): new is a word of Java, and no part of a package can be called that",
        };
        String[] ofKotlin = {
            ":15: [crm] LoanSwitchCommand.when: when is a word of Kotlin, and no field of a class can be called that",
            ":21: [crm] Size.object: object is a word of Kotlin, and no field of a class can be called that",
            ":35: [crm] enum Phase.fun: fun is a word of Kotlin, and no constant of an enumeration can be called that",
            ":40: [crm] StockPort.import.in: in is a word of Kotlin, and no parameter of a method can be called that",
        };
        for (String language : new String[] {"java", "kotlin"}) {
            boolean kotlin = "kotlin".equals(language);
            try (GeneratedProject p = GeneratedProject.of("hexagonal", language, "jpa", "3", config, WORDS)) {
                String failures = String.join("\n", p.failures);
                for (String said : ofBoth) has(failures, String.format(said, kotlin ? "Kotlin" : "Java"), language);
                for (String said : kotlin ? ofKotlin : ofJava) has(failures, said, language);
                assertEquals(
                        ofBoth.length + (kotlin ? ofKotlin : ofJava).length,
                        failures.split(" is a word of ").length - 1,
                        failures);
            }
        }
        // Without the domain rules there is no command and no factory, and what is not written is not refused.
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", WORDS)) {
            String failures = String.join("\n", p.failures);
            has(failures, "Loan states.state.return: return is a word of Java", "layered");
            assertFalse(failures.contains("Loan.switch") || failures.contains("@factory"), failures);
        }
    }

}
