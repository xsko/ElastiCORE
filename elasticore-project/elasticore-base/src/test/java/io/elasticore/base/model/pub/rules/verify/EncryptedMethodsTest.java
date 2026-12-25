package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A repository method read by its name over an {@code @encrypt} field finds nothing, and the build says so. */
public class EncryptedMethodsTest {

    private static String method(String id, String param, String answer) {
        return "      - id: " + id + "\n" + (param == null ? "" : "        params:\n          " + param + "\n")
                + "        return: " + answer + "\n";
    }

    private static final String ENTITIES = String.join(
            "\n",
            "entity:",
            "  Person:",
            "    meta: entity @abstract",
            "    fields:",
            "      phone: string(20) @encrypt(digits) @search(eq)",
            "  Card:",
            "    meta: entity @embeddable",
            "    fields:",
            "      number: string(20) @encrypt",
            "  Club:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      clubId: long @id @sequence",
            "      secret: string(20) @encrypt",
            "  Member:",
            "    meta: entity @expose(20) @extend(Person)",
            "    fields:",
            "      memberNo: long @id @sequence",
            "      name: string(20)",
            "      ssn: string(20) @encrypt",
            "      card: Card @Embedded",
            "      club: Club @ManyToOne",
            "");

    private static final String STORED = " is encrypted, stored as another text each time it is written - ";

    private static final String[][] SAID = {
        {
            method("findByPhone", "phone: string", "List<Member>"),
            "findByPhone: phone" + STORED
                    + "the method finds nothing; use the search (findBySearch), which reads its blind index"
        },
        {
            method("existsByPhone", "phone: string", "boolean"),
            "existsByPhone: phone" + STORED + "the method is always false; use the search (findBySearch)"
        },
        {
            method("countBySsn", "ssn: string", "long"),
            "countBySsn: ssn" + STORED + "the method is always 0; give it @search(eq) and use the search (findBySearch)"
        },
        {
            method("deleteBySsn", "ssn: string", "int"),
            "deleteBySsn: ssn" + STORED + "the method deletes nothing; give it @search(eq)"
        },
        {
            method("findBySsnContaining", "ssn: string", "List<Member>"),
            "findBySsnContaining: ssn" + STORED
                    + "the method finds nothing; an encrypted field is found by equality alone, with @search(eq) and the search"
        },
        {
            method("findByNameOrSsnIgnoreCase", "name: string\n          ssn: string", "List<Member>"),
            "findByNameOrSsnIgnoreCase: ssn" + STORED + "the condition holds for no row"
        },
        {
            method("findBySsnNot", "ssn: string", "List<Member>"),
            "findBySsnNot: ssn" + STORED + "the condition holds for every row that has a value"
        },
        {
            method("findByNameOrderByPhoneDesc", "name: string", "List<Member>"),
            "findByNameOrderByPhoneDesc: phone" + STORED
                    + "the rows are sorted by that text, not by the value; sort by another field"
        },
        {
            method("findByCardNumber", "number: string", "List<Member>"),
            "findByCardNumber: card.number" + STORED
                    + "the method finds nothing; a value object's encrypted field is not searched: keep it on the entity"
        },
        {
            method("findByClubSecret", "secret: string", "List<Member>"),
            "findByClubSecret: club.secret" + STORED
                    + "the method finds nothing; give it @search(eq) and use the search of its own entity"
        },
    };

    /** Methods that ask nothing of the value: by another field, whether there is one, and by a query of their own. */
    private static final String QUIET = method("findByName", "name: string", "List<Member>")
            + method("findBySsnIsNull", null, "List<Member>")
            + method("countByPhoneIsNotNull", null, "long")
            + method("findByNameOrderByMemberNoDesc", "name: string", "List<Member>");

    @Test
    @DisplayName("over JPA and MyBatis, in Java and Kotlin: own, inherited, a value object's and a joined row's field")
    public void eachIsSaidWithTheWayOut() throws Exception {
        StringBuilder methods = new StringBuilder(QUIET);
        for (String[] m : SAID) methods.append(m[0]);
        String model = ENTITIES + "repository:\n  Member:\n    methods:\n" + methods;
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok("layered", language, mode, "", model)) {
                    String where = mode + " " + language + "\n" + p.log;
                    for (String[] m : SAID) {
                        assertTrue(p.log.contains("[crm] repository Member." + m[1]), m[1] + "\n" + where);
                    }
                    assertEquals(SAID.length, p.log.split(STORED, -1).length - 1, where);
                    // The line of the method in the blueprint.
                    int line = model.substring(0, model.indexOf("- id: existsByPhone"))
                            .split("\n", -1)
                            .length;
                    assertTrue(
                            p.log.contains("crm/model/model.yml:" + line + ": [crm] repository Member.existsByPhone"),
                            line + "\n" + where);
                }
            }
        }
    }

    @Test
    @DisplayName("a query of its own is the developer's, and a model without such a method hears nothing")
    public void whatIsNotSaid() throws Exception {
        String own =
                "      - id: findByPhone\n        nativeQuery: true\n        query: SELECT * FROM member WHERE phone = :phone\n"
                        + "        params:\n          phone: string\n        return: List<Member>\n";
        String model = ENTITIES + "repository:\n  Member:\n    methods:\n" + QUIET + own;
        for (String mode : new String[] {"jpa", "mybatis"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
                assertFalse(p.log.contains(STORED), p.log);
            }
        }
    }
}
