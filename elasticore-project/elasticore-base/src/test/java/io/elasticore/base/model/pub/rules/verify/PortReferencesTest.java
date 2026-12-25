package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What an HTTP port says of the rows its bodies refer to: the runtime sends the key and the plain fields of each. */
public class PortReferencesTest {

    private static final String MODEL = String.join(
                    "\n",
                    "entity:",
                    "  Clerk:",
                    "    meta: entity @root @editable @dto @expose(20)",
                    "    fields:",
                    "      clerkId: long @id @sequence",
                    "      name: string(20)",
                    "      kept: string(20) @writeonly",
                    "  Shelf:",
                    "    meta: entity @embeddable",
                    "    fields:",
                    "      city: string(20)",
                    "      host: Clerk @ManyToOne",
                    "  Kept:",
                    "    meta: entity @abstract",
                    "    fields:",
                    "      keeper: Clerk @ManyToOne",
                    "  Line:",
                    "    meta: entity @aggregate(Store) @dto",
                    "    fields:",
                    "      lineId: long @id @sequence",
                    "      picker: Clerk @ManyToOne",
                    "      store: Store @ManyToOne",
                    "      seal: Seal @OneToOne",
                    "  Seal:",
                    "    meta: entity @aggregate(Store) @dto",
                    "    fields:",
                    "      sealId: long @id @sequence",
                    "      line: Line @OneToOne",
                    "  Store:",
                    "    meta: entity @root @editable @dto @expose(20) @extend(Kept)",
                    "    fields:",
                    "      storeId: long @id @sequence",
                    "      title: string(20)",
                    "      clerk: Clerk @ManyToOne",
                    "      helpers: List<Clerk> @ManyToMany",
                    "      home: Shelf @embedded",
                    "      lines: List<Line> @OneToMany(mappedBy=\"store\")",
                    "  Kiosk:",
                    "    meta: entity @root @editable @dto @expose(20) @extend(Store)",
                    "    fields:",
                    "      guard: Clerk @ManyToOne",
                    "dto:",
                    "  FindStoreDTO:",
                    "    meta: dto @searchable(entity=Store)",
                    "    fields:",
                    "      title: string(20)",
                    "      clerk: Clerk",
                    "  ParcelDTO:",
                    "    meta: dto",
                    "    fields:",
                    "      word: string(9)",
                    "      home: Shelf",
                    "port:",
                    "")
            + port("StoreMail", "send", "Store")
            + port("AllMail", "send", "List<Store>")
            + port("LineMail", "send", "Line")
            + port("FindMail", "find", "FindStoreDTO")
            + port("ParcelMail", "send", "ParcelDTO")
            + "  AskMail:\n    meta: http @url(\"http://localhost:1\")\n    methods:\n      ask:\n        meta: method @get(\"/x\")\n"
            + "        params:\n          body: FindStoreDTO\n        return: Store\n";

    private static String port(String name, String method, String body) {
        return "  " + name + ":\n    meta: http @url(\"http://localhost:1\")\n    methods:\n      " + method
                + ":\n        meta: method @post(\"/x\")\n        params:\n          body: " + body
                + " @body\n        return: string\n";
    }

    private static final String CLERK = "clerkId > clerkId name";

    /** Each relation the port names: "Store.clerk clerkId > clerkId name". */
    private static List<String> said(GeneratedProject p, String port) throws Exception {
        List<String> said = new ArrayList<String>();
        for (String line : p.file(port).split("\n")) {
            if (!line.startsWith("@SentReference")) continue;
            said.add(line.replaceAll(
                            "@SentReference\\(of = (\\w+)(?:\\.|::)class, field = \"(\\w+)\", key = [{\\[](.*)[}\\]], sends = [{\\[](.*)[}\\]]\\)",
                            "$1.$2 $3 > $4")
                    .replaceAll("[\",]", ""));
        }
        Collections.sort(said);
        return said;
    }

