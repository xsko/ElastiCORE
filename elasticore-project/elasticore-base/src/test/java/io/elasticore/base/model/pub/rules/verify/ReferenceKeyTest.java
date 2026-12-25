package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * A key that refers to another aggregate is held by its id under ddd and hexagonal. The id stands where the relation does in
 * the model: with two numbers of one type another order finds another row. Over HTTP: ReferenceKeyTest of the behavior tests.
 */
public class ReferenceKeyTest {

    private static final String ROOT = "    meta: entity @root @editable @dto @expose(20)";

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            // Before what it refers to, whose key is a reference itself.
            "  Memo:",
            ROOT,
            "    fields:",
            "      memoId: long @id @sequence",
            "      passport: Passport @ManyToOne @s(eq)",
            "      text: string(20)",
            "  Bill:",
            ROOT,
            "    fields:",
            "      billId: long @id @sequence",
            "      title: string(20)",
            "  Passport:",
            ROOT,
            "    fields:",
            "      bill: Bill @id @OneToOne",
            "      country: string(20)",
            "");

    private static final String KEYS = String.join(
            "\n",
            "  Line:",
            ROOT,
            "    fields:",
            "      bill: Bill @id @ManyToOne",
            "      seq: long @id",
            "      amount: int",
            "  Mid:",
            ROOT,
            "    fields:",
            "      a: long @id",
            "      bill: Bill @id @ManyToOne",
            "      c: long @id",
            "      amount: int",
            "  Last:",
            ROOT,
            "    fields:",
            "      seq: long @id",
            "      bill: Bill @id @ManyToOne",
            "      amount: int",
            "  Note:",
            ROOT,
            "    fields:",
            "      noteId: long @id @sequence",
            "      line: Line @ManyToOne",
            "      text: string(20)",
            "");

    private static final String[][] ORDER = {
        {"Line", "billId", "seq"}, {"Mid", "a", "billId", "c"}, {"Last", "seq", "billId"}
    };

    private static List<String> found(String text, String pattern) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile(pattern).matcher(text);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    public void theIdStandsWhereTheRelationDoes() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"ddd", "hexagonal"}) {
                String at = architecture + " " + language;
                try (GeneratedProject p =
                        GeneratedProject.ok(architecture, language, "jpa", "    testCode: contract\n", MODEL + KEYS)) {
                    String ddl = p.again("elasticore.ddl.databases=h2").named("schema-h2.sql");
                    // The file that lists the fields has the relation for the id, and says that it is in the key.
                    assertTrue(
                            p.named("schema.yml")
                                    .matches("(?s).*\\n      bill: Bill @foreignKey\\(bill_bill_id\\)[^\\n]*@Id\\n.*"),
                            at);
                    for (String[] key : ORDER) {
                        String entity = key[0];
                        List<String> names = new ArrayList<String>();
                        for (int i = 1; i < key.length; i++) names.add(key[i]);
                        String identity = p.file(entity + "Identity");
                        assertEquals(
                                names,
                                found(
                                        identity,
                                        language.equals("java") ? "private Long (\\w+);" : "(?m)^\\s*var (\\w+):"),
                                at + entity);
                        String path = "/{" + String.join("}/{", names) + "}";
                        assertTrue(p.file(entity + "Controller").contains("\"" + path + "\""), at + path);
                        String columns = String.join(", ", names).replace("billId", "bill_bill_id");
                        String table = ddl.substring(ddl.indexOf("CREATE TABLE " + entity.toLowerCase() + " ("));
                        assertTrue(
                                table.substring(0, table.indexOf(";")).contains("PRIMARY KEY (" + columns + ")"),
                                at + table);
                        // None is written for a key of several fields.
                        assertEquals(null, p.file(entity + "ContractTest"), at + entity);
                    }
                    assertTrue(p.file("PassportContractTest").contains("\"billId\", "), at);
                    assertTrue(
                            p.log.contains(
                                    "Note.line: Line is keyed by 2 fields, and a request cannot point at such a row"),
                            p.log);
                    assertTrue(p.log.contains("(lineBillId: long, lineSeq: long)"), p.log);
                    assertFalse(p.log.contains("Memo.passport"), p.log);
                }
            }
        }
    }

    @Test
    public void theClientHasTheSameOrder() throws Exception {
        try (GeneratedProject p = GeneratedProject.typescript("ddd", "jpa", MODEL + KEYS)) {
            for (String[] key : ORDER) {
                String api = p.file(key[0] + "Api");
                String[] parameters = new String[key.length - 1];
                String[] path = new String[key.length - 1];
                for (int i = 1; i < key.length; i++) {
                    parameters[i - 1] = key[i] + ": number";
                    path[i - 1] = "seg(" + key[i] + ")";
                }
                String called = String.join(", ", parameters) + ", init";
                assertTrue(api.contains("findById(" + called), api);
                assertTrue(api.contains("deleteById(" + called), api);
                assertTrue(api.contains("'GET', BASE + '/' + " + String.join(" + '/' + ", path) + ","), api);
                assertTrue(api.contains("'DELETE', BASE + '/' + " + String.join(" + '/' + ", path) + ","), api);
            }
        }
    }

    @Test
    public void aReferenceToARowKeyedByAReference() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok("ddd", language, mode, "", MODEL)) {
                    String at = mode + " " + language;
                    String memo = p.file("Memo") + p.file("MemoBase");
                    assertTrue(memo.matches("(?s).*(Long passportBillId;|passportBillId: Long).*"), at + memo);
                    assertFalse(p.log.contains("Memo.passport"), p.log);
                }
            }
        }
        // Layered keeps the relation an object, and its mapper writes a key of one value alone.
        String layered = MODEL.replace("  Passport:\n" + ROOT, "  Passport:\n    meta: entity @dto");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", layered)) {
            assertTrue(
                    p.log.contains("Memo.passport: Passport is keyed by the relation bill, and a request cannot"),
                    p.log);
            assertTrue(p.log.contains("(passportBillBillId: long)"), p.log);
        }
        GeneratedProject.of("layered", "java", "mybatis", "3", "", layered).close();
    }

    /** The model says it itself: the server sets the reference, or the DTO has none. */
    @Test
    public void whatNoRequestIsToWriteIsNotSaid() throws Exception {
        String model = MODEL.replace("  Passport:\n" + ROOT, "  Passport:\n    meta: entity @dto");
        String said = "Memo.passport: Passport is keyed by the relation bill";
        String line = "      passport: Passport @ManyToOne @s(eq)\n";
        String[] silent = {
            model.replace(line, line.replace("@s(eq)", "@readonly")),
            model.replace(line, line.replace("@s(eq)", "@noinput")),
            model.replace("  Memo:\n" + ROOT, "  Memo:\n" + ROOT + " @readonly"),
            model + "dto:\n  MemoDTO:\n    meta: dto @template(Memo)\n    fields:\n      passport: --\n"
        };
        for (String one : silent) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", one)) {
                assertFalse(p.log.contains(said), one + p.log);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(
                    p.log.contains(said) && p.log.contains("or mark it @readonly where your service sets it"), p.log);
        }
    }
}
