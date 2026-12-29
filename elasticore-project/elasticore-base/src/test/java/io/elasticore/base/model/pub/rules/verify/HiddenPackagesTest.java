package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A field called as the first part of a package the generated Java names in full. The names are read off the output, so a
 * package the rules name next year is asked too. That such code compiles and runs, elasticore-behavior shows
 * (blueprint-package-names).
 */
class HiddenPackagesTest {

    private static final String[] STORES = {"jpa", "mybatis", "mongo"};
    private static final String[] ARCHITECTURES = {"layered", "ddd", "hexagonal"};

    /** A class in full whose member is taken: what a variable called as its first part hides. */
    private static final Pattern MEMBER =
            Pattern.compile("(?<![\\w.@])([a-z]\\w*)(?:\\.[a-z]\\w*)*\\.[A-Z]\\w*(?:\\.(?!class\\b)|::)");

    /** Every place a field stands in: a key, a value, a search, a reference, a state, a member, a value object, a DTO. */
    private static String model(String name) {
        return ("entity:\n  Loan:\n    meta: entity @root @expose(20) @event(Lent(label))\n    fields:\n      NAME: long @id @sequence\n"
                        + "      label: string(20)! @editable @s(like)\n      state: Phase\n      doneAt: datetime @stamp(BACK)\n"
                        + "      lines: List<LoanLine> @OneToMany(mappedBy=\"loan\") @dtype(List<LoanLineDTO>) @editable\n"
                        + "    states:\n      state:\n        initial: LENT\n        back: LENT -> BACK\n        delete: BACK\n"
                        + "  LoanLine:\n    meta: entity @aggregate(Loan) @dto\n    fields:\n      NAME: string @id @genid\n      loan: Loan @ManyToOne\n"
                        + "  Book:\n    meta: entity @root @editable @expose(pageSize=20, methods=\"create,read,search,update,delete,export\")"
                        + " @access(read=owner, create=user, update=owner, delete=owner) @owner(ownerKey)\n    fields:\n"
                        + "      NAME: string(20) @id\n      ownerKey: long @readonly\n      goneAt: datetime @deleted\n      ver: long @jpa:Version\n"
                        + "  Shelf:\n    meta: entity @root @editable @expose(20)\n    fields:\n      shelfId: long @id @sequence\n"
                        + "      NAME: datetime! @default(now) @s(between)\n      size: Size @embedded\n"
                        + "  Copy:\n    meta: entity @root @editable @expose(20)\n    fields:\n      copyId: long @id @sequence\n      NAME: Shelf @ManyToOne @s(eq)\n"
                        + "  Desk:\n    meta: entity @root @expose(20)\n    fields:\n      deskId: long @id @sequence\n      NAME: Phase @s(in)\n"
                        + "    states:\n      NAME:\n        initial: LENT\n        back: LENT -> BACK\n"
                        + "  Size:\n    meta: entity @embeddable\n    fields:\n      NAME: int @column(size_no)\n      high: int\n"
                        + "dto:\n  NoteDTO:\n    meta: dto\n    fields:\n      NAME: string(20)! @notblank\n"
                        + "enumeration:\n  Phase:\n    meta: enum @db(code) @json(code)\n    fields:\n      code: string(3) @code\n      NAME: string(9)\n"
                        + "    enum:\n      LENT: LNT,a\n      BACK: BCK,b\n")
                .replace("NAME", name);
    }

    private static String code(String java) {
        return java.replaceAll("(?s)/\\*.*?\\*/|//[^\\n]*|\"(?:[^\"\\\\]|\\\\.)*+\"", " ")
                .replaceAll("(?m)^(?:import|package) .*$", "");
    }

