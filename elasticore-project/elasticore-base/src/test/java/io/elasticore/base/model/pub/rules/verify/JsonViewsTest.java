package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.base.JsonViews;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@code @view} is in force wherever {@code @jsonview} is written - on the entity's meta line or the DTO's, not only in
 * env.yml - and needs no Jackson setting: a field without the read view is WRITE_ONLY, so no answer has it, and the
 * controllers and GraphQL mutations take out of a request what the operation does not read. That the generated code
 * does it is the samples' (InviteViewApiTest, VisitorViewTest, over HTTP).
 */
public class JsonViewsTest {

    private static final String HIDDEN = "@JsonProperty(access=JsonProperty.Access.WRITE_ONLY)";

    private static final String GRAPHQL = "    graphql:\n      enable: true\n";

    private static String model(String entityMeta, String dto) {
        return String.join(
                "\n",
                "entity:",
                "  Team:",
                "    meta: entity @expose(20)" + (entityMeta.contains("@root") ? " @root @editable" : ""),
                "    fields:",
                "      teamId: long @id @sequence",
                "      title:  string(50)",
                "",
                "  Badge:",
                "    meta: entity @expose(20) " + entityMeta,
                "    fields:",
                "      badgeId: long @id @sequence @view(read)",
                "      version: long @jpa:Version @view(read)",
                "      name:    string(50)!",
                "      pin:     string(6) @view(create)",
                "      grade:   string(10)! @notblank @view(update,read)",
                "      note:    string(50) @view(cu)",
                "      score:   int @view(r)",
                "      team:    Team @ManyToOne @view(create,update)",
                dto,
                "");
    }

    // ---- what @view may say ---------------------------------------------------

    @Test
    public void aNameIsAViewAndSoIsItsFirstLetter() {
        assertEquals("[Views.Create]", String.valueOf(JsonViews.named("create")));
        assertEquals("[Views.Read]", String.valueOf(JsonViews.named("read")));
        assertEquals("[Views.Update]", String.valueOf(JsonViews.named("Update")));
        assertEquals("[Views.Create, Views.Read, Views.Update]", String.valueOf(JsonViews.named("cru")));
        assertEquals("[Views.Update, Views.Create]", String.valueOf(JsonViews.named("update, c")));
        assertEquals("[Views.Create, Views.Read]", String.valueOf(JsonViews.named("\"create,read\"")));
        for (String none :
                new String[] {null, "", " ", "admin", "creat", "create,", "create,admin", "cx", "create read"})
            assertNull(JsonViews.named(none), none);
    }

