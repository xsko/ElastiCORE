package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Point 4 of issue 475 in the 3.0 code: an exposed child without a key of its own - an @extend child of an entity with
 * a key, or a @rollup child of its target - has its repository, service and controller by the key it inherits, as 2.x
 * writes them. The 3.0 code wrote none, and said nothing. MyBatis and MongoDB still serve none, and say so.
 */
public class InheritedKeyServiceTest {

    private static final String COMPANY = lines(
            "entity:",
            "  Company:",
            "    meta: entity @expose @jpa:Inheritance(strategy = InheritanceType.JOINED)",
            "    fields:",
            "      companyId: string(15) @id",
            "      name: string(50) @search(like)",
            "  Supplier:",
            "    meta: entity @expose @extend(Company)",
            "    fields:",
            "      grade: string(10) @search(eq)");

    private static final String PAYMENT = lines(
            "entity:",
            "  Payment:",
            "    meta: entity @expose @discriminator(name=ptype, type=STRING)",
            "    fields:",
            "      payId: long @id @sequence",
            "      amount: long",
            "  CardPayment:",
            "    meta: entity @rollup(entity=Payment, type=CARD) @dto @expose(20)",
            "    fields:",
            "      cardNo: string(32)");

    private static final String PAIR = lines(
            "entity:",
            "  Pair:",
            "    meta: entity @expose @jpa:Inheritance(strategy = InheritanceType.JOINED)",
            "    fields:",
            "      leftId: string(10) @id",
            "      rightId: string(10) @id",
            "  PairChild:",
            "    meta: entity @expose @extend(Pair)",
            "    fields:",
            "      note: string(100)",
            "  PairNote:",
            "    meta: entity @repository @extend(Pair)",
            "    fields:",
            "      memo: string(100)");

    /** The key, a version and @deleted in an @abstract parent, which has no table. */
    private static final String STAMPED = lines(
            "entity:",
            "  Stamped:",
            "    meta: entity @abstract",
            "    fields:",
            "      tagId: string(10) @id",
            "      version: long @jpa:Version",
            "      goneAt: timestamp @deleted",
            "  Tag:",
            "    meta: entity @expose @extend(Stamped)",
            "    fields:",
            "      label: string(50)");

    /** The key in an @abstract parent and nothing MyBatis or MongoDB does not write. */
    private static final String PLAIN = lines(
            "entity:",
            "  Keyed:",
            "    meta: entity @abstract",
            "    fields:",
            "      memoId: string(10) @id",
            "  Memo:",
            "    meta: entity @expose @extend(Keyed)",
            "    fields:",
            "      text: string(50)",
            "  Other:",
            "    meta: entity @expose",
            "    fields:",
            "      otherId: string(10) @id");

    /** As PLAIN, with the child @repository alone: no service, no API. */
    private static final String REPOSITORY_ONLY = lines(
            "entity:",
            "  Keyed:",
            "    meta: entity @abstract",
            "    fields:",
            "      memoId: string(10) @id",
            "  Memo:",
            "    meta: entity @repository @extend(Keyed)",
            "    fields:",
            "      text: string(50)",
            "  Other:",
            "    meta: entity @repository",
            "    fields:",
            "      otherId: string(10) @id");

    private static final String TWINS = lines(
            "enumeration:",
            "  CaseStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(10) @code",
            "    enum:",
            "      OPEN: OPEN",
            "      DONE: DONE",
            "entity:",
            "  Frame:",
            "    meta: entity @abstract",
            "    fields:",
            "      code: string(15) @id",
            "  Twin:",
            "    meta: entity @expose @owner(ownerId)"
                    + " @access(read=owner, create=user, update=owner, delete=admin, finish=admin)",
            "    fields:",
            "      code: string(15) @id",
            "      ownerId: string(20)",
            "      title: string(50) @search(like)",
            "      status: CaseStatus!",
            "    states:",
            "      status:",
            "        initial: OPEN",
            "        finish: OPEN -> DONE",
            "  Kid:",
            "    meta: entity @expose @extend(Frame) @owner(ownerId)"
                    + " @access(read=owner, create=user, update=owner, delete=admin, finish=admin)",
            "    fields:",
            "      ownerId: string(20)",
            "      title: string(50) @search(like)",
            "      status: CaseStatus!",
            "    states:",
            "      status:",
            "        initial: OPEN",
            "        finish: OPEN -> DONE");