    @Test
    @DisplayName("no package the code names in full is hidden by a field of its name, whatever package it is")
    void everyFirstPart() throws Exception {
        for (String store : STORES) {
            for (String architecture : ARCHITECTURES) {
                Set<String> parts = new TreeSet<String>();
                try (GeneratedProject p = GeneratedProject.ok(architecture, "java", store, "", model("plain"))) {
                    for (Map.Entry<String, String> file : p.files().entrySet()) {
                        if (!file.getKey().endsWith(".java")) continue;
                        Matcher m = MEMBER.matcher(code(file.getValue()));
                        while (m.find()) parts.add(m.group(1));
                    }
                }
                assertTrue(parts.contains("io") && parts.contains("java"), store + " " + architecture + ": " + parts);
                for (String part : parts) {
                    try (GeneratedProject p = GeneratedProject.ok(architecture, "java", store, "", model(part))) {
                        int declared = 0;
                        for (Map.Entry<String, String> file : p.files().entrySet()) {
                            if (!file.getKey().endsWith(".java")) continue;
                            String text = code(file.getValue());
                            if (!Pattern.compile("[\\w>] " + part + "[;,)]")
                                    .matcher(text)
                                    .find()) continue;
                            declared++;
                            Matcher m = MEMBER.matcher(text);
                            while (m.find()) {
                                String at = store + " " + architecture + " " + file.getKey() + ": " + m.group();
                                assertFalse(part.equals(m.group(1)), at);
                            }
                        }
                        assertTrue(declared > 5, part + " " + declared);
                    }
                }
            }
        }
    }

    private static final String HEAD = "package a.b;\n\nimport java.util.List;\n";

    @Test
    @DisplayName("a class is imported where a variable hides its package, and nothing else is touched")
    void whatIsWritten() {
        String body =
                "\n/** io.elasticore.x.Label.of */\nclass C {\n    void f(String io) {\n        io.elasticore.x.Label.of(io, \"io.elasticore.x.Label.of\");\n"
                        + "        java.util.Objects.hash(io.elasticore.x.Label.TWO, io.elasticore.x.Other.class);\n    }\n}\n";
        assertEquals(
                HEAD + "import io.elasticore.x.Label;\n"
                        + body.replace("        io.elasticore.x.Label.of(io", "        Label.of(io")
                                .replace("hash(io.elasticore.x.Label", "hash(Label"),
                HiddenPackages.shown(HEAD + body));
        String free = HEAD + body.replace("String io", "String of");
        assertEquals(free, HiddenPackages.shown(free));
    }

    @Test
    @DisplayName("a type of the model called as a class the file would import: the build names both")
    void aTypeOfThatName() throws Exception {
        String model =
                "entity:\n  Loan:\n    meta: entity @root @editable @expose(20)\n    fields:\n      io: long @id @sequence\n"
                        + "      bidx: Bidx @ManyToOne\n      mail: string(100) @encrypt @search(eq)\n"
                        + "  Bidx:\n    meta: entity @root @editable @expose(20)\n    fields:\n      bidxId: long @id @sequence\n";
        String said =
                "called io, which hides the package of io.elasticore.springboot3.crypto.Bidx, and another Bidx beside it";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.log.contains(said), p.log);
        }
        for (String other : new String[] {model.replace("io: long", "loanId: long"), model.replace("Bidx", "Index")}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", other)) {
                assertFalse(p.log.contains("which hides the package"), p.log);
            }
        }
    }

    @Test
    @DisplayName("a class whose name means another one in the file is not imported")
    void aNameThatIsTaken() {
        for (String other : new String[] {"import c.Label;\nclass C {", "class C {\n    Label mine;"}) {
            String text = HEAD + other + "\n    void f(String io) {\n        io.x.Label.of(io);\n    }\n}\n";
            assertEquals(text, HiddenPackages.shown(text));
        }
        String known = HEAD + "class C {\n    void f(String java) {\n        java.util.List.of(java);\n    }\n}\n";
        assertEquals(known.replace("        java.util.List.of", "        List.of"), HiddenPackages.shown(known));
    }
}