    @ParameterizedTest
    @CsvSource({"hexagonal, java", "ddd, kotlin", "layered, java", "layered, kotlin"})
    @DisplayName("a relation of an entity in a body is named with the key and the plain fields of its row")
    public void aPortNamesTheRowsItsBodiesReferTo(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", MODEL)) {
            // The entity's own, what the class above it declares, the value's, the members', and those of a class below
            // it.
            List<String> store = said(p, "StoreMail");
            List<String> names = new ArrayList<String>();
            for (String line : store) names.add(line.substring(0, line.indexOf(' ')));
            assertEquals(
                    Arrays.asList(
                            "Kiosk.clerk",
                            "Kiosk.guard",
                            "Kiosk.helpers",
                            "Kiosk.keeper",
                            "Line.picker",
                            "Line.store",
                            "Seal.line",
                            "Shelf.host",
                            "Store.clerk",
                            "Store.helpers",
                            "Store.keeper"),
                    names);
            for (String line : store) {
                if (line.matches("\\w+\\.(clerk|guard|helpers|keeper|picker|host) .*"))
                    assertTrue(line.endsWith(" " + CLERK), line);
                assertFalse(line.contains("kept"), line);
            }
            assertEquals(store, said(p, "AllMail"));
            // A line is the body: its store is a row it refers to, and the seal is still its own.
            List<String> line = said(p, "LineMail");
            assertEquals(3, line.size(), line.toString());
            assertTrue(line.get(1).startsWith("Line.store storeId > storeId title"), line.toString());
            // A search DTO has the entity's relations to compare with, and none of its lists.
            assertEquals(
                    Arrays.asList("FindStoreDTO.clerk " + CLERK, "FindStoreDTO.keeper " + CLERK, "Shelf.host " + CLERK),
                    said(p, "FindMail"));
            assertTrue(p.file("FindStoreDTO").contains("keeper"), p.file("FindStoreDTO"));
            // A DTO's value object has one; a GET has no body.
            assertEquals(Collections.singletonList("Shelf.host " + CLERK), said(p, "ParcelMail"));
            assertEquals(Collections.emptyList(), said(p, "AskMail"));
        }
    }

    @ParameterizedTest
    @CsvSource({"mybatis", "mongo"})
    public void theOtherStoresNameThemToo(String mode) throws Exception {
        String model = MODEL.replace("      host: Clerk @ManyToOne\n", "      zip: string(9)\n")
                .replace("      helpers: List<Clerk> @ManyToMany\n", "")
                .replace("      keeper: Clerk @ManyToOne\n", "      memo: string(9)\n")
                .replace(" @extend(Store)", "")
                .replace("      guard: Clerk", "      kioskId: long @id @sequence\n      guard: Clerk")
                .replace("      seal: Seal @OneToOne\n", "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", mode, "", model)) {
            List<String> store = said(p, "StoreMail");
            assertEquals(3, store.size(), store.toString());
            assertTrue(store.get(0).equals("Line.picker " + CLERK), store.toString());
            assertTrue(store.get(2).equals("Store.clerk " + CLERK), store.toString());
        }
    }

    @Test
    @DisplayName(
            "httpPort: spring - a port whose body refers to a row stays on the port runtime, and the build says why")
    public void aSpringClientSendsNoSuchBody() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.of("hexagonal", "java", "jpa", "4", "    httpPort: spring\n", MODEL)) {
            assertEquals(0, p.code, p.log);
            assertTrue(p.file("StoreMail").contains("@ExternalService("), p.file("StoreMail"));
            assertTrue(
                    p.log.contains("crm.StoreMail stays on the ElastiCORE port runtime (httpPort: spring): it sends"));
            assertTrue(p.file("ParcelMail").contains("@HttpExchange"), p.file("ParcelMail"));
            assertTrue(p.file("AskMail").contains("@HttpExchange"), p.file("AskMail"));
        }
    }

    @Test
    public void the2xCodeNamesNone() throws Exception {
        String model = MODEL.replace("      host: Clerk @ManyToOne\n", "      zip: string(9)\n");
        try (GeneratedProject p = GeneratedProject.twoX("jpa", "", model)) {
            assertFalse(p.file("StoreMail").contains("SentReference"), p.file("StoreMail"));
        }
    }
}