    /**
     * Fields a request must not write as it likes - a password, a field of the administrator's, the owner - held by the
     * parent, beside the key in Kid's parent and without it in Twin's (Twin has the key of its own). A member signs
     * in, so the contract tests hold the @access cases.
     */
    private static final String GUARDED = lines(
            "enumeration:",
            "  MemberRole:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(10) @code",
            "    enum:",
            "      USER: USER",
            "      ADMIN: ADMIN",
            "entity:",
            "  Member:",
            "    meta: entity @expose(20) @signin @access(read=user, create=public, update=admin, delete=admin)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      email: string(100)! @login @unique",
            "      secret: string(255)! @password",
            "      role: MemberRole @default(MemberRole.USER) @access(admin)",
            "  Guard:",
            "    meta: entity @abstract",
            "    fields:",
            "      pin: string(255) @password",
            "      grade: string(20) @access(admin) @default(\"BASIC\")",
            "      holder: long",
            "  KeyedGuard:",
            "    meta: entity @abstract",
            "    fields:",
            "      pin: string(255) @password",
            "      grade: string(20) @access(admin) @default(\"BASIC\")",
            "      holder: long",
            "      code: string(15) @id",
            "  Twin:",
            "    meta: entity @expose(20) @extend(Guard) @owner(holder)"
                    + " @access(read=owner, create=user, update=owner, delete=owner)",
            "    fields:",
            "      code: string(15) @id",
            "      label: string(50) @search(like)",
            "  Kid:",
            "    meta: entity @expose(20) @extend(KeyedGuard) @owner(holder)"
                    + " @access(read=owner, create=user, update=owner, delete=owner)",
            "    fields:",
            "      label: string(50) @search(like)");

    /**
     * The member of the sign-in: its key in the abstract parent (name = Kid) or of its own (name = Twin), declared
     * last, where an inherited key comes. The key is a string the request gives, which the sign-in check warns of.
     */
    private static String signIn(String name, boolean inherited) {
        return lines(
                "enumeration:",
                "  MemberRole:",
                "    meta: enum @db(code) @json(code)",
                "    fields:",
                "      code: string(10) @code",
                "    enum:",
                "      USER: USER",
                "      ADMIN: ADMIN",
                "entity:",
                "  Frame:",
                "    meta: entity @abstract",
                "    fields:",
                "      memberId: string(20) @id",
                "  " + name + ":",
                "    meta: entity @expose(20) @signin(refresh=request)"
                        + (inherited ? " @extend(Frame)" : "")
                        + " @access(read=user, create=public, update=admin, delete=admin)",
                "    fields:",
                "      email: string(100)! @login @unique",
                "      secret: string(255)! @password",
                "      role: MemberRole @default(MemberRole.USER) @access(admin)",
                "      nick: string(30) @search(like)",
                inherited ? "      # the key is Frame's" : "      memberId: string(20) @id");
    }

    /** A Note that needs a Tag (served by the key it inherits) and a command that moves it to another Tag. */
    private static final String NOTES = lines(
            "enumeration:",
            "  NoteStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(10) @code",
            "    enum:",
            "      OPEN: OPEN",
            "      MOVED: MOVED",
            "entity:",
            "  Stamped:",
            "    meta: entity @abstract",
            "    fields:",
            "      tagId: string(10) @id",
            "  Tag:",
            "    meta: entity @expose @extend(Stamped)",
            "    fields:",
            "      label: string(50)",
            "  Note:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      noteId: long @id @sequence",
            "      text: string(40)!",
            "      tag: Tag! @ManyToOne",
            "      status: NoteStatus",
            "    states:",
            "      status:",
            "        initial: OPEN",
            "        move: OPEN -> MOVED",
            "    commands:",
            "      move:",
            "        tagId: string(10)!",
            "        text: string(40)!",
            "dto:",
            "  NoteDTO:",
            "    meta: dto @template(Note)",
            "    fields:",
            "      tagId: string(10) @ref(tag.tagId)");