    @Test
    public void aValueThatNamesNoViewStopsTheBuild() throws Exception {
        for (String view : new String[] {"@view(admin)", "@view(create,admin)", "@view"}) {
            String model = model("@jsonview", "").replace("@view(create)\n", view + "\n");
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
                assertEquals(1, p.code, p.log);
                assertEquals(1, p.failures.size(), p.failures.toString());
                String said = p.failures.get(0);
                assertTrue(said.contains("Badge.pin: " + view + " names no view"), said);
                assertTrue(said.contains("@view(create)") && said.contains("@access(admin)"), said);
            }
        }
    }

    /** Off, a @view does nothing: said, unless the model turns the views off in so many words. */
    @Test
    public void aViewWithTheViewsOffIsSaid() throws Exception {
        String said = "[Crm] BadgeDTO: the @view of its fields is not in force";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("", ""))) {
            assertTrue(p.log.contains(said), p.log);
            assertFalse(p.file("BadgeDTO").contains("JsonView"));
            assertFalse(p.file("BadgeDTO").contains("WRITE_ONLY"));
            assertFalse(p.file("BadgeController").contains("View"));
            assertNull(p.file("Views"));
        }
        for (String[] off : new String[][] {{"@jsonview(false)", ""}, {"", "    jsonview: false\n"}}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", off[1], model(off[0], ""))) {
                assertFalse(p.log.contains(said), p.log);
            }
        }
    }

    // ---- the entity's or the DTO's meta line ------------------------------------

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "layered,kotlin,mybatis",
        "ddd,java,mybatis",
        "hexagonal,java,mybatis",
        "hexagonal,kotlin,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mongo",
        "ddd,java,mongo",
        "hexagonal,java,mongo",
        "hexagonal,kotlin,mongo"
    })
    public void aFieldWithoutTheReadViewIsInNoAnswerAndARequestIsReadByItsOperation(
            String architecture, String language, String mode) throws Exception {
        boolean domain = !architecture.equals("layered");
        boolean kotlin = language.equals("kotlin");
        String meta = "@jsonview" + (domain ? " @root @editable" : "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, GRAPHQL, model(meta, ""))) {
            for (String field : new String[] {"pin", "note"})
                assertTrue(p.annotations("BadgeDTO", field).contains(HIDDEN), field);
            // The relation's word is its key's too, and its nested DTO's: one says as much as the other.
            assertTrue(
                    p.annotations("BadgeDTO", domain ? "teamId" : "teamTeamId").contains(HIDDEN));
            if (p.file("BadgeDTO").contains("TeamDTO team"))
                assertTrue(p.annotations("BadgeDTO", "team").contains(HIDDEN));
            for (String field : new String[] {"badgeId", "version", "name", "grade", "score"})
                assertFalse(p.annotations("BadgeDTO", field).contains(HIDDEN), field);

            String classOf = kotlin ? "::class" : ".class";
            assertTrue(p.annotations("BadgeDTO", "pin").contains("@JsonView(Views.Create" + classOf + ")"));
            // The key an update finds the row by, and the version it compares: read by an update whatever they say.
            for (String field : new String[] {"badgeId", "version"}) {
                String line = String.join(" ", p.annotations("BadgeDTO", field));
                assertTrue(line.contains("Views.Update" + classOf) && line.contains("Views.Read" + classOf), line);
                assertFalse(line.contains("Views.Create"), line);
            }
            // What a create does not read, it is not refused for.
            String grade = String.join(" ", p.annotations("BadgeDTO", "grade"));
            assertFalse(grade.contains("@NotNull") || grade.contains("@NotBlank"), grade);
            assertTrue(p.annotations("BadgeDTO", "name").contains("@NotNull"));

            String controller = p.file("BadgeController");
            String view = kotlin ? "::class.java)" : ".class)";
            assertTrue(controller.contains("Service.save(RequestView.of(inputDto, Views.Create" + view), controller);
            assertTrue(controller.contains("Service.update(RequestView.of(updateDto, Views.Update" + view), controller);
            assertTrue(
                    controller.contains("Service.batchUpdate(RequestView.of(updateDtoList, Views.Update" + view),
                    controller);
            // No view on a method: with Spring Boot's setting it would empty the pages and the nested DTOs.
            assertFalse(controller.contains("@JsonView"), controller);

            String graphql = p.file("BadgeGraphQlController");
            assertTrue(graphql.contains("service.save(RequestView.of(input, Views.Create" + view), graphql);
            assertTrue(graphql.contains("service.update(RequestView.of(input, Views.Update" + view), graphql);

            // The entity beside it says nothing, and has nothing.
            assertFalse(p.file("TeamDTO").contains("JsonView"));
            assertFalse(p.file("TeamController").contains("View"));
            assertFalse(p.file("TeamGraphQlController").contains("RequestView"));
        }
    }

    /** On the DTO's meta line alone, the Views class the DTO names is written too; before, it did not compile. */
    @Test
    public void aDtoMayTurnTheViewsOnByItself() throws Exception {
        String dto = "dto:\n  BadgeDTO:\n    meta: dto @template(Badge) @jsonview\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("", dto))) {
            assertNotNull(p.file("Views"));
            assertTrue(p.annotations("BadgeDTO", "pin").contains(HIDDEN));
            assertTrue(p.file("BadgeController").contains("RequestView.of(updateDto, Views.Update.class)"));
        }
    }

    /** A DTO written over the entity's: its fields without a @view of their own have the entity's, and so its @jsonview. */
    @Test
    public void whatTheEntitySaysHoldsInADtoDeclaredOverIt() throws Exception {
        String dto = String.join(
                "\n",
                "dto:",
                "  BadgeDTO:",
                "    meta: dto @template(Badge)",
                "    fields:",
                "      pin:   string(6)! @length(min=4)",
                "      code:  string(6) @ref(pin)",
                "      score: int @view(cru)",
                "  BadgeRowDTO:",
                "    meta: dto @template(Badge) @searchResult(Badge)",
                "  BadgeOpenDTO:",
                "    meta: dto @template(Badge) @jsonview(false)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("@jsonview", dto))) {
            assertTrue(p.annotations("BadgeDTO", "pin").contains(HIDDEN));
            assertTrue(p.annotations("BadgeDTO", "pin").contains("@NotNull"));
            assertTrue(p.annotations("BadgeDTO", "code").contains(HIDDEN));
            assertTrue(String.join(" ", p.annotations("BadgeDTO", "score")).contains("Views.Update.class"));
            // What a search answers with.
            assertTrue(p.annotations("BadgeRowDTO", "pin").contains(HIDDEN));
            assertFalse(p.file("BadgeOpenDTO").contains("WRITE_ONLY"));

            String sortable = p.file("BadgeSrchDTO");
            assertFalse(sortable.contains("\"pin\""), sortable);
            assertFalse(sortable.contains("\"note\""), sortable);
            assertTrue(sortable.contains("\"grade\"") && sortable.contains("\"score\""), sortable);
            // Nor is it searched by a pattern: the DTO's field says nothing of it, the entity's does.
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("setSpec(sp, \"name\""), mapper);
            assertFalse(mapper.contains("setSpec(sp, \"pin\""), mapper);
        }
    }

    /** The auto mode, on the meta line: the version is read by an update, or a stale one would overwrite. */
    @Test
    public void theAutoModeReadsTheVersionOnAnUpdate() throws Exception {
        String model = model("@jsonview(auto)", "")
                .replaceAll(" @view\\([a-z,]*\\)", "")
                .replace("score:   int", "score:   int @updatable(false)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertEquals(
                    Arrays.asList("@JsonView({Views.Update.class, Views.Read.class})"),
                    p.annotations("BadgeDTO", "version"));
            assertEquals(
                    Arrays.asList("@JsonView({Views.Create.class, Views.Read.class})"),
                    p.annotations("BadgeDTO", "score"));
            assertFalse(p.file("BadgeDTO").contains("WRITE_ONLY"));
        }
    }

    /** A key the request gives is read by a create too, whatever its @view says: nothing else makes one. */
    @Test
    public void aKeyNothingGeneratesIsReadByACreate() throws Exception {
        String model = model("@jsonview", "").replace("long @id @sequence @view(read)", "string(10) @id @view(read)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertEquals(
                    "@JsonView({Views.Create.class, Views.Update.class, Views.Read.class})",
                    String.join(" ", p.annotations("BadgeDTO", "badgeId")).replaceAll("^.*(@JsonView)", "$1"));
        }
    }

    /** env.yml's views stay on the controller as they were; the DTO hides by itself there too, for GraphQL and commands. */
    @Test
    public void theViewsOfEnvYmlStayOnTheController() throws Exception {
        String config = "    jsonview: true\n" + GRAPHQL;
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", config, model("", ""))) {
            String controller = p.file("BadgeController");
            assertTrue(controller.contains("public BadgeDTO create(@JsonView(Views.Create.class) @Valid"), controller);
            assertTrue(controller.contains("    @JsonView(Views.Read.class)\n    @GetMapping"), controller);
            assertFalse(controller.contains("RequestView"), controller);
            assertTrue(p.annotations("BadgeDTO", "pin").contains(HIDDEN));
            assertTrue(p.file("BadgeGraphQlController").contains("RequestView.of(input, Views.Update.class)"));
        }
    }

    /** With members an update's request is read by RequestView there too: Jackson would drop what a new one says. */
    @Test
    public void anUpdateWithMembersIsNotReadByTheViewsOfEnvYml() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Order:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      orderId: long @id @sequence",
                "      lines:   List<Line> @OneToMany(mappedBy=\"order\") @dtype(List<LineDTO>) @editable",
                "  Line:",
                "    meta: entity @aggregate(Order) @dto",
                "    fields:",
                "      lineId: long @id @sequence",
                "      order:  Order @ManyToOne",
                "      cost:   int @view(create,read)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "    jsonview: true\n", model)) {
            String controller = p.file("OrderController");
            assertTrue(controller.contains("create(@JsonView(Views.Create.class) @Valid"), controller);
            assertTrue(controller.contains("update(@RequestBody OrderDTO updateDto)"), controller);
            assertTrue(controller.contains("RequestView.of(updateDto, Views.Update.class)"), controller);
            assertTrue(controller.contains("RequestView.of(updateDtoList, Views.Update.class)"), controller);
            assertTrue(controller.contains("import io.elasticore.springboot3.view.RequestView;\n"), controller);
            assertEquals(2, controller.split("import .*Views;", -1).length, controller);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "mongo", "    jsonview: true\n", model)) {
            String controller = p.file("OrderController");
            assertTrue(controller.contains("RequestView.of(updateDto, Views.Update::class.java)"), controller);
            assertTrue(controller.contains("@JsonView(Views.Create::class)"), controller);
        }
    }

    /** The DTO leaves the field out of a port's request too: said, as nothing else would show it. */
    @Test
    public void aPortThatSendsTheDtoIsToldWhatItLeavesOut() throws Exception {
        String port = String.join(
                "\n",
                "port:",
                "  PartnerPort:",
                "    meta: http @url(\"http://127.0.0.1:1\")",
                "    methods:",
                "      send:",
                "        meta: method @post(\"/badges\")",
                "        params:",
                "          badge: BadgeDTO");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("@jsonview", port))) {
            assertTrue(p.log.contains("crm.PartnerPort sends BadgeDTO, and leaves out pin"), p.log);
            assertFalse(p.log.contains("leaves out grade"), p.log);
        }
    }

    /** A member's @view is read with its root: the root's controller hands on what the member's views read. */
    @Test
    public void aMembersViewNarrowsTheRequestOfItsRoot() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Order:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      orderId: long @id @sequence",
                "      lines:   List<Line> @OneToMany(mappedBy=\"order\") @dtype(List<LineDTO>)",
                "  Line:",
                "    meta: entity @aggregate(Order) @dto @jsonview",
                "    fields:",
                "      lineId: long @id @sequence",
                "      order:  Order @ManyToOne",
                "      cost:   int @view(create)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", model)) {
            assertTrue(p.annotations("LineDTO", "cost").contains(HIDDEN));
            assertFalse(p.file("OrderDTO").contains("JsonView"));
            String controller = p.file("OrderController");
            assertTrue(controller.contains("RequestView.of(updateDto, Views.Update.class)"), controller);
            assertTrue(controller.contains("Service.save(inputDto)"), controller);
        }
    }

    // ---- what a screen is told ---------------------------------------------------

    /**
     * The TypeScript client asks a form for what the server asks: not for a field no create reads, and nothing of one
     * no request writes. A field that is in no answer, or in no create, is optional in the type.
     */
    @Test
    public void theTypeScriptClientAsksForWhatTheServerReads() throws Exception {
        String model = model("@jsonview", "")
                .replace("pin:     string(6)", "pin:     string(6)!")
                .replace("score:   int", "score:   int!");
        try (GeneratedProject p = GeneratedProject.ok("layered", "typescript", "jpa", "", model)) {
            String dto = p.file("BadgeDTO");
            for (String declared : new String[] {" name: string;", " pin?: string;", " grade?: string;"})
                assertTrue(dto.contains(declared), declared + "\n" + dto);
            for (String fact : new String[] {
                "name: { label: \"name\", required: true",
                "pin: { label: \"pin\", writeOnly: true, required: true",
                "grade: { label: \"grade\", maxLength",
                "score: { label: \"score\", readOnly: true }"
            }) assertTrue(dto.contains(fact), fact + "\n" + dto);
            assertFalse(dto.contains("value.score") || dto.contains("grade is required"), dto);
        }
    }

    @Test
    public void schemaInfoSaysWhatTheServerReads() throws Exception {
        String model = model("@jsonview", "").replace("score:   int", "score:   int!");
        String config = "    schemaInfo: model\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", config, model)) {
            String schema = p.named("crm-schema.json").replaceAll("\\s+", " ");
            for (String fact : new String[] {
                "\"name\": { \"kind\": \"String\", \"label\": \"name\", \"labels\": {}, \"required\": true",
                "\"grade\": { \"kind\": \"String\", \"label\": \"grade\", \"labels\": {}, \"required\": false",
                "\"score\": { \"kind\": \"Integer\", \"label\": \"score\", \"labels\": {}, \"required\": false, \"readOnly\": true"
            }) assertTrue(schema.contains(fact), fact + "\n" + schema);
        }
    }

    // ---- members, numbers and @forceupdate -----------------------------------------

    private static String order(String root, String member) {
        return String.join(
                "\n",
                "entity:",
                "  Order:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      orderId: long @id @sequence",
                root,
                "  Part:",
                "    meta: entity @aggregate(Order) @dto" + (member.contains("@view") ? " @jsonview" : ""),
                "    fields:",
                "      partId: long @id @sequence",
                "      title:  string(50)",
                member,
                "");
    }

    /** A member held as one is written through its DTO, though no @dtype says so: the root's request is read with its views. */
    @ParameterizedTest
    @CsvSource({
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "ddd,kotlin,jpa",
        "hexagonal,kotlin,jpa",
        "ddd,java,mybatis",
        "hexagonal,java,mybatis",
        "hexagonal,kotlin,mybatis"
    })
    public void aMemberHeldAsOneIsReadWithItsRoot(String architecture, String language, String mode) throws Exception {
        String one = "      part:    Part @OneToOne @cascade(ALL)";
        String create = language.equals("java") ? "Views.Create.class)" : "Views.Create::class.java)";
        String update = create.replace("Create", "Update");
        String asNew = "if (m == null) io.elasticore.springboot3.validation.BeanValidation.validate("
                + "io.elasticore.springboot3.view.RequestView.asNew(d))";
        try (GeneratedProject p = GeneratedProject.ok(
                architecture, language, mode, GRAPHQL, order(one, "      approvedBy: string(50) @view(read)"))) {
            String controller = p.file("OrderController");
            assertTrue(controller.contains("Service.save(RequestView.of(inputDto, " + create), controller);
            assertTrue(controller.contains("Service.update(RequestView.of(updateDto, " + update), controller);
            String graphql = p.file("OrderGraphQlController");
            assertTrue(graphql.contains("RequestView.of(input, " + create), graphql);
            assertTrue(graphql.contains("RequestView.of(input, " + update), graphql);
            // A root that had none takes this one as a new one.
            assertTrue(p.file("CrmMapper").contains(asNew), p.file("CrmMapper"));
        }
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, GRAPHQL, order(one, ""))) {
            assertFalse(p.file("OrderController").contains("RequestView"));
            assertFalse(p.file("CrmMapper").contains("RequestView"));
        }
    }

    /** The layered code writes such a row too: through a cascade in JPA, and inside the document in MongoDB. */
    @ParameterizedTest
    @CsvSource({"java,jpa", "kotlin,jpa", "java,mongo", "kotlin,mongo"})
    public void theOneRowOfALayeredHolderIsReadAsNewWhereThereWasNone(String language, String mode) throws Exception {
        String one = "      part:    Part @OneToOne @cascade(ALL) @dtype(PartDTO)";
        String none = mode.equals("mongo") ? "if (m == null)" : language.equals("java") ? "if(!held)" : "if (!held)";
        String sent = mode.equals("mongo") ? "d" : language.equals("java") ? "from.getPart()" : "from.part";
        String asNew = none + " io.elasticore.springboot3.validation.BeanValidation.validate("
                + "io.elasticore.springboot3.view.RequestView.asNew(" + sent + "))";
        for (String view : new String[] {" @view(create,read)", ""}) {
            try (GeneratedProject p = GeneratedProject.ok(
                    "layered", language, mode, "", order(one, "      serialNo: string(20)!" + view))) {
                assertEquals(!view.isEmpty(), p.file("CrmMapper").contains(asNew), p.file("CrmMapper"));
                assertEquals(!view.isEmpty(), p.file("OrderController").contains("RequestView.of(updateDto, "));
            }
        }
    }

    /** An entry of a list that names no member of the root is a new one: read as a create reads it, before it is checked. */
    @ParameterizedTest
    @CsvSource({
        "ddd,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mongo",
        "layered,kotlin,mybatis",
        "hexagonal,java,mongo",
        "ddd,kotlin,mongo"
    })
    public void anEntryThatIsNewIsReadByTheCreatesView(String architecture, String language, String mode)
            throws Exception {
        String list = "      parts:   List<Part> @OneToMany(mappedBy=\"order\") @dtype(List<PartDTO>)";
        String holder = "      order:  Order @ManyToOne\n";
        // Of these the update reads each: that a create does not read one is said for an added entry alone.
        for (String view : new String[] {"@view(create,read)", "@view(update,read)"}) {
            String model = order(list, holder + "      serialNo: string(20) " + view);
            try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
                String controller = p.file("OrderController");
                assertTrue(controller.contains("Service.update(RequestView.of(updateDto, Views.Update"), controller);
                String mapper = p.file("CrmMapper");
                int from = mapper.indexOf("memberOf(PartDTO from");
                if (from < 0) from = mapper.indexOf("memberOf(from: PartDTO?");
                String memberOf = mapper.substring(from, mapper.indexOf("return to", from));
                int asNew = memberOf.indexOf(
                        "BeanValidation.validate(io.elasticore.springboot3.view.RequestView.asNew(from))");
                assertTrue(asNew > memberOf.indexOf("return member"), memberOf);
                // Whether the update is a full one or not: its check of the request has not asked for the serialNo.
                assertFalse(memberOf.contains("isSkipNull) io"), memberOf);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok(
                architecture, language, mode, "", order(list, holder + "      serialNo: string(20)"))) {
            assertFalse(p.file("CrmMapper").contains("RequestView"));
        }
    }

    /**
     * A primitive cannot say that an update was read without it, nor a @forceupdate one that it is not to be cleared: the
     * DTO's is no primitive, a new row is given its 0 by the mapper, and the mapper writes neither from nothing.
     */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,kotlin,jpa", "layered,java,mybatis", "layered,java,mongo"})
    public void whatAnUpdateDoesNotReadIsNotWrittenFromNothing(String architecture, String language, String mode)
            throws Exception {
        boolean kotlin = language.equals("kotlin");
        String model = String.join(
                "\n",
                "entity:",
                "  Door:",
                "    meta: entity @expose(20) @jsonview" + (kotlin ? " @root @editable" : ""),
                "    fields:",
                "      doorId: long @id @sequence @primitive @view(read)",
                "      opened: long! @primitive @view(read)",
                "      open:   boolean @primitive @view(create,read)",
                "      seen:   int @primitive @view(update,read)",
                "      size:   int @primitive",
                "      lock:   string(20) @view(create,read) @forceupdate",
                "      note:   string(20) @view(update,read) @forceupdate",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
            String dto = p.file("DoorDTO");
            String mapper = p.file("CrmMapper");
            String declared = kotlin ? "var %2$s: %1$s?" : "private %s %s;";
            assertTrue(dto.contains(String.format(declared, "Long", "opened")), dto);
            assertTrue(dto.contains(String.format(declared, "Boolean", "open")), dto);
            assertFalse(p.annotations("DoorDTO", "opened").contains("@NotNull"));
            for (String given : new String[] {"opened 0L", "open false"}) {
                String[] g = given.split(" ");
                String capital = g[0].substring(0, 1).toUpperCase() + g[0].substring(1);
                String line = kotlin
                        ? String.format("if(from.%1$s == null) from.%1$s = %2$s", g[0], g[1])
                        : String.format("if(from.get%1$s() == null) from.set%1$s(%2$s);", capital, g[1]);
                assertTrue(mapper.contains(line), line + "\n" + mapper);
            }
            // From the DTO to the row; the way out writes what is stored.
            String back = mapper.substring(mapper.indexOf(kotlin ? "mapping(from: DoorDTO" : "mapping(DoorDTO from"));
            assertTrue(back.contains(kotlin ? "to.note = from.note" : "to.setNote(from.getNote());"), back);
            assertFalse(back.contains(kotlin ? "to.lock = from.lock" : "to.setLock(from.getLock());"), back);
            assertTrue(back.contains(kotlin ? "setVal(from.lock, " : "setVal(from.getLock(), "), back);
            // The key is read by every update, and so are these two.
            if (!kotlin) {
                for (String kept : new String[] {"long doorId;", "int seen;", "int size;"})
                    assertTrue(dto.contains("private " + kept), dto);
            }
        }
    }

    /** A full update (@dynamicupdate(false)) asks for what is required of the fields it reads, and of no other. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,kotlin,jpa", "layered,java,mybatis", "layered,java,mongo"})
    public void aFullUpdateIsNotAskedForWhatItDoesNotRead(String architecture, String language, String mode)
            throws Exception {
        String root = "      name:   string(50)!";
        String literal = language.equals("java") ? "Views.Update.class)" : "Views.Update::class.java)";
        for (String full : new String[] {"", " @dynamicupdate(false)"}) {
            for (String view : new String[] {"", " @view(create,read)"}) {
                String model =
                        order(root, "      cost: int").replace("@expose(20)", "@expose(20) @jsonview" + full) + "\n";
                model = model.replace(root, root + "\n      pin:    string(20)!" + view);
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
                    String service = p.file("OrderCoreService");
                    String update = service.substring(service.indexOf("update("));
                    String check = full.isEmpty()
                            ? "BeanValidation.validatePresent(dto)"
                            : view.isEmpty()
                                    ? "BeanValidation.validate(dto)"
                                    : "BeanValidation.validate(dto, " + literal;
                    assertTrue(update.contains(check), check + "\n" + service);
                }
            }
        }
    }

    // ---- the contract tests -----------------------------------------------------

    /** The contract tests send every field and read it back: an entity whose @view keeps one out gets none, and it is said. */
    @Test
    public void theContractTestsLeaveOutAnEntityWhoseViewsNarrowARequest() throws Exception {
        String config = "    testCode: \"contract\"\n";
        List<String> written = new ArrayList<String>();
        for (String meta : new String[] {"@jsonview", "@jsonview(false)"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", config, model(meta, ""))) {
                written.add(meta + " " + (p.file("BadgeContractTest") != null) + " "
                        + (p.file("TeamContractTest") != null) + " "
                        + p.log.contains("Badge: jsonview - what a create reads depends on the views"));
            }
        }
        assertEquals(Arrays.asList("@jsonview false true true", "@jsonview(false) true true false"), written);
    }
}
