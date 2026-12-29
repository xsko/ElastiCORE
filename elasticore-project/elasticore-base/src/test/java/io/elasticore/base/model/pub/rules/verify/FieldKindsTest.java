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
    @DisplayName("a default of a decimal and of a biginteger is an object made as the language makes one")
    public void aDefaultThatIsAnObject() throws Exception {
        String model = thing(
                        "@editable @expose(20)",
                        "ratio: decimal(5.2)! @default(1.5)",
                        "none: decimal(5.2) @default(0)",
                        "huge: biginteger @default(9)",
                        "least: biginteger @default(-3)",
                        "said: biginteger @default(java.math.BigInteger.ONE)")
                + "dto:\n  AskedDTO:\n    meta: dto\n    fields:\n      ratio: decimal(5.2) @default(1.5)\n"
                + "      huge: biginteger @default(9)\n";
        for (String mode : MODES) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
                String entity = p.file("Thing");
                has(entity, "BigDecimal ratio = new BigDecimal(\"1.5\");", mode);
                has(entity, "BigDecimal none = BigDecimal.ZERO;", mode);
                has(entity, "BigInteger huge = new java.math.BigInteger(\"9\");", mode);
                has(entity, "BigInteger least = new java.math.BigInteger(\"-3\");", mode);
                has(entity, "BigInteger said = java.math.BigInteger.ONE;", mode);
                String dto = p.file("AskedDTO");
                has(dto, "ratio = new java.math.BigDecimal(\"1.5\");", mode);
                has(dto, "huge = new java.math.BigInteger(\"9\");", mode);
            }
            try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", mode, "", model)) {
                String entity = p.file("Thing");
                has(entity, "= BigDecimal(\"1.5\")", mode);
                has(entity, "= java.math.BigInteger(\"9\")", mode);
                String dto = p.file("AskedDTO");
                has(dto, "= java.math.BigDecimal(\"1.5\")", mode);
                has(dto, "= java.math.BigInteger(\"9\")", mode);
                assertFalse((entity + dto).contains("new BigDecimal"), mode + "\n" + entity + dto);
                assertFalse((entity + dto).contains("new java.math."), mode + "\n" + entity + dto);
            }
        }
    }

    @Test
    @DisplayName("such a default of a member's DTO is read by its root's mapper, and by the contract tests")
    public void aDefaultReadWithoutAFileOfItsOwn() throws Exception {
        String model = thing(
                        "@editable @expose(20)",
                        "ratio: decimal(5.2)! @default(1.5)",
                        "parts: List<Part> @OneToMany(mappedBy=\"thing\") @dtype(List<PartDTO>)")
                .replace(
                        "enumeration:",
                        "  Part:\n    meta: entity @aggregate(Thing)\n    fields:\n      partId: long @id @sequence\n"
                                + "      thing: Thing @ManyToOne\n      ratio: decimal(5.2)\n      huge: biginteger\n"
                                + "dto:\n  PartDTO:\n    meta: dto @template(Part)\n    fields:\n      partId: long\n"
                                + "      ratio: decimal(5.2)! @default(1.5)\n      huge: biginteger @default(9)\nenumeration:");
        for (String mode : MODES) {
            for (String architecture : new String[] {"layered", "ddd"}) {
                for (String language : new String[] {"java", "kotlin"}) {
                    try (GeneratedProject p =
                            GeneratedProject.ok(architecture, language, mode, "    testCode: \"contract\"\n", model)) {
                        String at = mode + " " + architecture + " " + language;
                        String mapper = p.file("CrmMapper");
                        String made = "kotlin".equals(language) ? "java.math." : "new java.math.";
                        has(mapper, made + "BigDecimal(\"1.5\")", at);
                        has(mapper, made + "BigInteger(\"9\")", at);
                        assertFalse("kotlin".equals(language) && mapper.contains("new java.math."), mapper);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName(
            "Java: a boolean @primitive of a DTO has the getter every generated class reads, and Lombok's beside it")
    public void aPrimitiveBooleanIsRead() throws Exception {
        String model = thing(
                        "@editable @expose(20)",
                        "active: boolean! @primitive",
                        "isBig: boolean! @primitive",
                        "count: int! @primitive",
                        "open: boolean")
                + "dto:\n  AskedDTO:\n    meta: dto\n    fields:\n      isActive: boolean @primitive\n"
                + "      active: boolean @primitive\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String dto = p.file("ThingDTO");
            has(dto, "private boolean active;", "java");
            has(dto, "public boolean getActive() {\n", "java");
            has(dto, "public boolean isActive() {\n", "java");
            has(dto, "public boolean getIsBig() {\n", "java");
            has(dto, "public void setIsBig(boolean isBig) {\n", "java");
            assertFalse(dto.contains(" isIsBig()") || dto.contains(" isBig()"), dto);
            // Nothing generated reads it: Lombok's isActive() and setActive(), its JSON's active, are there as before.
            String asked = p.file("AskedDTO");
            assertFalse(asked.contains("Active("), asked);
            has(asked, "private boolean isActive;", "java");
            assertFalse(dto.contains("getCount()"), dto);
            assertFalse(dto.contains("getOpen()"), dto);
            // The entity keeps the object, whose getter Lombok calls getActive.
            assertFalse(p.file("Thing").contains("getActive()"), p.file("Thing"));
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", model)) {
            assertFalse(p.file("ThingDTO").contains("getActive"), p.file("ThingDTO"));
        }
        // A command's parameters are read by the service.
        String command = thing("@expose(20)", "title: string(20)")
                .replace("enumeration:", "    commands:\n      mark:\n        flag: boolean! @primitive\nenumeration:");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", command)) {
            has(p.file("ThingMarkCommand"), "public boolean getFlag() {\n", "ddd");
            has(p.file("ThingCoreService"), ".getFlag()", "ddd");
        }
    }

    @Test
    @DisplayName("JPA: a bare @search is a pattern of a text alone; another value is compared as it is")
    public void aBareSearchOfNoText() throws Exception {
        String model = thing(
                "@editable @expose(20)",
                "title: string(20) @search",
                "count: int @search",
                "heldOn: date @search",
                "kind: Kind @search",
                "shown: Kind @dtype(String) @search",
                "price: money(10.2) @search");
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
                String mapper = p.file("CrmMapper");
                // A text, and the enumeration the search DTO declares as one.
                has(mapper, "sp=setSpec(sp, \"title\", ", language);
                has(mapper, "sp=setSpec(sp, \"shown\", ", language);
                for (String field : new String[] {"count", "heldOn", "kind", "price"}) {
                    assertFalse(
                            mapper.contains("setSpec(sp, \"" + field + "\""), language + " " + field + "\n" + mapper);
                    assertTrue(
                            java.util.regex.Pattern.compile(
                                            "c\\.equal\\(r\\.get(<[\\w.]+>)?\\(\"" + field + "\"\\)," + field)
                                    .matcher(mapper)
                                    .find(),
                            language + " " + field + "\n" + mapper);
                }
            }
        }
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

    private static final String VISITS = String.join(
            "\n",
            "entity:",
            "  Geo:",
            "    meta: entity @embeddable",
            "    fields:",
            "      lat: string(10)",
            "  Spot:",
            "    meta: entity @abstract",
            "    fields:",
            "      fee: decimal(12.5)",
            "  Site:",
            "    meta: entity @embeddable @extend(Spot)",
            "    fields:",
            "      city: string(30)%s",
            "  Fair:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      fairId: long @id @sequence",
            "      name: string(30)",
            "      home: Site @embedded(home)",
            "  Visit:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      visitId: long @id @sequence",
            "      fair: Fair @ManyToOne",
            "%s",
            "");

    @Test
    @DisplayName(
            "@snapshot takes a part of a value object, of one inside it too, and is null where the value is absent")
    public void aSnapshotOfAValuesPart() throws Exception {
        for (String mode : MODES) {
            // MyBatis keeps no value object inside a value object.
            boolean deep = !"mybatis".equals(mode);
            String model = String.format(
                    VISITS,
                    deep ? "\n      geo: Geo" : "",
                    "      name: string(30) @snapshot(fair.name)\n      fee: decimal(12.5) @snapshot(fair.home.fee)"
                            + (deep ? "\n      lat: string(10) @snapshot(fair.home.geo.lat)" : ""));
            for (String architecture : new String[] {"ddd", "hexagonal"}) {
                String at = mode + " " + architecture;
                try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", model)) {
                    String visit = p.file("Visit");
                    has(visit, "this.name = source.getName();", at);
                    has(visit, "this.fee = source.getHome() == null ? null : source.getHome().getFee();", at);
                    if (deep) {
                        has(
                                visit,
                                "this.lat = source.getHome() == null || source.getHome().getGeo() == null ? null"
                                        + " : source.getHome().getGeo().getLat();",
                                at);
                    }
                }
                try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", mode, "", model)) {
                    String visit = p.file("Visit");
                    has(visit, "this.name = source.name", at);
                    has(visit, "this.fee = source.home?.fee", at);
                    if (deep) has(visit, "this.lat = source.home?.geo?.lat", at);
                }
            }
        }
    }

    @Test
    @DisplayName("@snapshot of what is no field of the row is said, and the field is left as it is")
    public void aSnapshotOfNothing() throws Exception {
        String model = String.format(
                VISITS,
                "",
                "      a: string(30) @snapshot(fair.nome)\n      b: string(30) @snapshot(fair.home.cty)\n"
                        + "      c: string(30) @snapshot(fair.name.first)\n      d: string(30) @snapshot(fair.city)");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", model)) {
            String at = "[Crm] Visit.%s: @snapshot(%s): %s; it is left as it is.";
            has(p.log, String.format(at, "a", "fair.nome", "nome is no field of Fair"), "field");
            has(p.log, String.format(at, "b", "fair.home.cty", "cty is no field of Site"), "part");
            has(
                    p.log,
                    String.format(
                            at, "c", "fair.name.first", "name is no value object of Fair, whose parts could be taken"),
                    "no value object");
            has(p.log, String.format(at, "d", "fair.city", "city is no field of Fair"), "a part without its value");
            assertFalse(p.file("Visit").contains("source."), p.file("Visit"));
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

    @Test
    @DisplayName(
            "a constant Kotlin takes for a modifier is declared in backticks, and one every enumeration has is refused")
    public void aConstantCalledByAWordOfKotlin() throws Exception {
        // KotlinConstantNamesTest compiles them, and every other word.
        String model =
                "entity:\n  Loan:\n    meta: entity @root @editable @expose(20)\n    fields:\n      loanId: long @id\n"
                        + "      state: Phase @s(eq) @default(Phase.open)\nenumeration:\n  Phase:\n    meta: enum @db(code)\n    fields:\n"
                        + "      code: string(1) @code\n    enum:\n      open: O\n      value: V\n      get: G\n";
        for (String mode : MODES) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", mode, "", model)) {
                has(p.file("Phase"), "    `open`(\"O\")\n    ,`value`(\"V\")\n    ,get(\"G\");", mode);
                has(p.file("Loan"), "= Phase.open", mode);
            }
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
                has(p.file("Phase"), "    open(\"O\")\n    ,value(\"V\")\n    ,get(\"G\");", mode);
            }
        }
        String ofItsOwn = model + "      name: N\n      ordinal: R\n      entries: E\n";
        for (String springBoot : new String[] {"3", "4"}) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", springBoot, "", ofItsOwn)) {
                assertEquals(0, p.code, p.log);
            }
            try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", springBoot, "", ofItsOwn)) {
                assertEquals(1, p.code, p.log);
                String failures = String.join("\n", p.failures);
                String said = "[crm] enum Phase.%1$s: every enumeration of Kotlin has a member %1$s of its own, and no"
                        + " constant can be called that - give it another name";
                has(failures, ":16: " + String.format(said, "name"), springBoot);
                has(failures, ":17: " + String.format(said, "ordinal"), springBoot);
                // Kotlin 1.9 reads a constant called entries.
                assertEquals("4".equals(springBoot), failures.contains(String.format(said, "entries")), failures);
                assertEquals("4".equals(springBoot) ? 3 : 2, p.failures.size(), failures);
            }
        }
    }

    @Test
    @DisplayName("the same in Kotlin, and one that Kotlin 1.9 alone cannot have is a warning")
    public void aNameTheClassOfAKotlinEnumerationHas() throws Exception {
        String model = "enumeration:\n  Phase:\n    meta: enum @db(type) @json(type)\n    fields:\n"
                + "      type: string(5) @code\n      name: string\n    enum:\n      ONE: A,a\n";
        String constants = "      type: B,b\n      nameValue: C,c\n      Companion: D,d\n      EntityConverter: E,e\n"
                + "      CustomSerializer: F,f\n      JsonCreator: G,g\n      String: H,h\n      Phase: I,i\n"
                + "      ArrayList: J,j\n      TWO: K,k\n"
                + "      entries: L,l\n";
        String fields = "  Held:\n    meta: enum @db(code)\n    fields:\n      code: string\n      name: string\n"
                + "      nameValue: string\n      EntityConverter: string\n      String: string\n    enum:\n      ONE: A,b,c,d,e\n";
        String refused = " can be called that - give it another name";
        for (String springBoot : new String[] {"3", "4"}) {
            boolean four = "4".equals(springBoot);
            try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", springBoot, "", model)) {
                assertEquals(0, p.code, p.log);
                has(p.file("Phase"), "for (each in values()){", "if (each.type == type) return each");
                assertFalse(p.log.contains("does not compile with Kotlin"), p.log);
            }
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "kotlin", "jpa", springBoot, "", model + constants + fields)) {
                assertEquals(1, p.code, p.log);
                String failures = String.join("\n", p.failures);
                has(
                        failures,
                        ":9: [crm] enum Phase.type: the field type is called that in the class, and no constant"
                                + refused,
                        "");
                has(
                        failures,
                        "enum Phase.nameValue: the field name is called that in the class, and no constant" + refused,
                        "");
                has(
                        failures,
                        "enum Phase.Companion: its class has a Companion of its own, and no constant" + refused,
                        "");
                has(
                        failures,
                        "enum Phase.EntityConverter: its class has a EntityConverter of its own, and no constant"
                                + refused,
                        "");
                has(
                        failures,
                        "Held.nameValue: the field name is called that in the class, and no other field" + refused,
                        "");
                has(
                        failures,
                        "Held.EntityConverter: its class has a EntityConverter of its own, and no field" + refused,
                        "");
                // Spring Boot 4 reads the JSON without the two classes, by JsonCreator.
                assertEquals(!four, failures.contains("enum Phase.CustomSerializer: "), failures);
                assertEquals(four, failures.contains("enum Phase.JsonCreator: "), failures);
                // Kotlin 1.9 lets it be, Kotlin 2 does not: refused with Spring Boot 4, said with 3.
                assertEquals(four, failures.contains("enum Phase.entries: "), failures);
                assertEquals(!four, p.log.contains("does not compile with Kotlin 2 for this constant"), p.log);
                assertEquals(four ? 8 : 7, p.failures.size(), failures);
                for (String type : new String[] {"String", "Phase"}) {
                    String said = "enum Phase." + type + ": its class uses the type " + type;
                    assertEquals(!four, p.log.contains(said), p.log);
                    assertFalse(failures.contains(said), failures);
                }
                assertFalse(p.log.contains("Phase.ArrayList") || p.log.contains("Phase.TWO"), p.log);
            }
        }
    }

    @Test
    @DisplayName("a name an enumeration of Java has already is refused, and a field called type is read")
    public void aNameTheClassOfAnEnumerationHas() throws Exception {
        // EnumerationMembersTest compiles them, and every other name of the class.
        String model = "enumeration:\n  Phase:\n    meta: enum @db(type) @json(type)\n    fields:\n"
                + "      type: string(5) @code\n      declaringClass: string\n      JsonCreator: string\n    enum:\n"
                + "      type: A,a,b\n      JsonCreator: B,a,b\n      Companion: C,a,b\n"
                + "  Bare:\n    meta: enum\n    fields:\n      code: string\n      JsonCreator: string\n      allEnumInfo: string\n"
                + "    enum:\n      ONE: A,b,c\n"
                + "  Counted:\n    meta: enum @db(allEnumInfo)\n    fields:\n      allEnumInfo: string\n      Counted: string\n"
                + "    enum:\n      ONE: A,b\n";
        String refused = " can be called that - give it another name";
        for (String springBoot : new String[] {"3", "4"}) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", springBoot, "", model)) {
                assertEquals(1, p.code, p.log);
                String failures = String.join("\n", p.failures);
                has(
                        failures,
                        ":6: [crm] Phase.declaringClass: its class has a getDeclaringClass() of its own, and no field"
                                + refused,
                        "");
                has(failures, ":9: [crm] enum Phase.type: it has a field type, and no constant" + refused, "");
                has(
                        failures,
                        ":23: [crm] Counted.allEnumInfo: its class has a getAllEnumInfo() of its own, and no field"
                                + refused,
                        "");
                has(
                        failures,
                        ":24: [crm] Counted.Counted: its class uses the type Counted, and no field" + refused,
                        "");
                boolean four = "4".equals(springBoot);
                String type = "Phase.JsonCreator: its class uses the type JsonCreator, and no ";
                assertEquals(four, failures.contains(type + "field" + refused), failures);
                assertEquals(
                        !four,
                        failures.contains(":10: [crm] enum Phase.JsonCreator: it has a field JsonCreator") && !four,
                        failures);
                assertEquals(four ? 6 : 5, p.failures.size(), failures);
            }
        }
        String read =
                "enumeration:\n  Phase:\n    meta: enum @db(type) @json(type)\n    fields:\n      type: string(5) @code\n"
                        + "    enum:\n      ONE: A\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", read)) {
            has(p.file("Phase"), "for (Phase each : Phase.values())", "");
            has(p.file("Phase"), "if (each.type.equals(type)) return each;", "");
        }
    }

    @Test
    @DisplayName("a word is free where the build writes nothing of that name, as before")
    public void aWordNothingIsWrittenOf() throws Exception {
        String[][] runs = {
            // A lifecycle's moves are written for a root with a behaviour class, and layered for one with a service.
            {"layered", "java", "jpa", "", "", "return"},
            {"layered", "java", "mybatis", " @repository", "", "return"},
            {"ddd", "java", "jpa", " @editable @expose(20)", "", "return"},
            {"hexagonal", "java", "mongo", " @editable @expose(20)", "", "return"},
            {"ddd", "kotlin", "jpa", " @editable @expose(20)", "", "in"},
            // Nothing goes to a namespace of ports without a port, nor to one of enumerations without an enumeration.
            {"layered", "java", "jpa", " @editable @expose(20)", "    port: io.acme.interface.port\n", "back"},
            {"layered", "java", "jpa", " @editable @expose(20)", "    proto: io.acme.native.grpc\n", "back"},
        };
        for (String[] r : runs) {
            String model = String.join(
                    "\n",
                    "entity:",
                    "  Loan:",
                    "    meta: entity @root" + r[3],
                    "    fields:",
                    "      loanId: long @id @sequence",
                    "      state: Phase",
                    "    states:",
                    "      state:",
                    "        initial: LENT",
                    "        " + r[5] + ": LENT -> BACK",
                    "    commands:",
                    "      " + (r[3].contains("@editable") ? r[5] : "back") + ":",
                    // Taken out of the DTO: no field of it.
                    "dto:",
                    "  LoanDTO:",
                    "    meta: dto @template(Loan)",
                    "    fields:",
                    "      default: --",
                    "      object: --",
                    "enumeration:",
                    "  Phase:",
                    "    meta: enum",
                    "    fields:",
                    "      label: string",
                    "    enum:",
                    "      LENT: L",
                    "      BACK: B",
                    "");
            String config = r[4].isEmpty() ? "" : "  namespace:\n" + r[4];
            GeneratedProject.ok(r[0], r[1], r[2], config, model).close();
        }
        String none =
                "entity:\n  Loan:\n    meta: entity @root @editable @expose(20)\n    fields:\n      loanId: long @id\n";
        GeneratedProject.ok("layered", "java", "jpa", "  namespace:\n    enumeration: io.acme.crm.enum\n", none)
                .close();
    }

    /** Entities of ten searched fields each: with the key and the search of nothing, twelve conditions of a mapper. */
    private static String searched(int entities) {
        StringBuilder model = new StringBuilder("entity:\n");
        for (int i = 0; i < entities; i++) {
            model.append("  Item").append(i).append(":\n    meta: entity @root @editable @expose(20)\n    fields:\n");
            model.append("      itemId: long @id @sequence\n");
            for (int k = 0; k < 10; k++) model.append("      field").append(k).append(": int @s(eq)\n");
        }
        return model.toString();
    }

    @Test
    @DisplayName("JPA in Java: searches of more conditions than one class can hold are each in a class of their own")
    public void moreConditionsThanOneClassHolds() throws Exception {
        try (GeneratedProject few = GeneratedProject.ok("layered", "java", "jpa", "", searched(25));
                // An entity may have two search DTOs, and a search of each.
                GeneratedProject many = GeneratedProject.ok(
                        "layered",
                        "java",
                        "jpa",
                        "",
                        searched(26) + "dto:\n  Item3SrchDTO:\n    meta: dto @searchable(entity=Item3,pageSize=20)\n"
                                + "    fields:\n      field1: int @search(eq)\n      field9: int @search(eq)\n"
                                + "  Item3Query:\n    meta: dto @searchable(entity=Item3,pageSize=20)\n"
                                + "    fields:\n      field2: int @search(eq)\n")) {
            assertFalse(few.file("CrmMapper").contains("ToSpec"), "300 conditions stay in the mapper");
            String mapper = many.file("CrmMapper");
            has(
                    mapper,
                    "    public static Specification<Item3> toSpec(Item3SrchDTO searchDTO, Specification<Item3> sp){\n"
                            + "        return Item3SrchDTOToSpec.of(searchDTO, sp);\n    }\n",
                    "the search");
            has(
                    mapper,
                    "    private static final class Item4SrchDTOToSpec {\n"
                            + "        static Specification<Item4> of(Item4SrchDTO searchDTO, Specification<Item4> sp){\n"
                            + "            Long itemId = searchDTO.getItemId();\n"
                            + "            if(hasValue(itemId)){\n",
                    "its class");
            has(mapper, "    private static final class Item3QueryToSpec {\n", "the other search DTO's");
            has(
                    mapper,
                    "                sp = sp.and((r,q,c) -> c.equal(r.get(\"field9\"),field9));\n            }\n"
                            + "            return sp;\n        }\n    }\n",
                    "the end of it");
            assertEquals(27, mapper.split("ToSpec \\{", -1).length - 1, mapper);
        }
    }

    /** The domain that elasticore-behavior compiles with kotlinc and searches: it is counted here, so that it stays at the limit. */
    private static String yard() throws Exception {
        return new String(
                        java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                                "../elasticore-behavior/blueprint-many-searches/yard/model/lane.yml")),
                        java.nio.charset.StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
    }

    @Test
    @DisplayName("JPA in Kotlin: the same from 301 conditions on; 300 of the largest kind stay in the one mapper")
    public void moreConditionsThanOneKotlinClassHolds() throws Exception {
        String lambda = "Specification<\\w+> \\{ ";
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            try (GeneratedProject few = GeneratedProject.ok(architecture, "kotlin", "jpa", "", yard());
                    GeneratedProject many = GeneratedProject.ok(
                            architecture, "kotlin", "jpa", "", yard() + "      last: int @search(eq)\n")) {
                String one = few.file("CrmMapper");
                assertEquals(300, one.split(lambda, -1).length - 1);
                // No search keeps more than two values, and a range writes two conditions of one value beside it.
                assertEquals(6 * 16, one.split("c\\.between\\(", -1).length - 1);
                assertFalse(one.contains("ToSpec"), "300 conditions stay in the mapper");
                has(
                        one,
                        "    fun toSpec(searchDTO: Lane4SrchDTO, spec: Specification<Lane4>): Specification<Lane4> {\n"
                                + "        var sp = spec\n",
                        "as it was");
                String mapper = many.file("CrmMapper");
                assertEquals(301, mapper.split(lambda, -1).length - 1);
                has(
                        mapper,
                        "    fun toSpec(searchDTO: Lane4SrchDTO, spec: Specification<Lane4>): Specification<Lane4> {\n"
                                + "        return Lane4SrchDTOToSpec.of(searchDTO, spec)\n    }\n",
                        "the search");
                has(
                        mapper,
                        "    private object Lane4SrchDTOToSpec {\n"
                                + "        fun of(searchDTO: Lane4SrchDTO, spec: Specification<Lane4>): Specification<Lane4> {\n"
                                + "            var sp = spec\n",
                        "its object");
                assertEquals(6, mapper.split("ToSpec \\{", -1).length - 1, mapper);
            }
        }
    }

    /** An aggregate, its list as said, and what stands below them. */
    private static String basket(String meta, String lines, String more) {
        return "entity:\n  Basket:\n    meta: entity @root " + meta
                + "\n    fields:\n      basketId: long @id @sequence\n"
                + "      label: string(20)\n" + lines
                + "  Line:\n    meta: entity @aggregate(Basket) @dto\n    fields:\n"
                + "      lineId: long @id @sequence\n      basket: Basket @ManyToOne\n      count: int\n" + more;
    }

    @Test
    @DisplayName("a declared search DTO without a page size has the one of @expose, which its service pages by")
    public void aDeclaredSearchDtoWithoutAPageSize() throws Exception {
        String declared = "dto:\n  BasketSrchDTO:\n    meta: dto @searchable(entity=Basket)\n    fields:\n"
                + "      label: string(20) @search(like)\n";
        String[][] sizes = {
            {"@editable @expose", "20"},
            {"@editable @expose(30)", "30"},
            {"@editable @expose(50, methods=\"read,search\")", "50"},
            {"@editable @expose(pageSize=40, methods=\"read,search\")", "40"},
            {"@editable @service", "20"}
        };
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String[] size : sizes) {
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", "java", mode, "", basket(size[0], "", declared))) {
                    assertTrue(
                            p.file("BasketCoreService").contains("getPageable()"), mode + p.file("BasketCoreService"));
                    has(p.file("BasketSrchDTO"), "int pageSize=" + size[1] + ";", mode + " " + size[0]);
                }
            }
            try (GeneratedProject p =
                    GeneratedProject.ok("hexagonal", "kotlin", mode, "", basket(sizes[1][0], "", declared))) {
                assertTrue(p.file("BasketSrchDTO").matches("(?s).*pageSize: Int = 30\\b.*"), p.file("BasketSrchDTO"));
            }
        }
        // One its service does not search by has none, as before; nor has it in the 2.x-compatible output.
        String other = declared.replace("BasketSrchDTO", "BasketFindDTO");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", basket(sizes[0][0], "", other))) {
            assertFalse(p.file("BasketFindDTO").contains("pageSize"), p.file("BasketFindDTO"));
        }
        try (GeneratedProject p = GeneratedProject.twoX("jpa", "", basket(sizes[0][0], "", declared))) {
            assertFalse(p.file("BasketSrchDTO").contains("pageSize"), p.file("BasketSrchDTO"));
        }
    }

    @Test
    @DisplayName("a list of members whose @dtype is the entity itself is written by no request, and that is said")
    public void aListOfTheEntityItself() throws Exception {
        String lines = "      lines: List<Line> @OneToMany(mappedBy=\"basket\") @dtype(List<Line>)\n";
        String said = "Basket.lines: @dtype(List<Line>) is the entity itself and not a DTO";
        String[][] all = {
            {"ddd", "jpa"},
            {"hexagonal", "jpa"},
            {"layered", "mybatis"},
            {"ddd", "mybatis"},
            {"layered", "mongo"},
            {"ddd", "mongo"}
        };
        for (String[] each : all) {
            for (String language : new String[] {"java", "kotlin"}) {
                String at = String.join(" ", each) + " " + language;
                try (GeneratedProject p =
                        GeneratedProject.ok(each[0], language, each[1], "", basket("@editable @expose", lines, ""))) {
                    String mapper = p.file("CrmMapper");
                    assertFalse(mapper.contains("memberOf(") || mapper.matches("(?s).*[sS]etLines.*"), at + mapper);
                    has(p.log, said, at);
                }
                try (GeneratedProject p = GeneratedProject.ok(
                        each[0],
                        language,
                        each[1],
                        "",
                        basket("@editable @expose", lines.replace("List<Line>)", "List<LineDTO>)"), ""))) {
                    assertFalse(p.log.contains(said), at);
                    has(p.file("CrmMapper"), "memberOf(", at);
                }
            }
        }
    }

    private static final String ORDERS = String.join(
            "\n",
            "entity:",
            "  Person:",
            "    meta: entity @root @editable @dto @expose(20)",
            "    fields:",
            "      personId: long @id @sequence",
            "      name: string(40)",
            "  Place:",
            "    meta: entity @embeddable",
            "    fields:",
            "      city: string(20)",
            "  Purchase:",
            "    meta: entity @root @editable @dto @expose(20)",
            "    fields:",
            "      purchaseId: long @id @sequence",
            "      person: Person @ManyToOne%s",
            "      shipTo: Place @Embedded",
            "      memo: string(20)",
            "dto:",
            "  PurchaseSrchDTO:",
            "    meta: dto @searchable(entity=Purchase, pageSize=20)",
            "    fields:",
            "      note: string(10)",
            "");

    @Test
    @DisplayName(
            "MyBatis and MongoDB: a declared search DTO of an @dto entity builds, without the rows nobody searches by")
    public void aRelationNobodySearches() throws Exception {
        for (String mode : new String[] {"mybatis", "mongo"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String at = mode + " " + language;
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", language, mode, "", String.format(ORDERS, ""))) {
                    String srch = p.file("PurchaseSrchDTO");
                    has(srch, "memo", at);
                    assertFalse(
                            srch.matches("(?s).*(Person person|Place shipTo|var person|var shipTo).*"),
                            at + "\n" + srch);
                    assertFalse(p.log.contains("Purchase.person"), p.log);
                }
            }
            // Written by the developer, it still stops the build - and says what to write instead.
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "java", mode, "3", "", String.format(ORDERS, " @s(eq)"))) {
                assertEquals(1, p.code, p.log);
                has(
                        p.failures.toString(),
                        ", such as its key: declare personPersonId in the search DTO with @search(eq) @ref(person.personId)",
                        mode);
            }
            try (GeneratedProject p = GeneratedProject.ok(
                    "layered",
                    "java",
                    mode,
                    "",
                    String.format(ORDERS, "")
                            .replace(
                                    "      note: string(10)\n",
                                    "      personPersonId: long @search(eq) @ref(person.personId)\n"))) {
                has(p.file("PurchaseSrchDTO"), "Long personPersonId;", mode);
            }
        }
        // JPA compares a row with a row: the search DTO keeps both, as 2.x's.
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", String.format(ORDERS, ""))) {
            has(p.file("PurchaseSrchDTO"), "private Person person;", "jpa");
            has(p.file("PurchaseSrchDTO"), "private Place shipTo;", "jpa");
        }
    }

    @Test
    @DisplayName("a query of no table is read: SELECT 1, or a sequence's next value")
    public void aQueryOfNoTable() throws Exception {
        String model = thing("@editable @expose(20)", "title: string(20)")
                + String.join(
                        "\n",
                        "repository:",
                        "  Thing:",
                        "    methods:",
                        "      - id: ready",
                        "        return: long",
                        "        query: \"SELECT 1\"",
                        "        nativeQuery: true",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            has(p.file("ThingRepository"), "SELECT 1", "jpa");
        }
    }

    @Test
    @DisplayName("a SELECT the parser gives up on answers rows; what changes them is told by its first word too")
    public void aSelectTheParserCannotRead() throws Exception {
        String lock = "FROM thing WHERE title = :title FOR UPDATE SKIP LOCKED";
        String model = thing("@editable @expose(20)", "title: string(20)")
                + String.join(
                        "\n",
                        "repository:",
                        "  Thing:",
                        "    methods:",
                        query("next", "List<Thing>", "/* +hint */ SELECT * " + lock),
                        query("nextOnes", null, "SELECT * " + lock),
                        query("nextId", "long", "-- the oldest\\nSELECT thing_id " + lock),
                        query(
                                "chosen",
                                "List<Thing>",
                                "WITH merge AS (DELETE FROM x), b(i) AS (SELECT 1) SELECT * " + lock),
                        query(
                                "taken",
                                "int",
                                "WITH a AS (SELECT 1 " + lock + ") UPDATE thing SET title = 'x' WHERE title = :title"
                                        + " AND thing_id IN (SELECT * FROM a)"),
                        "");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String arch : new String[] {"layered", "ddd"}) {
                for (String lang : new String[] {"java", "kotlin"}) {
                    try (GeneratedProject p = GeneratedProject.ok(arch, lang, mode, "", model)) {
                        String at = mode + " " + arch + " " + lang;
                        if ("mybatis".equals(mode)) {
                            String xml = p.named("ThingRepository.xml");
                            for (String id : new String[] {"nextRows", "nextOnesRows", "nextId", "chosenRows"}) {
                                has(xml, "<select id=\"" + id + "\"", at);
                            }
                            has(xml, "<update id=\"taken\"", at);
                            continue;
                        }
                        String repository = p.file("ThingRepository");
                        assertEquals(
                                1,
                                repository.split("@org.springframework.data.jpa.repository.Modifying").length - 1,
                                at);
                        assertEquals(1, repository.split("@jakarta.transaction.Transactional").length - 1, at);
                        String taken = repository.substring(repository.indexOf("Modifying"));
                        assertTrue(taken.contains("taken(") && !taken.contains("chosen("), at + "\n" + repository);
                        boolean kt = "kotlin".equals(lang);
                        has(
                                repository,
                                kt
                                        ? "fun nextOnes(@Param(\"title\") title: String): List<Thing>"
                                        : "List<Thing> nextOnes(@Param(\"title\") String title)",
                                at);
                        has(repository, kt ? "import org" : "import java.util.List;", at);
                    }
                }
            }
        }
    }

    private static String query(String id, String answers, String sql) {
        return "      - id: " + id + "\n        params:\n          title: string\n"
                + (answers == null ? "" : "        return: " + answers + "\n")
                + "        nativeQuery: true\n        query: \"" + sql + "\"";
    }
}
