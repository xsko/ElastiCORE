package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * A reference to a row whose key has several fields is written by all of them together, and never into the row it points at.
 * Over HTTP: CompositeReferenceTest of the behavior tests.
 */
public class CompositeReferenceTest {

    private static final String ROOT = "    meta: entity @root @editable @dto @expose(20)";

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Line:",
            ROOT,
            "    fields:",
            "      room: int @id",
            "      seq: int @id",
            "      amount: int",
            "  Note:",
            ROOT,
            "    fields:",
            "      noteId: long @id @sequence",
            "      line: Line @ManyToOne",
            "      text: string(20)",
            "");

    /** Keyed by a relation and a number: the layered DTO has no field for the relation's value. */
    private static final String HALF = MODEL.replace("      room: int @id\n", "      room: Room @id @ManyToOne\n")
                    .replace("  Line:\n" + ROOT, "  Line:\n    meta: entity @dto")
            + String.join("\n", "  Room:", ROOT, "    fields:", "      roomId: long @id @sequence", "");

    private static final String NAMED = "io.elasticore.springboot3.mapper.References.named(\"line\", \"lineRoom\", ";

    @Test
    public void allTheFieldsNameTheRow() throws Exception {
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", MODEL)) {
                    String mapper = p.file("CrmMapper");
                    boolean kotlin = language.equals("kotlin");
                    String room = kotlin ? "from.lineRoom" : "from.getLineRoom()";
                    String seq = kotlin ? "from.lineSeq" : "from.getLineSeq()";
                    String at = architecture + " " + language + "\n" + mapper;
                    assertTrue(mapper.contains(NAMED + room + ", \"lineSeq\", " + seq + ")"), at);
                    assertTrue(
                            mapper.contains("LineIdentity(" + room + ", " + seq + "), \"Note.line\", " + room + ", "
                                    + seq + ")"),
                            at);
                    // The key of the row it points at is not a request's to change.
                    assertFalse(mapper.contains("to.getLine().set") || mapper.contains("to.line?.seq ="), at);
                    assertFalse(p.log.contains("Note.line:"), p.log);
                    assertFalse(p.annotations("NoteDTO", "lineSeq").toString().contains("READ_ONLY"), at);
                }
            }
        }
    }

    @Test
    public void whatNoRequestCanNameIsShownAlone() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", HALF)) {
            assertTrue(p.annotations("NoteDTO", "lineSeq").toString().contains("Access.READ_ONLY"), p.file("NoteDTO"));
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("to.getLine().set") || mapper.contains("References"), mapper);
            assertTrue(p.log.contains("[crm] Note.line: Line is keyed by 2 fields, and a request cannot"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.typescript("layered", "jpa", HALF)) {
            assertTrue(
                    p.file("NoteDTO").contains("lineSeq: { label: \"lineSeq\", readOnly: true }"), p.file("NoteDTO"));
        }
        // Held by its id under ddd, the relation has its value in the DTO.
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", HALF)) {
            assertTrue(
                    p.file("CrmMapper").contains("\"lineRoomId\", from.getLineRoomId(), \"lineSeq\""),
                    p.file("CrmMapper"));
        }
    }

    /** A DTO of the project's own that shows a part of the key writes none of it. */
    @Test
    public void aPartOfTheKeyInADtoIsShownAlone() throws Exception {
        String model = MODEL
                + String.join(
                        "\n",
                        "dto:",
                        "  NoteCardDTO:",
                        "    meta: dto @template(Note)",
                        "    fields:",
                        "      line: --",
                        "      place: int @ref(line.seq)",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertFalse(p.file("CrmMapper").contains("to.getLine().set"), p.file("CrmMapper"));
        }
    }

    @Test
    public void theCodeOfTwoXStaysAsItIs() throws Exception {
        try (GeneratedProject p = GeneratedProject.twoX("jpa", "", MODEL)) {
            assertFalse(p.file("CrmMapper").contains("References"), p.file("CrmMapper"));
        }
    }

    /** One @JoinColumn names one column, and Hibernate does not start where the key has more. */
    @Test
    public void aRequiredReferenceIsRequiredByTheRelation() throws Exception {
        String model = MODEL.replace(
                "      line: Line @ManyToOne\n",
                "      line: Line! @ManyToOne\n      kept: Line @ManyToOne @updatable(false) @column(kept_line)\n");
        for (String architecture : new String[] {"layered", "ddd"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String at = architecture + " " + language;
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
                    String line = p.annotations(p.file("NoteBase") == null ? "Note" : "NoteBase", "line")
                            .toString();
                    assertTrue(line.contains("optional = false"), at + line);
                    String note = p.file("Note") + p.file("NoteBase");
                    assertFalse(note.contains("JoinColumn("), at + note);
                    assertTrue(
                            p.log.contains("Note.kept: @column(kept_line) names one column, and a row of Line is"),
                            p.log);
                    String mapper = p.file("CrmMapper");
                    assertTrue(
                            mapper.contains(
                                    language.equals("java") ? " && to.getKept() == null)" : " && to.kept == null)"),
                            at + mapper);
                    String ddl = p.again("elasticore.ddl.databases=h2").named("schema-h2.sql");
                    for (String column : new String[] {
                        "line_room INTEGER NOT NULL",
                        "line_seq INTEGER NOT NULL",
                        "kept_room INTEGER,",
                        "kept_seq INTEGER,"
                    }) assertTrue(ddl.contains(column), at + column + ddl);
                }
            }
        }
    }

    /** With a filter on the rows of the other entity too, whose required references are written by another rule. */
    @Test
    public void aRowFilterLeavesNoJoinColumnOfOneName() throws Exception {
        String model = MODEL.replace("  Line:\n" + ROOT, "  Line:\n" + ROOT + " @jpa:SQLRestriction(\"amount = 0\")")
                .replace(
                        "      line: Line @ManyToOne\n",
                        "      line: Line! @ManyToOne\n      late: Line! @ManyToOne @fetch(LAZY)\n      kept: Line @ManyToOne\n");
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
                String note = p.file("Note") + p.file("NoteBase");
                assertFalse(note.contains("JoinColumn("), architecture + note);
                String ddl = p.again("elasticore.ddl.databases=h2").named("schema-h2.sql");
                for (String column : new String[] {
                    "line_room INTEGER NOT NULL",
                    "line_seq INTEGER NOT NULL",
                    "late_seq INTEGER NOT NULL",
                    "kept_seq INTEGER,"
                }) assertTrue(ddl.contains(column), architecture + column + ddl);
            }
        }
    }

    /** The parent is no entity, and a repository keyed by its class does not start where nothing names that. */
    @Test
    public void anInheritedKeyIsNamed() throws Exception {
        String model = MODEL.replace("  Line:\n" + ROOT + "\n", "  Placed:\n    meta: entity @abstract\n")
                        .replace("      amount: int\n", "")
                + String.join("\n", "  Line:", ROOT + " @extend(Placed)", "    fields:", "      amount: int", "");
        for (String architecture : new String[] {"layered", "ddd"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
                    String line = p.file("Line") + p.file("LineBase");
                    assertTrue(line.contains("@IdClass(PlacedIdentity"), architecture + language + line);
                    assertTrue(p.file("CrmMapper").contains("PlacedIdentity("), p.file("CrmMapper"));
                }
            }
        }
    }

    /** Spring Data reads the key's class off the entity alone: without it no such row is saved. */
    @Test
    public void theKeyClassStaysNamedWithOrmXml() throws Exception {
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String at = architecture + " " + language;
                String config = "    mapping: xml\n    archTest: true\n";
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, MODEL)) {
                    String line = p.file("Line");
                    assertTrue(
                            line.contains("@IdClass(LineIdentity")
                                    && line.contains("import jakarta.persistence.IdClass"),
                            at + line);
                    assertFalse(
                            line.contains("@Entity") || line.contains("@Id\n") || line.contains("@Table"), at + line);
                    assertTrue(p.named("orm.xml").contains("LineIdentity\"/>"), p.named("orm.xml"));
                    boolean said = false;
                    for (java.util.Map.Entry<String, String> f : p.files().entrySet())
                        said |= f.getKey().startsWith("src/test/")
                                && f.getValue().contains("jakarta[.]persistence[.]IdClass");
                    assertTrue(said, at);
                }
            }
        }
    }
}