    private static final List<Path> projects = new ArrayList<Path>();

    @AfterAll
    static void cleanUp() throws Exception {
        for (Path project : projects) {
            try (Stream<Path> files = Files.walk(project)) {
                for (Path p : files.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.delete(p);
            }
        }
    }

    @Test
    public void anExtendChildIsServedByItsParentsKey() throws Exception {
        Run java = run(COMPANY, "java", "layered", "jpa", "");
        assertContains(java.file("SupplierRepository.java"), "JpaRepository<Supplier, String>");
        assertContains(java.file("SupplierCoreService.java"), "findById(String companyId)");
        assertContains(java.file("SupplierController.java"), "@GetMapping(\"/{companyId}\")");
        assertContains(java.file("SupplierController.java"), "@PathVariable(\"companyId\") String companyId");
        assertContains(java.file("CrmRepositoryHelper.java"), "SupplierRepository supplier");
        assertTrue(java.has("SupplierService.java"), "the developer's service");

        Run kotlin = run(COMPANY, "kotlin", "layered", "jpa", "");
        assertContains(kotlin.file("SupplierRepository.kt"), "JpaRepository<Supplier, String>");
        assertContains(kotlin.file("SupplierCoreService.kt"), "companyId: String");
        assertContains(kotlin.file("SupplierController.kt"), "@GetMapping(\"/{companyId}\")");
        assertContains(kotlin.file("CrmRepositoryHelper.kt"), "val supplier: SupplierRepository");
    }

    @Test
    public void aRollupChildIsServedByItsTargetsKey() throws Exception {
        Run java = run(PAYMENT, "java", "layered", "jpa", "");
        assertContains(java.file("CardPaymentRepository.java"), "JpaRepository<CardPayment, Long>");
        assertContains(java.file("CardPaymentController.java"), "@GetMapping(\"/{payId}\")");
        // @sequence: create leaves the key to the database, as the parent's does.
        assertContains(java.file("CardPaymentCoreService.java"), "entity.setPayId(null);");

        Run kotlin = run(PAYMENT, "kotlin", "layered", "jpa", "");
        assertContains(kotlin.file("CardPaymentRepository.kt"), "JpaRepository<CardPayment, Long>");
        assertContains(kotlin.file("CardPaymentController.kt"), "@GetMapping(\"/{payId}\")");
        assertContains(kotlin.file("CardPaymentCoreService.kt"), "entity.payId = null");
    }

    /** Issue 509: the class that is written is the parent's PairIdentity. */
    @Test
    public void aChildOfACompositeKeyIsServedByItsParentsKeyClass() throws Exception {
        Run java = run(PAIR, "java", "layered", "jpa", "");
        String repository = java.file("PairChildRepository.java");
        assertContains(repository, "JpaRepository<PairChild, PairIdentity>");
        assertContains(java.file("PairChildCoreService.java"), "new PairIdentity(leftId ,rightId)");
        assertContains(java.file("PairChildController.java"), "@GetMapping(\"/{leftId}/{rightId}\")");
        // @repository alone: the repository and its getter in the helper, no service.
        assertContains(java.file("PairNoteRepository.java"), "JpaRepository<PairNote, PairIdentity>");
        assertFalse(java.has("PairNoteCoreService.java"), "@repository has no service");
        for (String none : new String[] {"PairChildIdentity.java", "PairNoteIdentity.java"}) {
            assertFalse(java.has(none), none);
        }

        Run kotlin = run(PAIR, "kotlin", "layered", "jpa", "");
        assertContains(kotlin.file("PairChildRepository.kt"), "JpaRepository<PairChild, PairIdentity>");
        assertContains(kotlin.file("PairChildCoreService.kt"), "PairIdentity(leftId ,rightId)");
        assertFalse(kotlin.has("PairChildIdentity.kt"), "PairChildIdentity.kt");
    }

    /** The parent is no entity: where the child does not name the class of its key, its repository does not start. */
    @Test
    public void aChildOfAnAbstractParentsKeyOfSeveralFieldsNamesItsClass() throws Exception {
        String model = PAIR.replace(
                "    meta: entity @expose @jpa:Inheritance(strategy = InheritanceType.JOINED)",
                "    meta: entity @abstract");
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                String end = language.equals("java") ? ".java" : ".kt";
                String literal = language.equals("java") ? "PairIdentity.class" : "PairIdentity::class";
                Run annotated = run(model, language, architecture, "jpa", "");
                assertContains(annotated.file("PairChild" + end), "@IdClass(" + literal + ")");
                assertContains(annotated.file("PairNote" + end), "@IdClass(" + literal + ")");
                Run mapped = run(model, language, architecture, "jpa", "    mapping: xml\n");
                // Spring Data reads it there, whatever the file says.
                assertContains(mapped.file("PairChild" + end), "@IdClass(" + literal + ")");
                java.util.regex.Matcher child = java.util.regex.Pattern.compile(
                                "(?s)<entity class=\"[\\w.]*PairChild\".*?</entity>")
                        .matcher(mapped.file("orm.xml"));
                assertTrue(child.find(), mapped.file("orm.xml"));
                assertContains(child.group(), "<id-class class=");
            }
        }
        // A parent with rows of its own names it, and its child does not.
        assertFalse(
                run(PAIR, "java", "layered", "jpa", "").file("PairChild.java").contains("@IdClass"));
    }

    /** An @abstract parent that holds the key and @deleted: a deleted row is not found by the inherited key. */
    @Test
    public void aDeletedRowIsNotFoundByAnInheritedKey() throws Exception {
        Run java = run(STAMPED, "java", "layered", "jpa", "");
        String repository = java.file("TagRepository.java");
        assertContains(repository, "SELECT e FROM Tag e WHERE e.tagId = :id AND e.goneAt IS NULL");
        assertContains(repository, "findById(@Param(\"id\") String id)");
    }

    /** What else is written per served entity reads the same key: the client, the ports, GraphQL, the tests. */
    @Test
    public void theRestOfTheApiHasTheChildToo() throws Exception {
        Run client = run(COMPANY, "ts", "layered", "jpa", "");
        assertContains(client.file("SupplierApi.ts"), "companyId: string");

        Run hexagonal = run(STAMPED, "java", "hexagonal", "jpa", "");
        assertContains(hexagonal.file("TagUseCase.java"), "String tagId");
        assertContains(hexagonal.file("TagRepositoryPort.java"), "Optional<Tag> findById(String tagId);");
        assertContains(hexagonal.file("TagRepositoryAdapter.java"), "return repository.findById(tagId);");

        Run settings = run(
                COMPANY,
                "java",
                "layered",
                "jpa",
                lines("    testCode: contract", "    graphql:", "      enable: true", "    schemaInfo: model"));
        assertContains(
                settings.file("SupplierGraphQlController.java"), "@Argument(\"companyId\") @NotNull String companyId");
        assertContains(settings.file("SupplierContractTest.java"), "companyId");
    }

    /** MyBatis and MongoDB read and write a row by a key of the entity's own: no service, and a warning that says so. */
    @Test
    public void aModeThatCannotServeTheChildSaysSo() throws Exception {
        for (String mode : new String[] {"mybatis", "mongo"}) {
            Run java = run(PLAIN, "java", "layered", mode, "");
            assertContains(
                    java.log,
                    "[Memo] @expose gives it no repository, service or controller over mode: " + mode
                            + ": its key memoId is Keyed's - declare the key in Memo itself, or keep this domain on"
                            + " JPA.");
            assertFalse(java.log.contains("[Other] @expose gives it"), java.log);
            assertFalse(java.has("MemoCoreService.java"), mode + ": MemoCoreService.java");
            assertFalse(java.has("MemoController.java"), mode + ": MemoController.java");
            assertFalse(java.file("CrmRepositoryHelper.java").contains("MemoRepository"), mode);
            assertTrue(java.has("OtherController.java"), mode + ": OtherController.java");
        }
        // The key of a parent with a table of its own: MongoDB says the same, MyBatis refuses the child itself.
        assertContains(
                run(COMPANY, "java", "layered", "mongo", "").log,
                "[Supplier] @expose gives it no repository, service or controller over mode: mongo: its key companyId is"
                        + " Company's");
        Run refused = run(COMPANY, "java", "layered", "mybatis", "");
        assertEquals(1, refused.exit);
        assertContains(refused.log, "Supplier: mode: mybatis does not write extends Company");
        assertFalse(refused.log.contains("[Supplier] @expose gives it"), refused.log);
        // Over JPA it is served, and nothing is said.
        assertFalse(run(PLAIN, "java", "layered", "jpa", "").log.contains("gives it no repository"), "JPA");
        // A child with @repository alone: MongoDB and MyBatis name it too; JPA writes it.
        Run repositoryOnly = run(REPOSITORY_ONLY, "java", "layered", "mongo", "");
        assertContains(
                repositoryOnly.log,
                "[Memo] @repository gives it no repository, service or controller over mode: mongo: its key memoId is"
                        + " Keyed's - declare the key in Memo itself, or keep this domain on JPA.");
        assertFalse(repositoryOnly.log.contains("[Other] @repository gives it"), repositoryOnly.log);
        assertFalse(repositoryOnly.file("CrmRepositoryHelper.java").contains("MemoRepository"), "mongo");
        assertTrue(repositoryOnly.file("CrmRepositoryHelper.java").contains("OtherRepository"), "mongo");
        Run mybatis = run(REPOSITORY_ONLY, "java", "layered", "mybatis", "");
        assertContains(
                mybatis.log,
                "[Memo] @repository gives it no repository, service or controller over mode: mybatis: its key memoId is"
                        + " Keyed's");
        assertFalse(mybatis.file("CrmRepositoryHelper.java").contains("MemoRepository"), "mybatis");
        assertTrue(mybatis.file("CrmRepositoryHelper.java").contains("OtherRepository"), "mybatis");
        assertContains(
                run(
                                REPOSITORY_ONLY.replace("@repository @extend", "@service @extend"),
                                "java",
                                "layered",
                                "mybatis",
                                "")
                        .log,
                "[Memo] @service gives it no repository, service or controller over mode: mybatis");
        assertTrue(run(REPOSITORY_ONLY, "java", "layered", "jpa", "")
                .file("CrmRepositoryHelper.java")
                .contains("MemoRepository"));
    }

    /**
     * A child served by the key it inherits gets the access checks of an entity with a key of its own (issue 475,
     * point 4). Twin has its key; Kid has the same fields, the same @access and @owner, and the key of its @abstract
     * parent. What is written to serve them - the CoreService, the service, the controller, the use case, the query
     * port and the adapter - is the same text but for the entity's name, in each language and architecture over JPA.
     */
    @Test
    public void aChildOfAnInheritedKeyChecksAccessAsATwinOfItsOwnKeyDoes() throws Exception {
        String[] checks = {
            "accessAll(\"read\")",
            "accessAll(\"delete\")",
            "accessAll(\"update\")",
            "accessSearch(searchDTO)",
            "ownedOnly(",
            "accessCreate(",
            "accessUpdate(",
            "accessWrite(",
            "\"finish\"",
            "searchCondition(",
            "shown(",
            "shownInList(",
            "create=user, delete=admin, finish=admin, read=owner, update=owner"
        };
        for (String language : new String[] {"java", "kotlin"}) {
            String extension = "java".equals(language) ? ".java" : ".kt";
            for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                String mode = language + " " + architecture;
                Run run = run(TWINS, language, architecture, "jpa", "");
                String twinService = run.file("TwinCoreService" + extension);
                for (String check : checks) assertContains(twinService, check);
                sameButForTheName(mode, run, run, extension, architecture);
            }
        }
    }

    /**
     * The same, for the fields a request must not write as it likes - a password, a field of the administrator's, the
     * owner - which the parent holds: the guards of the twin's service are in the child's, at the same points.
     */
    @Test
    public void aChildChecksTheGuardedFieldsOfItsParentAsATwinOfItsOwnKeyDoes() throws Exception {
        String[] javaGuards = {
            "ownedOnly(",
            "dto.setGrade(new Twin().getGrade())",
            "dto.setGrade(entity.getGrade())",
            "dto.setPin(passwordHasher.hash(dto.getPin()))",
            "accessWrite("
        };
        String[] kotlinGuards = {
            "ownedOnly(",
            "dto.grade = Twin().grade",
            "dto.grade = entity.grade",
            "dto.pin = passwordHasher.hash(it)",
            "accessWrite("
        };
        for (String language : new String[] {"java", "kotlin"}) {
            String extension = "java".equals(language) ? ".java" : ".kt";
            for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                String mode = language + " " + architecture;
                Run run = run(GUARDED, language, architecture, "jpa", lines("    testCode: contract"));
                String twinService = run.file("TwinCoreService" + extension);
                for (String guard : "java".equals(language) ? javaGuards : kotlinGuards) {
                    assertContains(twinService, guard);
                }
                // The member signs in, so the contract tests hold the @access cases, not only the length tests.
                assertContains(
                        run.file("TwinContractTest" + extension), "read=owner: a USER is let in on a row of theirs");
                sameButForTheName(mode, run, run, extension, architecture, "ContractTest");
            }
        }
    }

    /**
     * The sign-in of a member whose key is its parent's is the sign-in of a member with a key of its own. The key is a
     * string the request gives, so the check has something to say. Compared, Kid's as Twin's but for the name: the
     * CoreService, the service, the controller (the sign-in endpoint), the session refresh of @signin(refresh=request),
     * the architecture's parts, the contract tests, and the warning of the check about a row keyed 'me'.
     */
    @Test
    public void aSignInChildWorksAsATwinOfItsOwnKeyDoes() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            String extension = "java".equals(language) ? ".java" : ".kt";
            for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                String mode = language + " " + architecture;
                String config = lines("    testCode: contract");
                Run twin = run(signIn("Twin", false), language, architecture, "jpa", config);
                Run kid = run(signIn("Kid", true), language, architecture, "jpa", config);
                assertContains(twin.file("TwinController" + extension), "signIn");
                assertContains(twin.file("TwinSessionRefresh" + extension), "Refresh");
                assertContains(twin.file("TwinContractTest" + extension), "delete=admin: a visitor is refused");
                sameButForTheName(mode, twin, kid, extension, architecture, "ContractTest", "SessionRefresh");
                String twinSaid = said(twin.log, "Twin");
                assertContains(twinSaid, "a row keyed 'me'");
                assertEquals(twinSaid, said(kid.log, "Kid").replace("Kid", "Twin"), mode + ": what they said");
            }
        }
    }

    /** The warnings a generation printed about the entity: the lines with "] Name:", as "[Crm] Name: ...". */
    private static String said(String log, String name) {
        return Stream.of(log.split("\n"))
                .filter(line -> line.contains("] " + name + ":"))
                .collect(Collectors.joining("\n"));
    }

    /** What serves the entity: Kid's is Twin's but for the entity's name (the twin's run, the child's run). */
    private static void sameButForTheName(
            String mode, Run twinRun, Run kidRun, String extension, String architecture, String... moreParts)
            throws IOException {
        List<String> served = new ArrayList<String>();
        served.add("CoreService");
        served.add("Service");
        served.add("Controller");
        if (!"layered".equals(architecture)) {
            served.add("QueryPort");
            served.add("RepositoryAdapter");
            served.add("RepositoryPort");
        }
        if ("hexagonal".equals(architecture)) served.add("UseCase");
        served.addAll(Arrays.asList(moreParts));
        for (String part : served) {
            String twinText = twinRun.file("Twin" + part + extension);
            String kidText = kidRun.file("Kid" + part + extension)
                    .replace("Kid", "Twin")
                    .replace("kid", "twin")
                    .replace("KID", "TWIN");
            String message = mode + ": Kid" + part + " is not Twin" + part + " with the name changed";
            if (part.equals("ContractTest")) {
                assertSameTestMethods(twinText, kidText, message);
            } else {
                assertEquals(twinText, kidText, message);
            }
        }
    }

    /**
     * The contract tests of the two are the same, each test method whole, but for the order of the methods: they
     * follow the order of the fields, and an inherited key comes after the entity's own. A case that moved from one
     * method into another, or that one has twice, is found. What comes before the first test is the same text.
     */
    private static void assertSameTestMethods(String twinText, String kidText, String message) {
        List<String> twinMethods = testMethods(twinText);
        List<String> kidMethods = testMethods(kidText);
        assertEquals(twinMethods.remove(0), kidMethods.remove(0), message + " (before the first test)");
        Collections.sort(twinMethods);
        Collections.sort(kidMethods);
        assertEquals(twinMethods, kidMethods, message);
    }

    /** The text before the first @Test, then each @Test method as it is written (the class's closing brace left out). */
    private static List<String> testMethods(String text) {
        String withoutClosingBrace = text.replaceFirst("\\}\\s*$", "");
        List<String> methods = new ArrayList<String>();
        for (String method : withoutClosingBrace.split("(?m)^(?=    @Test$)")) methods.add(method.trim());
        return methods;
    }

    /** The generated service test of the child (testCode: "true", Kotlin) addresses its rows by the key it inherits. */
    @Test
    public void theServiceTestOfTheChildNamesTheKeyItInherits() throws Exception {
        String config = lines("    testCode: \"true\"");
        String test = run(PLAIN, "kotlin", "layered", "jpa", config).file("MemoServiceTest.kt");
        assertContains(test, "dto.memoId = \"SampleMemo\"");
        assertContains(test, "val memoId = \"SampleMemo\"");
        assertContains(test, "service.findById(memoId)");
        assertContains(test, "Sort.by(Sort.Direction.ASC, \"MemoId\")");
    }

    /**
     * A row that needs a Tag - by a reference, and by a command's parameter named for it - is sent a Tag the test
     * makes first, through the child's endpoint and by the key it inherits.
     */
    @Test
    public void aContractTestMakesTheRowOfTheChildThroughItsEndpoint() throws Exception {
        String test = run(NOTES, "java", "hexagonal", "jpa", lines("    testCode: contract"))
                .file("NoteContractTest.java");
        assertContains(test, "private static final String TAG = \"/api/crm/tag\";");
        assertContains(test, "return obj(\"tagId\", text(10));");
        assertContains(test, "return obj(\"tagId\", createdId(TAG, newTag(), \"tagId\"), \"text\", text(12));");
        assertContains(
                test,
                "command(NOTE, id, \"move\", obj(\"tagId\", createdId(TAG, newTag(), \"tagId\"), \"text\", text(12)))");
        String kotlin = run(NOTES, "kotlin", "hexagonal", "jpa", lines("    testCode: contract"))
                .file("NoteContractTest.kt");
        assertContains(kotlin, "createdId(TAG, newTag(), \"tagId\")");
    }

    /** A Tag the API does not create (@readonly) cannot be made first: the Note that needs one is not tested, and says so. */
    @Test
    public void aContractTestDoesNotMakeARowThroughAnEndpointTheApiLacks() throws Exception {
        Run run = run(
                NOTES.replace(
                        "meta: entity @expose @extend(Stamped)", "meta: entity @expose @readonly @extend(Stamped)"),
                "java",
                "hexagonal",
                "jpa",
                lines("    testCode: contract"));
        assertContains(run.log, "Note: tag: it needs a Tag, which the API does not create");
        assertFalse(run.has("NoteContractTest.java"), "NoteContractTest.java");
    }

    /**
     * A child whose search answers with a @searchResult DTO that shows no key: the rows of its export cannot be told
     * apart, and the contract tests say so by the key the child inherits, without a test of the export.
     */
    @Test
    public void aSearchAnswerWithoutTheInheritedKeyIsSaidByTheContractTests() throws Exception {
        String model = PLAIN.replace(
                        "meta: entity @expose @extend(Keyed)",
                        "meta: entity @expose(20, methods=\"create,read,search,update,delete,export\") @extend(Keyed)")
                + lines(
                        "dto:",
                        "  MemoRow:",
                        "    meta: dto @searchResult(entity=Memo)",
                        "    fields:",
                        "      memoId: --");
        Run run = run(model, "java", "layered", "jpa", lines("    testCode: contract"));
        assertEquals(0, run.exit, run.log);
        assertContains(run.file("MemoController.java"), "/export");
        assertFalse(run.file("MemoContractTest.java").contains("export"), "the export is not tested");
        assertContains(
                run.file("CrmContractSupport.java"),
                "Memo export: its search answers with MemoRow, which shows no memoId to tell the rows of the file by");
    }

    // ------------------------------------------------------------------

    /** One generation: its exit code, what it printed and the files it left. */
    private static final class Run {
        final Path project;
        final int exit;
        final String log;

        Run(Path project, int exit, String log) {
            this.project = project;
            this.exit = exit;
            this.log = log;
        }

        boolean has(String fileName) throws IOException {
            return !named(fileName).isEmpty();
        }

        String file(String fileName) throws IOException {
            List<Path> hits = named(fileName);
            assertEquals(1, hits.size(), fileName + ": " + hits + "\n" + log);
            return new String(Files.readAllBytes(hits.get(0)), StandardCharsets.UTF_8);
        }

        private List<Path> named(String fileName) throws IOException {
            try (Stream<Path> files = Files.walk(project)) {
                return files.filter(p -> p.getFileName().toString().equals(fileName))
                        .collect(Collectors.toList());
            }
        }
    }

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.ts"
    };

    private static Run run(String model, String language, String architecture, String mode, String config)
            throws Exception {
        Path project = Files.createTempDirectory("elcore-inherited-key-service");
        projects.add(project);
        Path domain = project.resolve("src/main/resources/blueprint/crm");
        Files.createDirectories(domain.resolve("model"));
        String env = lines(
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: crm",
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta");
        env += config + lines("  namespace:", "    base: io.acme.crm");
        Files.write(domain.resolve("env.yml"), env.getBytes(StandardCharsets.UTF_8));
        Files.write(domain.resolve("model/model.yml"), model.getBytes(StandardCharsets.UTF_8));

        String[] saved = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        int exit;
        try {
            for (String key : KEYS) System.clearProperty(key);
            System.setProperty("elasticore.base.path", new File(project.toString()).getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.rules.force", "true");
            if ("ts".equals(language)) {
                System.setProperty("elasticore.rules.ts", "true");
            } else {
                System.setProperty("elasticore.language", language);
                System.setProperty("elasticore.rules.v3", "true");
            }
            System.setOut(new PrintStream(log, true, "UTF-8"));
            exit = CheckedRun.run();
        } finally {
            System.setOut(out);
            for (int i = 0; i < KEYS.length; i++) {
                if (saved[i] == null) System.clearProperty(KEYS[i]);
                else System.setProperty(KEYS[i], saved[i]);
            }
        }
        return new Run(project, exit, log.toString("UTF-8"));
    }

    private static void assertContains(String text, String part) {
        assertTrue(text.contains(part), () -> "no \"" + part + "\" in:\n" + text);
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }
}
