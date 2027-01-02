package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.EnumSpec;
import io.elasticore.base.model.pub.rules.EnumValues;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.base.AccessExpression;
import io.elasticore.base.model.pub.rules.base.ControllerBaseRules;
import io.elasticore.base.model.pub.rules.base.DtoBaseRules;
import io.elasticore.base.model.pub.rules.base.DtoDefaults;
import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.base.FieldDoc;
import io.elasticore.base.model.pub.rules.base.MaskedFields;
import io.elasticore.base.model.pub.rules.base.ServiceAccessRules;
import io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules;
import io.elasticore.base.model.pub.rules.ddd.DddCommandRules;
import io.elasticore.base.model.pub.rules.ddd.DddInvariantRules;
import io.elasticore.base.model.pub.rules.ddd.DddStateRules;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The contract tests ({@code testCode: "contract"} in env.yml): what the DSL
 * declares of each entity, checked over the project's own API.
 *
 * <pre>
 *   states:            each move allowed from every state it lists (2xx, the state
 *                      moved, a @stamp set) and refused from a state it does not
 *                      (409, code state.Entity.field.command); a new row starts in
 *                      the initial state
 *   !                  required: sent as null, refused (400, the field, NotNull) - not a field
 *                      with a default, which a create may leave out
 *   string(n), length  the length passes, one past it is refused (400, Size)
 *   min, max           the bound passes, one past it is refused (400, Min/Max or
 *                      DecimalMin/DecimalMax)
 *   pattern            a value that matches passes, one that does not is refused
 *                      (400, Pattern); with leading lookaheads, one that matches the
 *                      rest and misses a lookahead
 *   notblank, email    text passes, blank text is refused (400, NotBlank); an
 *                      address passes, the address without its @ is refused (400,
 *                      Email)
 *   past, future       a year ago (a year from now) passes, two days ahead (ago) on
 *                      a date, a day on a datetime or timestamp, is
 *                      refused (400, Past, PastOrPresent, Future, FutureOrPresent)
 *   minsize            that many members pass, one fewer is refused (400, Size)
 *   invariant          a field compared with a number, a collection's size, a
 *                      field that must be set: the boundary passes, one past it is
 *                      refused (422, code invariant.Entity....)
 *   mask (@Mask)       the read and the search show what the field's MaskType makes of
 *                      the value sent; the masked text an update sends back keeps the
 *                      stored value, a new value replaces it (issue 270)
 *   encrypt            the column holds no plain value - it decrypts to the value sent;
 *                      with @search(eq) a search by the value finds the row, by another not
 *   export             the file holds the rows the search answers with the same body, in
 *                      its order (sorted by the key, which every response shows); as many
 *                      rows as elasticore.export.max-rows are written, one more is refused
 *                      (400, export.too-many-rows) before anything is written
 * </pre>
 *
 * One test class per entity, each extending one support class per domain:
 * the support class carries the @SpringBootTest, so every class starts the
 * same application (Spring caches it for the suite), and every request goes
 * through it - request(...) is where a project adds what every request needs
 * (a CSRF token), signIn() how it signs in. All of them are written once
 * (the generate-once marker) and merged when the DSL changes, as the
 * architecture test is. Each test makes its own rows, with unique values,
 * and checks the status and the problem's code - never the message.
 *
 * A row the generator cannot build is said where it knows (the summary
 * counts it as skipped); one the application refuses at run time aborts the
 * test with the reason (Assumptions.abort), never fails it.
 */
final class ContractTestSource {

    /** The environment variable a MongoDB domain's tests read their server from. */
    static final String MONGO_URI = "ELASTICORE_IT_MONGODB_URI";

    /** One file: the class and its source. */
    static final class Source {
        final String className;
        final String text;
        final int tests;
        /** The domain's support class: the one the test classes call. */
        final boolean support;
        /**
         * The class with fewer tests, for a support class kept without the members of some - of @access,
         * of the mask and the encryption: the first whose members the kept class has is written. Empty when
         * every test calls only what any support class has.
         */
        final List<Fallback> fallbacks = new ArrayList<Fallback>();

        Source(String className, String text, int tests) {
            this(className, text, tests, false);
        }

        Source(String className, String text, int tests, boolean support) {
            this.className = className;
            this.text = text;
            this.tests = tests;
            this.support = support;
        }
    }

    /** A test class without some of its tests: its text ("" for none left), how many it has, and what it leaves out. */
    static final class Fallback {
        final String text;
        final int tests;
        /** "the tests of @access", as the summary says what is not written. */
        final String omitted;

        Fallback(String text, int tests, String omitted) {
            this.text = text;
            this.tests = tests;
            this.omitted = omitted;
        }
    }

    /** What a domain asks of the run: its language and store, and what its rules write. */
    static final class Settings {
        boolean kotlin;
        boolean boot4;
        boolean mongo;
        /** The lifecycles are written (states: - the domain-model rule sets, or a layered CoreService). */
        boolean lifecycles;
        /** The root's @invariant is checked (the domain-model rule sets). */
        boolean invariants;
        /** A split root's commands get endpoints, and one with nothing editable no update (the domain-model rule sets). */
        boolean commands;
        /** mode: mybatis - the schema is the application's, no Hibernate makes it. */
        boolean mybatis;
        /** The application the tests start, when Spring would not find it from their package; null when it would. */
        String application;
        /**
         * The domain's support class on disk - the project's - declares newSignInRow(role): the callers are
         * made by it and signed in through the generated sign-in, whatever the model could build.
         */
        boolean signInRowWritten;

        /**
         * The domain's support class on disk - the project's - or null: where it declares new&lt;Entity&gt;Row(),
         * the rows of that entity a test needs are made by it, not by a create of the model's row (issue 358).
         */
        String supportText;

        /**
         * Reads which of the domain-model rule sets the run selected. The rule
         * sets are named here, not in the runner, which knows none of them.
         */
        void readRuleSets(java.util.function.Predicate<Class<?>> selected) {
            // In layered, the CoreService writes them (issue 320).
            lifecycles = selected.test(DddStateRules.class)
                    || (selected.test(io.elasticore.base.model.pub.rules.base.ServiceStateRules.class)
                            && SpecFactory.lifecyclesInService());
            invariants = selected.test(DddInvariantRules.class);
            commands = selected.test(DddCommandRules.class);
        }
    }

    private final List<ECoreModel> models;

    /** The entities whose controller this run wrote, as domain:Entity (key). */
    private final Set<String> served;

    /** What the summary says: the tests written, and what was not with why. */
    int written;

    /** Why the sign-in's principal of the last domain asked was not built, as the summary says it; null when it was. */
    private String principalProblem;

    /**
     * Where the principal could not be built from the model but the run has a sign-in to sign one in
     * through: the entity, so the summary and the support class say what to write (newSignInRow).
     */
    private EntitySpec signInRowWanted;

    final List<String> skipped = new ArrayList<String>();

    /** The specs of the run's entities, as domain:Entity - two domains may each have a Customer. */
    private final Map<String, EntitySpec> specs = new HashMap<String, EntitySpec>();

    /** Each spec's DTO, and the model each spec was read from: by the spec itself, never by a name. */
    private final java.util.IdentityHashMap<EntitySpec, EntitySpec> dtos =
            new java.util.IdentityHashMap<EntitySpec, EntitySpec>();

    private final java.util.IdentityHashMap<EntitySpec, ECoreModel> modelOf =
            new java.util.IdentityHashMap<EntitySpec, ECoreModel>();

    /** The model of the domain being written: an entity's name is looked up there first. */
    private ECoreModel current;

    /** The key an entity is known by in the run: its domain and its name. */
    static String key(ECoreModel model, String entityName) {
        return model.getInternalDomainName() + ":" + entityName;
    }

    /** The entities whose controller this run wrote with POST /export, as domain:Entity (key). */
    private final Set<String> exported;

    /** The entities whose controller this run wrote with PUT /batch, and with POST /delete, as domain:Entity (key). */
    private final Set<String> batchUpdated;

    private final Set<String> batchDeleted;

    ContractTestSource(
            List<ECoreModel> models,
            Set<String> served,
            Set<String> exported,
            Set<String> batchUpdated,
            Set<String> batchDeleted) {
        this.models = models;
        this.served = served;
        this.exported = exported;
        this.batchUpdated = batchUpdated;
        this.batchDeleted = batchDeleted;
    }

    // ---- the domain -------------------------------------------------------------------

    /**
     * The domain's files: the support class, and a test class for each entity
     * with something to test. Empty when there is nothing.
     */
    List<Source> domain(ECoreModel model, String domainName, List<EntitySpec> own, String pkg, Settings s) {
        current = model;
        for (EntitySpec e : own) {
            specs.put(key(model, e.getName()), e);
            modelOf.put(e, model);
        }
        String support = supportClassName(domainName, own);
        Lang lang = new Lang(s.kotlin);

        List<EntityTests> planned = new ArrayList<EntityTests>();
        privacySkipped.clear();
        exportSkipped.clear();
        answerSkipped.clear();
        boolean asks = false;
        for (EntitySpec e : own) {
            if (!testable(e)) continue;
            EntityTests t = new EntityTests(e, lang, s);
            t.support = support;
            if (!t.plan()) continue;
            planned.add(t);
            asks |= (t.guarded && !t.tests.isEmpty()) || t.declaresAccess();
        }
        // Whom the tests sign in: asked where an entity with tests asks who is calling, or declares @access.
        Principal principal = asks ? principal(lang, s, support) : null;
        String noPrincipal = principal == null ? principalProblem : null;
        EntitySpec wanted = principal == null && asks ? signInRowWanted : null;
        accessSkipped.clear();
        boolean callers = false;
        for (EntityTests t : planned) {
            t.access(principal, noPrincipal);
            callers |= t.accessTests > 0;
        }
        // The sign-in's answers, where the support class signs callers in: those of the entity they sign in as.
        if (callers) {
            for (EntityTests t : planned) t.signInAnswers(principal);
        }
        List<Source> out = new ArrayList<Source>();
        boolean guarded = false;
        boolean access = false;
        boolean system = false;
        Privacy privacy = new Privacy(privacySkipped);
        Export export = new Export(exportSkipped);
        Answers answers = new Answers(answerSkipped);
        // Nobody signed in: the rows of an @owner entity are made by the application itself, without their owner.
        Map<String, String[]> unowned = new LinkedHashMap<String, String[]>();
        for (EntityTests t : planned) {
            if (t.tests.isEmpty()) continue;
            guarded |= t.guarded;
            access |= t.declaresAccess();
            written += t.tests.size();
            system |= t.accessTests > 0 && t.systemRows;
            privacy.tests |= t.privacyTests > 0;
            privacy.stored |= t.storedTests;
            privacy.decrypted |= t.decryptedTests;
            privacy.puts |= t.putTests > 0;
            export.tests |= t.exportTests > 0 || t.exportAccessTests > 0 || t.answerExportTests > 0;
            export.compared |= t.exportTests > 0 || t.exportAccessTests > 0;
            export.masked |= t.maskedExportTests;
            export.access |= t.exportAccessTests > 0;
            answers.tests |= t.answerTests > 0;
            answers.reads |= t.answerReads;
            answers.signIn |= t.signInAnswerTests > 0;
            answers.file |= t.answerExportTests > 0;
            if (principal == null) withoutOwner(t, unowned);
            Source src =
                    new Source(t.e.getName() + "ContractTest", t.render(pkg, support, Groups.FULL), t.tests.size());
            fallbacks(t, pkg, support, src);
            out.add(src);
        }
        if (out.isEmpty()) return out;
        Access a = new Access(callers, access, accessSkipped);
        a.system = system;
        a.signInRow = wanted;
        a.unowned.putAll(unowned);
        for (EntityTests t : planned) {
            if (t.tests.isEmpty()) continue;
            for (Builder b : t.builders.values()) {
                String member = rowMember(b.name) + "()";
                if (b.project && !a.rows.contains(member)) a.rows.add(member);
            }
        }
        out.add(
                0,
                new Source(
                        support,
                        supportClass(
                                pkg,
                                support,
                                domainName,
                                s,
                                lang,
                                guarded,
                                guarded ? principal : null,
                                a,
                                privacy,
                                export,
                                answers),
                        0,
                        true));
        return out;
    }

    /**
     * The tests whose members a kept support class may lack, by group: of @access, of @Mask and @encrypt,
     * of the export, and the cases of @access sent to the export and to the batch endpoints. A test class is
     * written with the groups whose members the kept class has.
     */
    static final class Groups {
        static final int ACCESS = 1;
        static final int PRIVACY = 2;
        static final int EXPORT = 4;
        static final int ALL = ACCESS | PRIVACY | EXPORT;

        /**
         * The read-back after a refused write, inside the tests of @access: a class kept without its members is
         * written without it, and loses no test. Not part of ALL: it is no tests, but lines of some.
         */
        static final int READ_BACK = 8;

        /** The cases of @access sent to the export: tests inside those of @access and of the export. */
        static final int EXPORT_ACCESS = 16;

        /** The cases of @access sent to the batch endpoints: tests inside those of @access. */
        static final int BATCH = 32;

        /**
         * The tests of what no answer shows (@password, @writeonly, @nooutput): one group - the sign-in's among
         * them, which are inside those of @access too, and the export's, inside those of the export.
         */
        static final int ANSWER_GUARD = 64;

        /** Everything a test class holds. */
        static final int FULL = ALL | READ_BACK | EXPORT_ACCESS | BATCH | ANSWER_GUARD;

        /**
         * The groups left out, tried in this order: the fewest first, so the most tests are kept. The tests of
         * what no answer shows go first, then the cases sent to the export and to the batch endpoints, then the
         * read-back (lines of tests, not tests), then the older groups; the read-back needs no saying where the
         * tests of @access are left out.
         */
        static final int[] LEFT_OUT = leftOut();

        /**
         * The sets of the tests a class may be written without, each of the older ones with every set of the
         * three newest groups added to it, the plain one first: the class is then written with as many of them as
         * the support class has the members of.
         */
        private static int[] leftOut() {
            int[] older = {
                0,
                READ_BACK,
                PRIVACY,
                PRIVACY | READ_BACK,
                ACCESS,
                EXPORT,
                EXPORT | READ_BACK,
                ACCESS | PRIVACY,
                PRIVACY | EXPORT,
                PRIVACY | EXPORT | READ_BACK,
                ACCESS | EXPORT,
                ALL
            };
            Set<Integer> sets = new LinkedHashSet<Integer>();
            for (int set : older) {
                for (int inside : new int[] {0, EXPORT_ACCESS, BATCH, EXPORT_ACCESS | BATCH}) {
                    for (int answers : new int[] {0, ANSWER_GUARD}) {
                        if ((set | inside | answers) != 0) sets.add(set | inside | answers);
                    }
                }
            }
            int[] out = new int[sets.size()];
            int n = 0;
            for (int set : sets) out[n++] = set;
            return out;
        }

        private Groups() {}

        /** What the summary says is not written: "the tests of @access, @Mask and @encrypt". */
        static String omitted(int groups) {
            List<String> names = new ArrayList<String>();
            if ((groups & ACCESS) != 0) names.add("@access");
            if ((groups & PRIVACY) != 0) names.add("@Mask and @encrypt");
            String of = String.join(", ", names);
            List<String> parts = new ArrayList<String>();
            if ((groups & ALL) != 0) {
                if ((groups & EXPORT) == 0) parts.add("the tests of " + of);
                else
                    parts.add(
                            names.isEmpty() ? "the tests of the export" : "the tests of " + of + " and of the export");
            }
            // The cases of @access sent to the export or the batch endpoints go with the tests of @access, and the
            // export's with its own.
            if ((groups & (ACCESS | EXPORT)) == 0 && (groups & EXPORT_ACCESS) != 0) {
                parts.add("the tests of @access on the export");
            }
            if ((groups & ACCESS) == 0 && (groups & BATCH) != 0)
                parts.add("the tests of @access on the batch endpoints");
            // Where the tests of @access are left out, so is what they read back.
            if ((groups & READ_BACK) != 0 && (groups & ACCESS) == 0) {
                parts.add("the read-backs of the refused writes of @access");
            }
            if ((groups & ANSWER_GUARD) != 0) parts.add("the tests of what no answer shows");
            if (parts.isEmpty()) return null;
            String last = parts.remove(parts.size() - 1);
            return parts.isEmpty() ? last : String.join(", ", parts) + " and " + last;
        }
    }

    /**
     * The test class with fewer tests, for a support class kept without the members of some groups: each
     * set of the groups the class has tests of left out, the fewest first; the last, with none of them,
     * is empty where no other test is left.
     */
    private static void fallbacks(EntityTests t, String pkg, String support, Source src) {
        int present = (t.accessTests > 0 ? Groups.ACCESS : 0)
                | (t.privacyTests > 0 ? Groups.PRIVACY : 0)
                | (t.exportTests > 0 || t.answerExportTests > 0 ? Groups.EXPORT : 0)
                | (t.readBackTests > 0 ? Groups.READ_BACK : 0)
                | (t.exportAccessTests > 0 ? Groups.EXPORT_ACCESS : 0)
                | (t.batchTests > 0 ? Groups.BATCH : 0)
                | (t.answerTests > 0 ? Groups.ANSWER_GUARD : 0);
        if (present == 0) return;
        for (int dropped : Groups.LEFT_OUT) {
            // Only sets of the groups there are; all of them - the largest - comes last.
            if ((dropped & ~present) != 0) continue;
            int kept = t.written(Groups.FULL & ~dropped).size();
            // Without its tests of @access, a class has no read-back and no case of theirs left - nor a test of what
            // no answer shows where the sign-in's are all it has; without the export's, none of its.
            int gone = dropped;
            if ((dropped & Groups.ACCESS) != 0) gone |= Groups.READ_BACK | Groups.EXPORT_ACCESS | Groups.BATCH;
            if ((dropped & Groups.ACCESS) != 0 && t.answerTests == t.signInAnswerTests) gone |= Groups.ANSWER_GUARD;
            if ((dropped & Groups.EXPORT) != 0) gone |= Groups.EXPORT_ACCESS;
            String text =
                    (gone & present) == present && kept == 0 ? "" : t.render(pkg, support, Groups.FULL & ~dropped);
            src.fallbacks.add(new Fallback(text, kept, Groups.omitted(dropped)));
        }
    }

    /**
     * The rows the test class makes that hold no owner: nobody is signed in, so the application itself makes
     * them (CurrentUser.runAsSystem), and the server sets an @owner it does not know. Each such entity, by
     * its API's path, with what the summary says of it - a 5xx answer on one of its rows aborts the test,
     * for the application's own code may need the owner; any other answer is checked as ever. Each holds
     * the summary's reason and how the abort names it ("Verification @owner(member)").
     */
    private void withoutOwner(EntityTests t, Map<String, String[]> unowned) {
        for (Builder b : t.builders.values()) {
            // A row the project makes, its way: not one the tests send without its owner.
            if (b.project) continue;
            String declared = b.e.metaValue("owner");
            if (declared == null || declared.trim().isEmpty()) continue;
            FieldSpec owner = ServiceAccessRules.ownerField(b.e);
            if (owner != null) {
                // The row's own key (a principal's), or an owner the row is sent with: it has one.
                if (b.e.servedKey().size() == 1 && b.e.servedKey().get(0).name().equals(owner.name())) continue;
                boolean sent = false;
                for (String[] kv : b.fields) sent |= kv[0].equals(json(owner));
                if (sent) continue;
            }
            String path = path(b.e);
            if (unowned.containsKey(path)) continue;
            String why = b.e.getName() + ": its rows are made without their owner (@owner(" + declared.trim()
                    + ")) - nobody can be signed in, so the application itself makes them; a 5xx answer on such a"
                    + " row aborts the test rather than fails it";
            unowned.put(path, new String[] {why, b.e.getName() + " @owner(" + declared.trim() + ")"});
            skip(why);
        }
    }

    /** What the support class holds of @Mask and @encrypt: the members their tests call, and what is not tested and why. */
    static final class Privacy {
        /** Some test of @Mask or @encrypt is written: read, search, put and the checks of a masked answer. */
        boolean tests;
        /** Some test reads a value as the database holds it (stored). */
        boolean stored;
        /** Some test decrypts what the database holds (decrypted, assertEncrypted). */
        boolean decrypted;

        /**
         * Some test checks a field through PUT, on a row the project made (issue 358): the support class has put
         * and assertUpdated - which the tests of @Mask bring with them, where there are any.
         */
        boolean puts;

        final List<String> skipped;

        Privacy(List<String> skipped) {
            this.skipped = new ArrayList<String>(skipped);
        }
    }

    /** What the support class holds of the export: the members its tests call, and what is not tested and why. */
    static final class Export {
        /** Some test of the export is written: the export, the search's rows, the checks of the file. */
        boolean tests;

        /**
         * Some of them are the export's own, or its cases of @access - not only the tests of what no answer shows: the
         * file compared with the search, and elasticore.export.max-rows.
         */
        boolean compared;

        /** Some test checks a field masked in lists only (@Mask scope LIST) in the file: assertExportedMasked. */
        boolean masked;

        /** Some case of @access is sent to the export: exporting, and the checks of the file as a caller sees it. */
        boolean access;

        final List<String> skipped;

        Export(List<String> skipped) {
            this.skipped = new ArrayList<String>(skipped);
        }
    }

    /** What the support class holds of what no answer shows: the members its tests call, and what is not tested and why. */
    static final class Answers {
        /** Some test of what no answer shows is written: assertShowsNone and its readers of an answer and a file. */
        boolean tests;

        /** Some of them read, search or update the row: read, search, put and assertUpdated. */
        boolean reads;

        /** Some of them ask the generated sign-in: signInAnswer. */
        boolean signIn;

        /** Some of them look in the export's file. */
        boolean file;

        final List<String> skipped;

        Answers(List<String> skipped) {
            this.skipped = new ArrayList<String>(skipped);
        }
    }

    /** What the support class says and holds of @access: the callers it signs in, what is not tested and why. */
    static final class Access {
        final boolean callers;
        final boolean declared;
        final List<String> skipped;
        /** Some test makes its rows as the application itself (asTheSystem): no administrator signs in. */
        boolean system;
        /** The sign-in entity whose callers newSignInRow(role) would make, where nobody can be signed in; else null. */
        EntitySpec signInRow;
        /**
         * The entities whose rows are made without their owner - nobody is signed in - by their API's path,
         * and what the summary says of each: a 5xx answer on such a row aborts the test.
         */
        final Map<String, String[]> unowned = new LinkedHashMap<String, String[]>();

        /** The members of the project's that make the rows of an entity its way: newNoticeRow (issue 358). */
        final List<String> rows = new ArrayList<String>();

        Access(boolean callers, boolean declared, List<String> skipped) {
            this.callers = callers;
            this.declared = declared;
            this.skipped = new ArrayList<String>(skipped);
        }
    }

    /** The members of a list of values sent as a number, num("1"): the whole and decimal types a member may be. */
    private static final Set<String> NUMBERS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "Long",
            "long",
            "Integer",
            "int",
            "Short",
            "short",
            "Byte",
            "byte",
            "BigInteger",
            "BigDecimal",
            "Double",
            "double",
            "Float",
            "float"));

    /** Jackson's annotations, by the name a dto: line may give them. */
    private static final String JACKSON = "com.fasterxml.jackson.annotation.";

    /** {@code [a.b.]Access.WRITE_ONLY}: the access a JsonProperty gives a value it only reads. */
    private static final java.util.regex.Pattern WRITE_ONLY_ACCESS =
            java.util.regex.Pattern.compile("^(?:[A-Za-z_$][A-Za-z0-9_$]*\\.)*Access\\.WRITE_ONLY$");

    /**
     * Whether JSON leaves the value out, so the export's file has no column of it: ignored (@jsonignore, @ignore), or
     * told so by a native dto: line - JsonIgnore with no argument or true, JsonProperty whose access is WRITE_ONLY.
     */
    private static boolean outOfJson(Field f) {
        if (f.hasAnnotation("jsonignore", "ignore")) return true;
        Map<String, Annotation> map = f.getAnnotationMap();
        if (map == null) return false;
        for (Map.Entry<String, Annotation> en : map.entrySet()) {
            if (!en.getKey().contains("dto:") || en.getKey().contains("jpa:")) continue;
            String line = String.valueOf(en.getValue());
            Map<String, String> ignore = MaskedFields.argumentsOf(line, JACKSON + "JsonIgnore");
            if (ignore != null && (ignore.isEmpty() || (ignore.size() == 1 && "true".equals(ignore.get("value")))))
                return true;
            Map<String, String> property = MaskedFields.argumentsOf(line, JACKSON + "JsonProperty");
            if (property != null
                    && property.get("access") != null
                    && WRITE_ONLY_ACCESS.matcher(property.get("access")).matches()) return true;
        }
        return false;
    }

    // ---- what a kept support class holds -----------------------------------------------

    /** The support members a test class may call, by name. */
    private static final String[] MEMBERS = {
        "post",
        "command",
        "create",
        "createdId",
        "given",
        "assertMoved",
        "assertCreated",
        "assertRefused",
        "assertFieldError",
        "assertValue",
        "assertStamped",
        "text",
        "email",
        "num",
        "serial",
        "vary",
        "obj",
        "list",
        "withValue",
        "sentBy",
        "reading",
        "searching",
        "creating",
        "updating",
        "deleting",
        "batchUpdating",
        "batchDeleting",
        "commanding",
        "createdIdBy",
        "assertAllowed",
        "assertDenied",
        "assertFinds",
        "assertMisses",
        "readAsTheSystem",
        "assertUnchanged",
        "asTheSystem",
        "read",
        "search",
        "put",
        "assertUpdated",
        "digits",
        "masked",
        "assertMasked",
        "assertFoundMasked",
        "assertFound",
        "assertNotFound",
        "stored",
        "assertStored",
        "decrypted",
        "assertEncrypted",
        "exportOf",
        "exporting",
        "assertExported",
        "assertNotExported",
        "exportAtMost",
        "searched",
        "exportedRows",
        "assertSameRows",
        "assertWritten",
        "assertTooManyRows",
        "assertExportedMasked",
        "assertShowsNone",
        "signInAnswer"
    };

    /**
     * The first member the test class calls that the support class on disk does
     * not declare - a support class of the project's own, kept by a merge
     * without what this run added to it - as the summary names it; null when it
     * declares them all.
     */
    static String lacking(String supportText, String testText, boolean kotlin) {
        String support = supportText.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
        String test = testText.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
        if (java.util.regex.Pattern.compile("\\bsignIn\\(\\s*[^)\\s]")
                .matcher(test)
                .find()) {
            String declared = kotlin
                    ? "\\bfun\\s+signIn\\s*\\(\\s*\\w+\\s*:\\s*String\\??\\s*\\)"
                    : "\\bsignIn\\s*\\(\\s*(?:final\\s+)?String\\s+\\w+\\s*\\)\\s*(?:throws[^{;]*)?\\{";
            if (!java.util.regex.Pattern.compile(declared).matcher(support).find()) return "signIn(String)";
        }
        if (!kotlin
                && java.util.regex.Pattern.compile("\\bCaller\\s+\\w+\\s*=")
                        .matcher(test)
                        .find()
                && !java.util.regex.Pattern.compile("\\bclass\\s+Caller\\b")
                        .matcher(support)
                        .find()) {
            return "Caller";
        }
        for (String name : MEMBERS) {
            if (!java.util.regex.Pattern.compile("(?<![\\w.])" + name + "\\s*[({]")
                    .matcher(test)
                    .find()) continue;
            String declared = kotlin
                    ? "\\bfun\\s+(?:<[^>]*>\\s*)?" + name + "\\s*\\("
                    : "(?m)^[ \\t]*(?!return\\b|new\\b|throw\\b|else\\b)(?:[\\w.<>\\[\\],?]+\\s+)+" + name
                            + "\\s*\\([^;{]*\\)\\s*(?:throws[^{;]*)?\\{";
            if (!java.util.regex.Pattern.compile(declared).matcher(support).find()) return name + "(...)";
        }
        return null;
    }

    /** The member a project writes in its support class to make the row of a caller of a role. */
    static final String SIGN_IN_ROW = "newSignInRow";

    /** How it is declared, as the summary and the support class's comment tell a developer to write it. */
    static String signInRowSignature(boolean kotlin) {
        return kotlin
                ? "protected fun " + SIGN_IN_ROW + "(role: String?): Map<String, Any?>"
                : "protected Map<String, Object> " + SIGN_IN_ROW + "(String role) throws Exception";
    }

    /**
     * Whether the support class - the project's, as it is on disk - declares newSignInRow(role) as the
     * generated sign-in calls it: Java Map&lt;String, Object&gt; newSignInRow(String role), Kotlin
     * fun newSignInRow(role: String?): Map&lt;String, Any?&gt; (or Map&lt;String, Any&gt;). Another
     * shape is not read as it - the generated class would not compile against it - and the summary says
     * what to write. Comments are not read.
     */
    static boolean writesSignInRow(String supportText, boolean kotlin) {
        if (supportText == null) return false;
        String support = supportText.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
        String declared = kotlin
                ? "\\bfun\\s+" + SIGN_IN_ROW + "\\s*\\(\\s*\\w+\\s*:\\s*String\\?\\s*\\)\\s*:\\s*"
                        + "(?:kotlin\\.collections\\.)?(?:Mutable)?Map\\s*<\\s*String\\s*,\\s*Any\\??\\s*>"
                : "(?:java\\.util\\.)?Map\\s*<\\s*(?:java\\.lang\\.)?String\\s*,\\s*(?:java\\.lang\\.)?Object\\s*>\\s+"
                        + SIGN_IN_ROW
                        + "\\s*\\(\\s*(?:(?:final|@[\\w.]+)\\s+)*(?:java\\.lang\\.)?String\\s+\\w+\\s*\\)\\s*(?:throws[^{;]*)?\\{";
        return java.util.regex.Pattern.compile(declared).matcher(support).find();
    }

    /** The member a project writes in its support class to make a row of an entity its way: newNoticeRow. */
    static String rowMember(String entity) {
        return "new" + entity + "Row";
    }

    /** How it is declared, as the summary and the support class's comment tell a developer to write it. */
    static String rowSignature(String entity, boolean kotlin) {
        return kotlin
                ? "protected fun " + rowMember(entity) + "(): Map<String, Any?>"
                : "protected Map<String, Object> " + rowMember(entity) + "() throws Exception";
    }

    /**
     * Whether the support class - the project's, as it is on disk - declares new&lt;Entity&gt;Row() as the
     * generated tests call it: Java Map&lt;String, Object&gt; newNoticeRow(), Kotlin fun newNoticeRow():
     * Map&lt;String, Any?&gt; (or Map&lt;String, Any&gt;), declared protected - a private or package helper of the
     * same name, one of the project's own, is not it. Another shape is not read as it, and comments are not read.
     */
    static boolean writesRow(String supportText, String entity, boolean kotlin) {
        if (supportText == null || entity == null) return false;
        String support = supportText.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
        String declared = kotlin
                ? "\\bprotected\\s+(?:(?:open|override|final)\\s+)*fun\\s+" + rowMember(entity)
                        + "\\s*\\(\\s*\\)\\s*:\\s*"
                        + "(?:kotlin\\.collections\\.)?(?:Mutable)?Map\\s*<\\s*String\\s*,\\s*Any\\??\\s*>"
                : "\\bprotected\\s+(?:(?:final|synchronized)\\s+)*"
                        + "(?:java\\.util\\.)?Map\\s*<\\s*(?:java\\.lang\\.)?String\\s*,\\s*(?:java\\.lang\\.)?Object\\s*>\\s+"
                        + rowMember(entity)
                        + "\\s*\\(\\s*\\)\\s*(?:throws[^{;]*)?\\{";
        return java.util.regex.Pattern.compile(declared).matcher(support).find();
    }

    /**
     * What the summary adds where no row of an entity can be made for its tests: " - to have them written,
     * write protected Map&lt;String, Object&gt; newNoticeRow() throws Exception in ForumContractSupport: a
     * Notice made your way, answered as obj("noticeId", &lt;its key&gt;)".
     */
    private String rowHint(EntitySpec e, boolean kotlin, String support) {
        if (e.servedKey().size() != 1 || support == null) return "";
        return " - to have them written, write " + rowSignature(called(e), kotlin) + " in " + support + ": "
                + article(e.getName()) + e.getName() + " made your way, answered as obj(\""
                + json(e.servedKey().get(0)) + "\", <its key>)";
    }

    /** Tests not written after all - their support class lacks what they call: no longer counted as written, and why. */
    void notWritten(int tests, String why) {
        written -= tests;
        skip(why);
    }

    /** What the generator knew it cannot test of the domain's @access, as the summary says it: for the support class's comment. */
    private final List<String> accessSkipped = new ArrayList<String>();

    private void accessSkip(String why) {
        skip(why);
        if (!accessSkipped.contains(why)) accessSkipped.add(why);
    }

    /** What the generator knew it cannot test of the domain's @Mask and @encrypt: for the support class's comment. */
    private final List<String> privacySkipped = new ArrayList<String>();

    private void privacySkip(String why) {
        skip(why);
        if (!privacySkipped.contains(why)) privacySkipped.add(why);
    }

    /** What the generator knew it cannot test of the domain's export: for the support class's comment. */
    private final List<String> exportSkipped = new ArrayList<String>();

    private void exportSkip(String why) {
        skip(why);
        if (!exportSkipped.contains(why)) exportSkipped.add(why);
    }

    /** What the generator knew it cannot test of what no answer shows: for the support class's comment. */
    private final List<String> answerSkipped = new ArrayList<String>();

    private void answerSkip(String why) {
        skip(why);
        if (!answerSkipped.contains(why)) answerSkipped.add(why);
    }

    /** The domain's support class: ShopContractSupport. */
    static String supportClassName(String domainName, List<EntitySpec> own) {
        return classNameOf(domainName, own) + "ContractSupport";
    }

    private static String classNameOf(String domainName, List<EntitySpec> own) {
        for (EntitySpec e : own) {
            if (e.domainClassName() != null && !e.domainClassName().isEmpty()) return e.domainClassName();
        }
        return Character.toUpperCase(domainName.charAt(0)) + domainName.substring(1);
    }

    /** An entity of the domain with an endpoint to create its rows through: a root the API serves. */
    private boolean testable(EntitySpec e) {
        if (e.hasMeta("embeddable") || e.hasMeta("abstract") || e.isMappedSuperclass()) return false;
        return served.contains(key(current, e.getName()));
    }

    // ---- the model --------------------------------------------------------------------

    /** The entity another one means by a name - of its own domain first, then of any other of the run - or null. */
    private EntitySpec entity(EntitySpec from, String name) {
        ECoreModel home = modelOf.get(from);
        return entity(home == null ? current : home, name);
    }

    private EntitySpec entity(ECoreModel home, String name) {
        if (name == null) return null;
        Entity meant = io.elasticore.base.model.core.BaseECoreModelContext.workingOn(
                home, () -> SpecFactory.globalEntity(name));
        for (ECoreModel m : models) {
            if (meant != null
                    && m.getEntityModels() != null
                    && meant.equals(m.getEntityModels().findByName(name))) return entityIn(m, name);
        }
        return null;
    }

    /** What the domain's tests call an entity: its name, with its domain where that name is another's here: AbcClient. */
    private String called(EntitySpec e) {
        return e.equals(entity(current, e.getName())) || !modelOf.containsKey(e)
                ? e.getName()
                : camel(e.domainName()) + e.getName();
    }

    /** The entity of that name in that domain, as a spec; null when it has none. */
    private EntitySpec entityIn(ECoreModel m, String name) {
        if (m.getEntityModels() == null) return null;
        String k = key(m, name);
        if (specs.containsKey(k)) return specs.get(k);
        Entity entity = m.getEntityModels().findByName(name);
        if (entity == null) return null;
        EntitySpec found = SpecFactory.fromEntity(entity, m, m.getInternalDomainName());
        // The codes of an enumeration of another domain, too: a request sends them, not the constant's name.
        SpecFactory.documentSharedEnums(found, m);
        specs.put(k, found);
        modelOf.put(found, m);
        return found;
    }

    /** The DTO the entity's API reads and answers, from the entity's own domain: its fields as a request sends them. */
    private EntitySpec dto(EntitySpec e) {
        if (dtos.containsKey(e)) return dtos.get(e);
        EntitySpec found = null;
        ECoreModel m = modelOf.get(e);
        if (m != null && m.getDataTransferModels() != null) {
            io.elasticore.base.model.dto.DataTransfer d =
                    m.getDataTransferModels().findByName(e.dtoClassName());
            if (d != null) {
                EntitySpec made = SpecFactory.fromDto(d, m, m.getInternalDomainName());
                // A list left out for the @access of its rows is in no request: nothing to send, nothing to check.
                made.ownFields().removeIf(f -> ServiceAccessRules.listLeftOut(made, f));
                found = made;
            }
        }
        dtos.put(e, found);
        return found;
    }

    /** Whether the entity's controller is written: as this run recorded it for its domain. */
    private boolean servedHere(EntitySpec e) {
        ECoreModel m = modelOf.get(e);
        return m != null && served.contains(key(m, e.getName()));
    }

    /** Whether the API serves a create of the entity: its controller is written and create is not left out. */
    private boolean creates(EntitySpec e) {
        if (e == null || !e.hasMeta("expose") || !e.served() || e.hasMeta("readonly")) return false;
        if (ControllerBaseRules.exposeOmitted(e).contains("create")) return false;
        if (ControllerBaseRules.restExcluded(e, true).contains("create")) return false;
        return true;
    }

    /**
     * Whether @access lets nobody create a row of the entity through its API - every term of its create
     * level says none (create=none), the administrator refused too; false where @access is not read.
     */
    static boolean createRefusedToAll(EntitySpec x) {
        String declared = x == null ? null : x.metaText("access");
        if (declared == null || declared.trim().isEmpty()) return false;
        Map<String, String> levels = new HashMap<String, String>();
        for (String part : declared.split(",", -1)) {
            if (part.trim().isEmpty()) continue;
            java.util.regex.Matcher m =
                    ACCESS_ENTRY.matcher(part.replace("'", "").replace("\"", ""));
            AccessExpression level = m.matches() ? AccessExpression.parse(m.group(2)) : null;
            if (level == null) return false;
            levels.put(m.group(1), level.text());
        }
        String text = levels.containsKey("create") ? levels.get("create") : levels.get("*");
        AccessExpression create = AccessExpression.parse(text == null ? "admin" : text);
        if (create == null || create.terms().isEmpty()) return false;
        for (List<String> term : create.terms()) {
            if (!term.contains("none")) return false;
        }
        return true;
    }

    /** The entity's API: /api/v1/shop/order. */
    private static String path(EntitySpec e) {
        return e.apiPath() + "/" + e.domainName() + "/" + e.varName();
    }

    /** The constant a test class names the path with: ORDER_ITEM. */
    private String constant(EntitySpec e) {
        return called(e).replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(java.util.Locale.ROOT);
    }

    private static String simple(String type) {
        if (type == null) return null;
        String t = type.trim();
        if (t.endsWith("?")) t = t.substring(0, t.length() - 1);
        int lt = t.indexOf('<');
        if (lt >= 0 && t.endsWith(">")) t = t.substring(lt + 1, t.length() - 1);
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    /**
     * What the request names the field by: @json / @jsonproperty, a native @JsonProperty's name, or its own. A name in
     * quotes is taken as written - the DTO reads it under that name alone, a dash or a dot in it too; one without (a
     * constant) only where it is an identifier.
     */
    private static String json(FieldSpec f) {
        String named = io.elasticore.base.model.pub.rules.base.DtoBaseRules.jsonName(f);
        if (named != null) {
            String n = named.trim();
            boolean quoted = n.length() >= 2 && (n.charAt(0) == '"' || n.charAt(0) == '\'');
            if (quoted) n = n.substring(1, n.length() - 1);
            if (!n.isEmpty() && (quoted || n.matches("[A-Za-z_][A-Za-z0-9_]*"))) return n;
        }
        return f.name();
    }

    /** What a request may write: not shown-only, not derived, not the persistence layer's or the lifecycle's. */
    private static boolean writable(EntitySpec e, FieldSpec f) {
        if (f.hasDslAny(
                "readonly",
                "noinput",
                "behavior",
                "statefield",
                "snapshot",
                "compute",
                "formula",
                "count",
                "deleted",
                "autoRelation",
                "writeonlyshadow")) return false;
        if (f.systemManaged() || f.blindIndexOf() != null) return false;
        if (f.hasDsl(DddStateRules.STAMP)) return false;
        // The lifecycle's field is set by its moves; a split root takes no state from the request.
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (m.field().equals(f.name())
                    && (DddBehaviorRules.splits(e)
                            || io.elasticore.base.model.pub.rules.base.ServiceStateRules.writes(e))) return false;
        }
        return true;
    }

    /**
     * Whether the DTO refuses the field blank - and null: @notblank on text, as
     * dto-validation writes it, less where v3-dto-system-managed takes it off
     * again (a field the server sets, which a request cannot send).
     */
    private static boolean blankRefused(FieldSpec f) {
        return f.isStringType()
                && f.hasDsl("notblank")
                && !io.elasticore.base.model.pub.rules.base.WriteGuardRules.serverSet(f);
    }

    /** The expression of the field's @pattern as the DTO's @Pattern reads it (PatternSample.unescape); null without one. */
    private static String regex(FieldSpec f) {
        return f.hasDsl("pattern") ? PatternSample.unescape(f.patternRegexp()) : null;
    }

    /** Whether a valid row sends the field: '!', or @notblank, which refuses null too. */
    private static boolean sent(FieldSpec f) {
        return f.required() || blankRefused(f);
    }

    /** What a temporal field is, as the marks read it: date, datetime, time, instant; null for any other. */
    static String temporalKind(FieldSpec f) {
        String base = f.baseTypeName();
        if ("DATE".equals(base) || "LocalDate".equals(base)) return "date";
        if ("DATETIME".equals(base) || "LocalDateTime".equals(base)) return "datetime";
        if ("TIME".equals(base) || "LocalTime".equals(base)) return "time";
        if ("INSTANT".equals(base)) return "instant";
        return null;
    }

    /**
     * The reference a DTO field carries the key of, as relation.key: its @ref
     * (customerCustomerId, the flattened key) or - a reference by id, the DDD
     * rule sets - its @idof (customerId, the identity the entity holds).
     */
    private static String reference(FieldSpec f) {
        return io.elasticore.base.model.pub.rules.FieldFacts.reference(f);
    }

    /** A flattened key the DTO leaves out for the identity that holds the same key (dto-reference-once). */
    private static boolean removedKey(EntitySpec dto, FieldSpec f) {
        return f.dslValue("ref") != null
                && io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.identityOfReference(dto, f) != null;
    }

    private static FieldSpec field(EntitySpec e, String name) {
        if (e == null || name == null) return null;
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(name)) return f;
        }
        return null;
    }

    // ---- values ----------------------------------------------------------------------

    /** The bounds a number must keep: the DTO's and the invariants'. */
    static final class Range {
        BigDecimal low;
        boolean lowOpen;
        BigDecimal high;
        boolean highOpen;

        void atLeast(BigDecimal v, boolean open) {
            if (low == null || v.compareTo(low) > 0 || (v.compareTo(low) == 0 && open)) {
                low = v;
                lowOpen = open;
            }
        }

        void atMost(BigDecimal v, boolean open) {
            if (high == null || v.compareTo(high) < 0 || (v.compareTo(high) == 0 && open)) {
                high = v;
                highOpen = open;
            }
        }

        boolean admits(BigDecimal v) {
            if (low != null && (lowOpen ? v.compareTo(low) <= 0 : v.compareTo(low) < 0)) return false;
            if (high != null && (highOpen ? v.compareTo(high) >= 0 : v.compareTo(high) > 0)) return false;
            return true;
        }

        /** A value inside: the lower end (a step above an open one), else 1 or the upper end; null when empty. */
        BigDecimal pick(BigDecimal step) {
            BigDecimal v;
            if (low != null) {
                v = lowOpen ? low.add(step) : low;
            } else {
                v = BigDecimal.ONE;
                if (high != null && !admits(v)) v = highOpen ? high.subtract(step) : high;
            }
            return admits(v) ? v : null;
        }

        /** A whole value inside: the least one, else 1 or the greatest; null when none is. */
        BigDecimal pickWhole() {
            BigDecimal v;
            if (low != null) {
                v = lowOpen
                        ? low.setScale(0, java.math.RoundingMode.FLOOR).add(BigDecimal.ONE)
                        : low.setScale(0, java.math.RoundingMode.CEILING);
            } else {
                v = BigDecimal.ONE;
                if (high != null && !admits(v)) {
                    v = highOpen
                            ? high.setScale(0, java.math.RoundingMode.CEILING).subtract(BigDecimal.ONE)
                            : high.setScale(0, java.math.RoundingMode.FLOOR);
                }
            }
            return admits(v) ? v : null;
        }

        /** For a float: a value inside, never a fractional end, which a float holds only approximately. */
        BigDecimal pickFloat() {
            BigDecimal v = pick(BigDecimal.ONE);
            boolean atEnd = (low != null && v != null && v.compareTo(low) == 0)
                    || (high != null && v != null && v.compareTo(high) == 0);
            if (v == null || !fractional(v) || !atEnd) return v;
            if (low != null && admits(low.add(BigDecimal.ONE))) return low.add(BigDecimal.ONE);
            if (low != null && high != null) {
                BigDecimal mid = low.add(high).divide(BigDecimal.valueOf(2));
                if (admits(mid)) return mid;
            }
            return null;
        }

        /** How many values from v in whole steps the range holds, up to a billion. */
        long wholeSteps(BigDecimal v) {
            long most = 1000000000L;
            if (high == null) return most;
            BigDecimal room = high.subtract(v).setScale(0, java.math.RoundingMode.FLOOR);
            long n = room.compareTo(BigDecimal.valueOf(most)) > 0 ? most : room.longValue() + 1;
            // An open end is not a value: high itself is left out when v reaches it in whole steps.
            if (highOpen && v.add(BigDecimal.valueOf(n - 1)).compareTo(high) >= 0) n--;
            return n;
        }
    }

    /** A number type's step: 1 for a whole number and a floating one, the scale's for a decimal. */
    private static BigDecimal step(FieldSpec f) {
        if ((f.isBigDecimal() || f.isMoney()) && f.hasPrecisionScale() && f.scale() > 0) {
            return BigDecimal.ONE.movePointLeft(f.scale());
        }
        return BigDecimal.ONE;
    }

    private static boolean whole(FieldSpec f) {
        String t = f.baseTypeName();
        return "P_INT".equals(t)
                || "P_LONG".equals(t)
                || "INTEGER".equals(t)
                || "LONG".equals(t)
                || "BIGINTEGER".equals(t)
                || f.isQuantity();
    }

    private static boolean numeric(FieldSpec f) {
        String t = f.baseTypeName();
        return whole(f)
                || f.isBigDecimal()
                || f.isMoney()
                || "P_FLOAT".equals(t)
                || "P_DOUBLE".equals(t)
                || "FLOAT".equals(t)
                || "DOUBLE".equals(t);
    }

    /** A float, which keeps a fraction only approximately: its checks compare it widened to a double. */
    private static boolean float32(FieldSpec f) {
        String t = f.baseTypeName();
        return "P_FLOAT".equals(t) || "FLOAT".equals(t);
    }

    private static boolean fractional(BigDecimal v) {
        return v.stripTrailingZeros().scale() > 0;
    }

    /** A whole number's {passes, fails} at a promise's bound: qty > 0.5 is 1 and 0; null where none is (== 0.5). */
    static BigDecimal[] wholeEnds(String operator, BigDecimal bound) {
        BigDecimal floor = bound.setScale(0, java.math.RoundingMode.FLOOR);
        BigDecimal ceil = bound.setScale(0, java.math.RoundingMode.CEILING);
        switch (operator) {
            case ">":
                return new BigDecimal[] {floor.add(BigDecimal.ONE), floor};
            case ">=":
                return new BigDecimal[] {ceil, ceil.subtract(BigDecimal.ONE)};
            case "<":
                return new BigDecimal[] {ceil.subtract(BigDecimal.ONE), ceil};
            case "<=":
                return new BigDecimal[] {floor, floor.add(BigDecimal.ONE)};
            default:
                return fractional(bound) ? null : new BigDecimal[] {bound, bound.add(BigDecimal.ONE)};
        }
    }

    private static final java.util.regex.Pattern NOT_ON_H2 = java.util.regex.Pattern.compile(
            "(?i)\\b(jsonb|xml|hstore|inet|cidr|macaddr|tsvector|citext|geometry|geography)\\b");

    private static final java.util.regex.Pattern COLUMN_DEFINITION =
            java.util.regex.Pattern.compile("columnDefinition\\s*=\\s*\"([^\"]*)\"");

    /**
     * Why H2 - the database the tests write - cannot make the entity's table: a column declared with a
     * type it has not (@columnDef('jsonb'), xml ...); null when none is.
     */
    static String h2Refuses(EntitySpec e) {
        for (FieldSpec f : e.allFields()) {
            List<String> definitions = new ArrayList<String>();
            String def = f.dslValueAny("columnDef", "columndef", "columnDefinition", "columndefinition");
            if (def != null) definitions.add(def);
            for (String line : f.nativeAnnotationLines()) {
                java.util.regex.Matcher m = COLUMN_DEFINITION.matcher(line);
                while (m.find()) definitions.add(m.group(1));
            }
            for (String d : definitions) {
                java.util.regex.Matcher m = NOT_ON_H2.matcher(d);
                if (m.find()) {
                    return f.name() + "'s column is " + m.group(1).toLowerCase(java.util.Locale.ROOT)
                            + ", which H2 - the tests' database - cannot make";
                }
            }
        }
        return null;
    }

    /** Whether each row needs its own value of the field: @unique, a unique index on it alone, or the key. */
    static boolean unique(EntitySpec e, FieldSpec f) {
        if (declaresUnique(f)) return true;
        FieldSpec declared = field(e, f.name());
        if (declared != null && declaresUnique(declared)) return true;
        if (e.servedKey().size() == 1 && e.servedKey().get(0).name().equals(f.name())) return true;
        String column = declared == null ? null : declared.dbColumnName();
        String snake = f.name().replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
        for (EntitySpec.IndexSpec idx : e.indexes()) {
            if (idx.unique() == null
                    || !"true".equalsIgnoreCase(idx.unique().replace("\"", "").trim())) continue;
            if (idx.columnList() == null) continue;
            String c = idx.columnList().replace("\"", "").trim();
            if (c.equalsIgnoreCase(f.name())
                    || c.equalsIgnoreCase(snake)
                    || (column != null && c.equalsIgnoreCase(column))) return true;
        }
        return false;
    }

    private static boolean declaresUnique(FieldSpec f) {
        return f.hasDsl("unique")
                && !"false".equals(String.valueOf(f.dslValue("unique")).trim());
    }

    private static BigDecimal number(String text) {
        if (text == null) return null;
        String t = DtoBaseRules.Bound.split(text)[0];
        if (t == null) return null;
        t = t.trim();
        if (t.length() >= 2 && (t.charAt(0) == '"' || t.charAt(0) == '\''))
            t = t.substring(1, t.length() - 1).trim();
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /** The DTO's bounds of a number field: @min, @max. */
    private static Range dtoRange(FieldSpec f) {
        Range r = new Range();
        BigDecimal min = number(f.dslValueAny("min", "minval", "minvalue"));
        BigDecimal max = number(f.dslValueAny("max", "maxval", "maxvalue"));
        if (min != null) r.atLeast(min, false);
        if (max != null) r.atMost(max, false);
        return r;
    }

    private static String plain(BigDecimal v) {
        BigDecimal s = v.stripTrailingZeros();
        if (s.scale() < 0) s = s.setScale(0);
        return s.toPlainString();
    }

    // ---- the plan of one entity -------------------------------------------------------

    /** One test: its method name, what it says, and its statements. */
    static final class Test {
        final String method;
        final String display;
        final List<String> lines = new ArrayList<String>();
        /** A test of @access: written only where the support class has what it calls. */
        boolean access;

        /** A test of @Mask or @encrypt: written only where the support class has what it calls. */
        boolean privacy;

        /** A test of the export: written only where the support class has what it calls. */
        boolean export;

        /** A test of @access sent to the export (exporting, assertExported): inside those of @access and of the export. */
        boolean exportAccess;

        /** A test of @access sent to PUT .../batch or POST .../delete (batchUpdating, batchDeleting): inside those of @access. */
        boolean batch;

        /** A test of what no answer shows (assertShowsNone): written only where the support class has what it calls. */
        boolean answerGuard;

        /**
         * The lines of the read-back after a refused write, which are among lines: written only where the support
         * class has what they call.
         */
        final List<String> readBack = new ArrayList<String>();

        Test(String method, String display) {
            this.method = method;
            this.display = display;
        }
    }

    /** A condition @invariant declares, as the tests read it. */
    static final class Promise {
        final String condition;
        final String code;
        /** The field it reads (items for items.size). */
        String field;
        /** >, >=, <, <=, ==, notNull, notEmpty */
        String operator;

        BigDecimal bound;
        boolean size;

        Promise(String condition, String code) {
            this.condition = condition;
            this.code = code;
        }
    }

    private static final java.util.regex.Pattern COMPARISON = java.util.regex.Pattern.compile(
            "\\s*([A-Za-z_][A-Za-z0-9_]*)(\\.size)?\\s*(>=|<=|==|>|<)\\s*(-?\\d+(?:\\.\\d+)?)\\s*");
    private static final java.util.regex.Pattern PREDICATE = java.util.regex.Pattern.compile(
            "\\s*([A-Za-z_][A-Za-z0-9_]*)\\s+(notNull|notEmpty)\\s*", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static Promise read(String condition, String code) {
        Promise p = new Promise(condition, code);
        java.util.regex.Matcher m = COMPARISON.matcher(condition);
        if (m.matches()) {
            p.field = m.group(1);
            p.size = m.group(2) != null;
            p.operator = m.group(3);
            p.bound = new BigDecimal(m.group(4));
            return p;
        }
        m = PREDICATE.matcher(condition);
        if (m.matches()) {
            p.field = m.group(1);
            p.operator = m.group(2).equalsIgnoreCase("notNull") ? "notNull" : "notEmpty";
            return p;
        }
        return p;
    }

    /**
     * The tests of one entity, and the builder methods they make rows with:
     * the entity's own, and those of the rows it needs first.
     */
    final class EntityTests {
        final EntitySpec e;
        final Lang lang;
        final Settings s;
        EntitySpec dto;
        final List<Test> tests = new ArrayList<Test>();
        /** The builders the class declares, by entity name, in the order they are needed. */
        final Map<String, Builder> builders = new LinkedHashMap<String, Builder>();

        final Set<String> methods = new java.util.HashSet<String>();
        final List<Promise> promises = new ArrayList<Promise>();
        boolean guarded;

        /** The support class the test class extends: where new&lt;Entity&gt;Row(), the project's, is written. */
        String support;

        /** The rows of the entity a test needs are made by new&lt;Entity&gt;Row(), the project's (issue 358). */
        boolean projectRow;

        /** A create of the model's row can be sent: the API serves POST and the row can be built. */
        boolean modelRow;

        /** The tests send a create of the model's row and expect it made: today's tests, through POST. */
        boolean postsNew;

        /** The fields are checked through PUT, on a row the project made: no create of the model's row is made. */
        boolean byPut;

        /** How many tests check a field through PUT: the support class then has put and assertUpdated. */
        int putTests;

        /** Why the tests that create a row with values of their own are not written, where they are not. */
        String noCreate;

        /** Why the tests that need a stored row are not written - no row of it can be made; null when one is. */
        String noRow;

        /** An entry of @access not read as operation=level: none of it is tested. */
        private String unreadAccess;

        EntityTests(EntitySpec e, Lang lang, Settings s) {
            this.e = e;
            this.lang = lang;
            this.s = s;
        }

        /** Whether @view keeps a field a request may write out of a create, an update or the answers (JsonViews). */
        private boolean narrowed(EntitySpec dto) {
            for (FieldSpec f : dto.ownFields()) {
                if (f.hasDslAny("id", "pk", "writeonly", "nooutput", "password") || !writable(e, f)) continue;
                java.util.Set<String> views = io.elasticore.base.model.pub.rules.base.JsonViews.of(dto, f);
                if (views != null && views.size() < 3) return true;
            }
            return false;
        }

        /** Plans the tests; false when there are none to write. */
        boolean plan() {
            dto = dto(e);
            if (dto == null) {
                skip(e.getName() + ": no " + e.dtoClassName() + " to send");
                return false;
            }
            readEntries();
            projectRow = projectRow(e);
            if (!creates(e) && !projectRow) {
                if (declaresAnything(e))
                    skip(e.getName() + ": its API takes no create (@expose methods), so no row is made to test");
                return false;
            }
            if (dto.jsonView() || e.jsonView() || narrowed(dto)) {
                skip(e.getName() + ": jsonview - what a create reads depends on the views");
                return false;
            }
            if (s.invariants && e.aggregateRoot() && e.hasMeta("invariant")) {
                for (String[] declared : DddInvariantRules.declaredPromises(e))
                    promises.add(read(declared[0], declared[1]));
            }
            Builder own = builder(e, new ArrayDeque<String>());
            if (own.problem != null) {
                if (!projectRow) {
                    skip(e.getName() + ": " + own.problem);
                    return false;
                }
                // No row of the model's to send: the project's rows are the ones the tests use.
                own = new Builder(e);
                builders.put(e.getName(), own);
            } else {
                modelRow = creates(e);
            }
            own.project = projectRow;
            // create=none: nobody may create through the API, the administrator neither (issue 358).
            boolean createNone = noneOnly("create");
            postsNew = modelRow && !createNone && !projectRow;
            if (createNone) noCreate = "its API takes no create (create=none)";
            else if (!creates(e)) noCreate = "its API takes no create (@expose methods)";
            else if (projectRow)
                noCreate = "its rows are made by " + rowMember(e.getName())
                        + "(), yours, not by a create of the model's row";
            if (storedRow() == null) {
                noRow = e.getName() + ": " + noCreate + ", so no row of it is made to test its fields and @access with"
                        + rowHint(e, lang.kotlin, support);
            }
            byPut = !postsNew
                    && storedRow() != null
                    && updates()
                    && !noneOnly("update")
                    && e.servedKey().size() == 1;
            guarded = ServiceAccessRules.guarded(e);
            for (Builder b : builders.values()) guarded |= ServiceAccessRules.guarded(b.e);

            if (s.lifecycles) lifecycles(own);
            constraints(own);
            invariants(own);
            privacy();
            export();
            answers();
            return true;
        }

        private boolean declaresAnything(EntitySpec e) {
            if (!e.stateMachines().isEmpty() || e.hasMeta("invariant") || ControllerBaseRules.exports(e)) return true;
            for (FieldSpec f : e.allFields()) {
                if (f.required()
                        || f.validationMaxLength() >= 0
                        || f.hasDslAny(
                                "min",
                                "max",
                                "pattern",
                                "notblank",
                                "email",
                                "past",
                                "pastorpresent",
                                "future",
                                "futureorpresent")) return true;
            }
            return false;
        }

        private String method(String wanted) {
            String name = wanted.replaceAll("[^A-Za-z0-9_]", "");
            if (name.isEmpty() || !Character.isJavaIdentifierStart(name.charAt(0))) name = "t" + name;
            String unique = name;
            for (int n = 2; !methods.add(unique); n++) unique = name + n;
            return unique;
        }

        private Test test(String method, String display) {
            Test t = new Test(method(method), display);
            tests.add(t);
            return t;
        }

        private String newRow() {
            return builders.get(e.getName()).call();
        }

        /** Whether the support class on disk makes rows of the entity its way: new&lt;Entity&gt;Row(), one key. */
        private boolean projectRow(EntitySpec x) {
            return x.servedKey().size() == 1 && writesRow(s.supportText, called(x), lang.kotlin);
        }

        /**
         * The key of a stored row of the entity, as an expression: one new&lt;Entity&gt;Row(), the project's,
         * makes, or one a create of the model's row makes; null where neither can be.
         */
        private String storedRow() {
            Builder own = builders.get(e.getName());
            if (own != null && own.project) return own.id(e.servedKey().get(0).name());
            if (!postsNew) return null;
            return "createdId(" + constant(e) + ", " + newRow() + ", "
                    + lang.string(json(e.servedKey().get(0))) + ")";
        }

        /** The levels @access names, read before the tests are planned; an entry not read leaves none. */
        private void readEntries() {
            entries.clear();
            unreadAccess = null;
            if (!declaresAccess()) return;
            for (String part : e.metaText("access").split(",", -1)) {
                if (part.trim().isEmpty()) continue;
                java.util.regex.Matcher m =
                        ACCESS_ENTRY.matcher(part.replace("'", "").replace("\"", ""));
                AccessExpression x = m.matches() ? AccessExpression.parse(m.group(2)) : null;
                if (x == null) {
                    unreadAccess = part.trim();
                    entries.clear();
                    return;
                }
                entries.put(m.group(1), x.text());
            }
        }

        /** Whether nobody may do it through the API - every term of its level says none: the administrator neither. */
        private boolean noneOnly(String op) {
            return !entries.isEmpty() && noneOnly(level(op));
        }

        private boolean noneOnly(AccessExpression x) {
            if (x == null || x.terms().isEmpty()) return false;
            for (List<String> term : x.terms()) {
                if (!term.contains("none")) return false;
            }
            return true;
        }

        /** A test of a field's constraint: through PUT it starts with the row it updates. */
        private Test fieldTest(String method, String display) {
            Test t = test(method, display);
            if (byPut) {
                t.lines.add(lang.val("id", storedRow()));
                putTests++;
            }
            return t;
        }

        /** The request a field test sends the value with: a create of the model's row, or an update of the row by its key. */
        private String sending(String pathConstant, String name, String value) {
            if (byPut) {
                return "put(" + pathConstant + ", obj("
                        + lang.string(json(e.servedKey().get(0))) + ", id, " + lang.string(name) + ", " + value + "))";
            }
            return "post(" + pathConstant + ", withValue(" + newRow() + ", " + lang.string(name) + ", " + value + "))";
        }

        /** The value was taken: the row made, or updated. */
        private String taken(String request) {
            return (byPut ? "assertUpdated(" : "assertCreated(") + request + ")";
        }

        // ---- builders

        /** The builder of an entity's rows, planned with what it needs first; its problem when none can be. */
        Builder builder(EntitySpec target, Deque<String> visiting) {
            Builder known = builders.get(called(target));
            if (known != null) return known;
            Builder b = new Builder(target);
            // A row the project makes its way (new<Entity>Row()): nothing of the model's is sent for it.
            if (target != e && projectRow(target)) {
                b.project = true;
                builders.put(called(target), b);
                return b;
            }
            if (visiting.contains(called(target))) {
                b.problem =
                        "its references come back to " + target.getName() + " (" + String.join(" -> ", visiting) + ")";
                return b;
            }
            // Hibernate makes the tables on H2 (JPA): a column type H2 has not is a table it cannot make.
            String refused = s.mongo || s.mybatis ? null : h2Refuses(target);
            if (refused != null) {
                b.problem = refused;
                return b;
            }
            EntitySpec targetDto = target == e ? dto : dto(target);
            if (targetDto == null) {
                b.problem = "no " + target.dtoClassName() + " to send";
                return b;
            }
            if (target != e && (!creates(target) || !servedAnywhere(target))) {
                b.problem = "it needs a " + target.getName() + ", which the API does not create";
                return b;
            }
            if (target != e && createRefusedToAll(target)) {
                b.problem = "it needs a " + target.getName() + ", which the API does not create (create=none)"
                        + rowHint(target, lang.kotlin, support);
                return b;
            }
            visiting.push(called(target));
            try {
                b.fields = fields(target, targetDto, target == e ? promises : promisesOf(target), visiting, b, null);
            } finally {
                visiting.pop();
            }
            if (b.problem == null) builders.put(called(target), b);
            return b;
        }

        /**
         * What another entity's @invariant promises, read as the entity's own are: a row the test makes for a
         * reference must pass them too - Product @invariant(price > 0) takes no price of 0.
         */
        private List<Promise> promisesOf(EntitySpec target) {
            List<Promise> out = new ArrayList<Promise>();
            if (!s.invariants || !target.aggregateRoot() || !target.hasMeta("invariant")) return out;
            for (String[] declared : DddInvariantRules.declaredPromises(target))
                out.add(read(declared[0], declared[1]));
            return out;
        }

        /**
         * Whether its controller is written: as this run wrote it for the domain, as the DSL says for another
         * - which writes none without a namespace.control to put it in (issue 477).
         */
        private boolean servedAnywhere(EntitySpec target) {
            ECoreModel home = modelOf.get(target);
            if (java.util.Objects.equals(home, current)) return servedHere(target);
            return home == null || home.getNamespace("control") != null;
        }

        /**
         * The fields a valid row is sent with: what the DTO requires, what the
         * promises read, the references a derived value reads through - each
         * as an expression of the test class.
         */
        List<String[]> fields(
                EntitySpec target,
                EntitySpec targetDto,
                List<Promise> rules,
                Deque<String> visiting,
                Builder into,
                String backTo) {
            List<String[]> out = new ArrayList<String[]>();
            FieldSpec pk = target.servedKey().size() == 1 ? target.servedKey().get(0) : null;
            Set<String> derivedThrough = derivedThrough(target);
            for (FieldSpec f : targetDto.ownFields()) {
                if (removedKey(targetDto, f)) continue;
                boolean isKey = pk != null && f.name().equals(pk.name());
                String ref = reference(f);
                if (ref != null) {
                    int dot = ref.indexOf('.');
                    if (dot <= 0) continue;
                    FieldSpec relation = field(target, ref.substring(0, dot));
                    if (relation == null || relation.isList()) continue;
                    // A member's reference to its root is the root's to set.
                    if (backTo != null && backTo.equals(simple(relation.typeName()))) continue;
                    boolean needed =
                            isKey || relation.required() || f.required() || derivedThrough.contains(relation.name());
                    // A member's reference is what the member is about - an order line's item - and the
                    // service may well read it to make the line, required or not: it is sent with a row
                    // made for it where one can be. Where none can, the member goes without it, as before.
                    boolean wanted = !needed && backTo != null;
                    if (!needed && !wanted) continue;
                    EntitySpec other = entity(target, simple(relation.typeName()));
                    if (other == null && wanted) continue;
                    if (other == null) {
                        into.problem = relation.name() + " names " + relation.typeName()
                                + ", which is not an entity of the run";
                        return out;
                    }
                    String keyName = ref.substring(dot + 1);
                    if (keyName.isEmpty() && other.served())
                        keyName = other.servedKey().get(0).name();
                    // A row named by several fields together: none is made here for one.
                    if (other.served()
                            && other.servedKey().size() > 1
                            && field(other, keyName) != null
                            && field(other, keyName).hasDsl("id")) {
                        if (!needed) continue;
                        into.problem = relation.name() + " names a " + other.getName() + " by "
                                + other.servedKey().size() + " fields together";
                        return out;
                    }
                    // itemName @ref(item.name) shows the row; only its key sets the reference.
                    if (!other.served()
                            || !keyName.equals(other.servedKey().get(0).name())) continue;
                    Builder needs = builder(other, visiting);
                    if (needs.problem != null && wanted) continue;
                    if (needs.problem != null) {
                        into.problem = relation.name() + ": " + needs.problem;
                        return out;
                    }
                    out.add(new String[] {json(f), needs.id(keyName)});
                    continue;
                }
                if (!writable(target, f)) continue;
                if (isKey && ServiceAccessRules.keyGenerated(pk)) continue;
                Promise promise = promiseOn(rules, f.name());
                if (f.isList()) {
                    int members = members(f, rules);
                    if (members == 0) continue;
                    String list = membersOf(target, f, members, visiting, into);
                    if (into.problem != null) return out;
                    out.add(new String[] {json(f), list});
                    continue;
                }
                boolean needed = sent(f) || isKey || promise != null;
                if (!needed) continue;
                String value = value(target, targetDto, f, rules, visiting, into);
                if (value == null) {
                    if (into.problem == null)
                        into.problem = f.name() + ": no value of " + f.typeName() + " can be built";
                    return out;
                }
                out.add(new String[] {json(f), value});
            }
            return out;
        }

        /** The references a @snapshot or @compute of the entity reads through: item for @snapshot(item.unitCost). */
        private Set<String> derivedThrough(EntitySpec target) {
            Set<String> out = new java.util.HashSet<String>();
            for (FieldSpec f : target.allFields()) {
                for (String key : new String[] {"snapshot", "compute"}) {
                    String v = f.dslValue(key);
                    if (v == null) continue;
                    // The first word of a path alone: fair of fair.home.fee.
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                                    "(?<![A-Za-z0-9_.])([A-Za-z_][A-Za-z0-9_]*)\\.")
                            .matcher(v);
                    while (m.find()) out.add(m.group(1));
                }
            }
            return out;
        }

        private Promise promiseOn(List<Promise> rules, String fieldName) {
            for (Promise p : rules) {
                if (fieldName.equals(p.field) && p.operator != null) return p;
            }
            return null;
        }

        /** How many members a valid row is sent with: what @minsize, '!' and the promises ask. */
        private int members(FieldSpec f, List<Promise> rules) {
            int least = f.required() ? 1 : 0;
            BigDecimal min = number(f.dslValueAny("minsize"));
            if (min != null) least = Math.max(least, min.intValue());
            for (Promise p : rules) {
                if (!f.name().equals(p.field) || p.operator == null) continue;
                if ("notEmpty".equals(p.operator)) least = Math.max(least, 1);
                if (p.size && ">".equals(p.operator)) least = Math.max(least, p.bound.intValue() + 1);
                if (p.size && (">=".equals(p.operator) || "==".equals(p.operator)))
                    least = Math.max(least, p.bound.intValue());
            }
            return least;
        }

        /** The members sent with the row: list(obj(...), ...), each what the member's DTO requires. */
        private String membersOf(EntitySpec target, FieldSpec f, int count, Deque<String> visiting, Builder into) {
            String member = member(target, f, visiting, into);
            if (member == null) return null;
            List<String> items = new ArrayList<String>();
            for (int i = 0; i < count; i++) items.add(member);
            return "list(" + String.join(", ", items) + ")";
        }

        /** One member of the collection, as an expression; null with the problem said when none can be built. */
        String member(EntitySpec target, FieldSpec f, Deque<String> visiting, Builder into) {
            // The entity's own field names the member's entity; the DTO's, its DTO (OrderItemDTO).
            FieldSpec declared = field(target, f.name());
            String itemType =
                    simple(declared != null && declared.isList() ? declared.coreItemType() : f.coreItemType());
            EntitySpec item = entity(target, itemType);
            if (item == null && itemType != null && itemType.endsWith("DTO")) {
                item = entity(target, itemType.substring(0, itemType.length() - 3));
            }
            if (item == null) {
                into.problem = f.name() + ": " + f.coreItemType() + " is not an entity, and no member can be built";
                return null;
            }
            String root = target.ownAggregate();
            if (item.aggregateRoot()
                    && !item.getName().equals(root)
                    && !target.getName().equals(item.ownAggregate())) {
                into.problem = f.name() + ": a " + item.getName() + " is a root of its own, not sent with the "
                        + target.getName();
                return null;
            }
            EntitySpec itemDto = dto(item);
            if (itemDto == null) {
                into.problem = f.name() + ": no " + item.dtoClassName() + " to send its members with";
                return null;
            }
            // Its fields: what its DTO requires, less the reference back to the root - the root's to set.
            List<String[]> fields =
                    fields(item, itemDto, java.util.Collections.<Promise>emptyList(), visiting, into, target.getName());
            if (into.problem != null) return null;
            return obj(fields);
        }

        /** A valid value of one field, as an expression; null when none can be built. */
        String value(
                EntitySpec target,
                EntitySpec targetDto,
                FieldSpec f,
                List<Promise> rules,
                Deque<String> visiting,
                Builder into) {
            String type = simple(f.typeName());
            boolean unique = unique(target, f);
            if (unique && !f.isStringType() && !numeric(f)) {
                // An enumeration, a boolean, a date: too few values, or none the generator varies, to make one per row.
                into.problem = f.name() + " is unique, and the generator makes no value of " + type + " for each row";
                return null;
            }
            if (targetDto.isKnownEnum(type) || target.isKnownEnum(type)) {
                return firstConstant(targetDto.isKnownEnum(type) ? targetDto : target, type);
            }
            if (targetDto.isEmbeddableType(type) || target.isEmbeddableType(type)) {
                EntitySpec value = entity(target, type);
                if (value == null) return null;
                List<String[]> parts = new ArrayList<String[]>();
                // Those it inherits are asked for as its own are.
                for (FieldSpec part : value.allFields()) {
                    if (!sent(part) || !writable(value, part)) continue;
                    String v =
                            this.value(value, value, part, java.util.Collections.<Promise>emptyList(), visiting, into);
                    if (v == null) return null;
                    parts.add(new String[] {json(part), v});
                }
                return obj(parts);
            }
            if (f.isStringType()) {
                String v = text(f, unique);
                if (v == null && unique && f.hasDsl("pattern") && into.problem == null) {
                    into.problem = f.name() + " is unique, and its @pattern lets the generator make one value only";
                }
                return v;
            }
            if (numeric(f)) {
                Range r = dtoRange(f);
                for (Promise p : rules) {
                    if (f.name().equals(p.field) && !p.size && p.bound != null) bound(r, p.operator, p.bound);
                }
                BigDecimal v = whole(f) ? r.pickWhole() : float32(f) ? r.pickFloat() : r.pick(step(f));
                if (v == null || (whole(f) && v.stripTrailingZeros().scale() > 0)) return null;
                if (!unique) return "num(" + lang.string(plain(v)) + ")";
                // One value per row: whole steps up from the first, as many as the range holds.
                long span = r.wholeSteps(v);
                if (span < 2) {
                    into.problem = f.name() + " is unique, and its bounds let one value only";
                    return null;
                }
                return "serial(" + lang.string(plain(v)) + ", " + span + "L)";
            }
            String base = f.baseTypeName();
            if ("P_BOOLEAN".equals(base) || "BOOLEAN".equals(base)) return "true";
            return temporal(f, lang);
        }

        /** The JSON value of the enumeration's first constant, as an expression: a number or a boolean bare, text quoted. */
        private String firstConstant(EntitySpec owner, String type) {
            String v = enumValue(owner, type, null);
            return v == null ? null : codeIsNoText(owner, type) ? EnumValues.bare(v) : lang.string(v);
        }

        /**
         * A string the field takes: its pattern's - varied per row where the
         * pattern lets it, which a unique one needs - an email, or unique text of
         * a length it allows.
         */
        private String text(FieldSpec f, boolean unique) {
            int max = f.validationMaxLength();
            if (max < 0) max = f.rawLength() > 0 ? f.rawLength() : 0;
            int min = Math.max(0, f.minLength());
            String regexp = regex(f);
            if (regexp != null) {
                PatternSample.Sample sample = PatternSample.sample(regexp, min, max > 0 ? max : 64);
                if (sample == null) return null;
                if (!sample.varies()) return unique ? null : lang.string(sample.text);
                StringBuilder call = new StringBuilder("vary(").append(lang.string(sample.text));
                for (String alphabet : sample.alphabets) call.append(", ").append(lang.string(alphabet));
                return call.append(")").toString();
            }
            boolean email = f.hasDsl("email");
            int length = max > 0 ? Math.min(max, email ? 24 : 12) : (email ? 24 : 12);
            length = Math.max(length, Math.max(min, 1));
            if (max > 0 && length > max) return null;
            if (email) return length < 6 ? null : "email(" + length + ")";
            return "text(" + length + ")";
        }

        // ---- lifecycles

        /** Each move from each state it lists, refused from the others, and where a new row starts. */
        void lifecycles(Builder own) {
            if (e.servedKey().size() != 1) {
                if (!e.stateMachines().isEmpty())
                    skip(e.getName() + " states: a composite key - no command endpoint to test");
                return;
            }
            List<EntitySpec.StateMachine> machines = new ArrayList<EntitySpec.StateMachine>();
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                if (e.lifecycleProblem(m) == null) machines.add(m);
            }
            Set<String> commands = new LinkedHashSet<String>();
            for (EntitySpec.StateMachine m : machines) {
                for (EntitySpec.Move mv : m.moves()) {
                    if (DddStateRules.writesMove(e, mv.command())) commands.add(mv.command());
                }
            }
            if (commands.isEmpty()) return;
            if (storedRow() == null) {
                skip(e.getName() + " states: " + noCreate + " - no row is made to move");
                return;
            }
            List<EntitySpec.StateMachine> used = new ArrayList<EntitySpec.StateMachine>();
            for (EntitySpec.StateMachine m : machines) {
                for (String c : commands) {
                    if (m.moveOf(c) != null && !used.contains(m)) used.add(m);
                }
            }
            String key = json(e.servedKey().get(0));
            String pathConstant = constant(e);

            // A new row starts where each lifecycle says.
            Test start = null;
            for (EntitySpec.StateMachine m : used) {
                String shown = stateJson(m.field());
                if (m.initial() == null || shown == null) continue;
                if (!postsNew) {
                    skip(e.getName() + " states: where a new row starts is checked by a create - " + noCreate);
                    break;
                }
                if (start == null) {
                    start = test(
                            "aNew" + e.getName() + "StartsInItsInitialState",
                            "a new " + e.getName() + " starts in its initial state");
                    start.lines.add(lang.val("created", "create(" + pathConstant + ", " + newRow() + ")"));
                }
                start.lines.add(lang.stmt("assertValue(created, " + lang.string(shown) + ", "
                        + lang.string(stateValue(m, m.initial())) + ")"));
            }

            // The bodies the commands are sent with; a command whose parameters cannot be built is not used.
            Map<String, String> bodies = new LinkedHashMap<String, String>();
            for (String c : commands) {
                String body = commandBody(c);
                if (body == null) {
                    skip(e.getName() + "." + c + ": no value can be built for a parameter it requires");
                    continue;
                }
                bodies.put(c, body);
            }
            Graph graph = new Graph(used, bodies.keySet());
            if (graph.start == null) {
                skip(e.getName() + " states: a lifecycle names no initial state, so no row starts in one");
                return;
            }
            Set<String> written = new java.util.HashSet<String>();
            for (EntitySpec.StateMachine m : used) {
                for (EntitySpec.Move mv : m.moves()) {
                    String c = mv.command();
                    if (!bodies.containsKey(c)) continue;
                    for (String from : mv.from()) {
                        List<String> at = graph.reach(m, from, c, true);
                        if (at == null) {
                            skip(e.getName() + "." + c + " from " + from + ": no sequence of commands reaches it");
                            continue;
                        }
                        String tuple = graph.last(at);
                        if (!written.add(c + "@" + tuple)) continue;
                        allowed(c, at, graph, bodies, key, pathConstant);
                    }
                }
            }
            for (EntitySpec.StateMachine m : used) {
                List<String> states =
                        e.enumConstantNamesOf(simple(field(e, m.field()).typeName()));
                if (states == null) continue;
                for (EntitySpec.Move mv : m.moves()) {
                    String c = mv.command();
                    if (!bodies.containsKey(c)) continue;
                    for (String state : states) {
                        if (mv.from().contains(state)) continue;
                        List<String> at = graph.reach(m, state, c, false);
                        if (at == null) continue;
                        String tuple = graph.last(at);
                        String code = graph.refusal(c, graph.tupleOf(tuple));
                        if (code == null || !written.add("!" + c + "@" + tuple)) continue;
                        refused(c, at, bodies, key, pathConstant, code, m, state);
                    }
                }
            }
        }

        private void allowed(
                String c, List<String> at, Graph graph, Map<String, String> bodies, String key, String pathConstant) {
            String[] tuple = graph.tupleOf(graph.last(at));
            StringBuilder said = new StringBuilder();
            StringBuilder name = new StringBuilder(c);
            name.append("From");
            List<EntitySpec.StateMachine> moving = e.machinesOf(c);
            for (EntitySpec.StateMachine m : moving) {
                int i = graph.machines.indexOf(m);
                if (i < 0) continue;
                EntitySpec.Move mv = m.moveOf(c);
                if (said.length() > 0) said.append(", ");
                said.append(m.field())
                        .append(' ')
                        .append(tuple[i])
                        .append(" -> ")
                        .append(mv.to());
                name.append(camel(tuple[i]));
            }
            Test t = test(name.toString(), c + ": " + said);
            t.lines.add(lang.val("id", storedRow()));
            steps(t, at, bodies, pathConstant);
            t.lines.add(lang.val(
                    "moved",
                    "command(" + pathConstant + ", id, " + lang.string(DddCommandRules.kebab(c)) + ", " + bodies.get(c)
                            + ")"));
            t.lines.add(lang.stmt("assertMoved(moved)"));
            for (EntitySpec.StateMachine m : moving) {
                String shown = stateJson(m.field());
                if (shown == null || graph.machines.indexOf(m) < 0) continue;
                t.lines.add(lang.stmt("assertValue(moved, " + lang.string(shown) + ", "
                        + lang.string(stateValue(m, m.moveOf(c).to())) + ")"));
                for (String[] stamp : DddStateRules.stampedStates(e)) {
                    if (!stamp[1].equals(m.field())
                            || !stamp[2].equals(m.moveOf(c).to())) continue;
                    FieldSpec shownStamp = field(dto, stamp[0]);
                    if (shownStamp == null || shownStamp.hasDslAny("writeonly", "nooutput")) continue;
                    t.lines.add(lang.stmt("assertStamped(moved, " + lang.string(json(shownStamp)) + ")"));
                }
            }
        }

        private void refused(
                String c,
                List<String> at,
                Map<String, String> bodies,
                String key,
                String pathConstant,
                String code,
                EntitySpec.StateMachine m,
                String state) {
            Test t = test(
                    c + "IsRefusedWhen" + camel(m.field()) + "Is" + camel(state),
                    c + " is refused when " + m.field() + " is " + state + " (409 " + code + ")");
            t.lines.add(lang.val("id", storedRow()));
            steps(t, at, bodies, pathConstant);
            t.lines.add(
                    lang.stmt("assertRefused(command(" + pathConstant + ", id, " + lang.string(DddCommandRules.kebab(c))
                            + ", " + bodies.get(c) + "), 409, " + lang.string(code) + ")"));
        }

        private void steps(Test t, List<String> at, Map<String, String> bodies, String pathConstant) {
            for (int i = 1; i < at.size(); i++) {
                String c = at.get(i).substring(0, at.get(i).indexOf('@'));
                t.lines.add(lang.stmt("given(command(" + pathConstant + ", id, " + lang.string(DddCommandRules.kebab(c))
                        + ", " + bodies.get(c) + "))"));
            }
        }

        /** What a command is sent with: null when it takes no body, obj(...) of its required parameters. */
        private String commandBody(String command) {
            return commandBody(command, false);
        }

        /**
         * As commandBody - where the case of @access sends it as its caller, a row a parameter names is made
         * as the rows of the case are (sys: the administrator, or the application itself).
         */
        private String commandBody(String command, boolean asTheRows) {
            for (EntitySpec.CommandSpec cmd : e.commands()) {
                if (!cmd.name().equals(command)) continue;
                if (cmd.dtoName() == null) return "null";
                List<String[]> parts = new ArrayList<String[]>();
                for (FieldSpec p : cmd.params()) {
                    if (!sent(p)) continue;
                    Builder named = namedRow(p);
                    String v;
                    if (named != null && named.problem != null) {
                        return null;
                    } else if (named != null) {
                        String id = named.id(named.e.servedKey().get(0).name());
                        v = asTheRows ? sys(id) : id;
                    } else {
                        v = value(
                                e,
                                dto,
                                p,
                                java.util.Collections.<Promise>emptyList(),
                                new ArrayDeque<String>(),
                                new Builder(e));
                    }
                    if (v == null) return null;
                    parts.add(new String[] {p.name(), v});
                }
                return obj(parts);
            }
            return "null";
        }

        /**
         * The builder of the row a command's parameter names: a parameter named as the field that holds a
         * reference's key, of its type (boardId of board: Board, by id) - which the generated move keeps
         * - is the key of a row the test makes first, as a row that needs one makes it: a fixed value
         * names no row of the test's (issue 295). Null for any other parameter; one with its problem
         * where the row cannot be made.
         */
        private Builder namedRow(FieldSpec p) {
            FieldSpec held = field(e, p.name());
            if (held == null || held.isList() || !simple(held.typeName()).equals(simple(p.typeName()))) return null;
            String ref = reference(held);
            FieldSpec shown = field(dto, p.name());
            if (ref == null && shown != null) ref = reference(shown);
            int dot = ref == null ? -1 : ref.indexOf('.');
            if (dot <= 0) return null;
            FieldSpec relation = field(e, ref.substring(0, dot));
            if (relation == null || relation.isList()) return null;
            EntitySpec other = entity(e, simple(relation.typeName()));
            if (other == null || !other.served()) return null;
            String keyName = ref.substring(dot + 1);
            if (!keyName.isEmpty() && !keyName.equals(other.servedKey().get(0).name())) return null;
            Builder made = builder(other, new ArrayDeque<String>());
            if (made.problem == null) guarded |= ServiceAccessRules.guarded(other);
            return made;
        }

        /** The JSON name the answer shows the lifecycle's field by, or null when it does not show it. */
        private String stateJson(String fieldName) {
            FieldSpec f = field(dto, fieldName);
            if (f == null || f.hasDslAny("writeonly", "nooutput")) return null;
            return json(f);
        }

        private String stateValue(EntitySpec.StateMachine m, String state) {
            String v = enumValue(
                    dto.isKnownEnum(simple(field(e, m.field()).typeName())) ? dto : e,
                    simple(field(e, m.field()).typeName()),
                    state);
            return v == null ? state : v;
        }

        // ---- constraints

        /** Each constraint of what a request writes, at its boundary and one past it. */
        void constraints(Builder own) {
            String pathConstant = constant(e);
            FieldSpec pk = e.servedKey().size() == 1 ? e.servedKey().get(0) : null;
            int before = tests.size();
            for (FieldSpec f : dto.ownFields()) {
                if (removedKey(dto, f)) continue;
                String ref = reference(f);
                if (ref == null && !writable(e, f)) continue;
                if (pk != null && f.name().equals(pk.name()) && ServiceAccessRules.keyGenerated(pk)) continue;
                if (byPut && pk != null && f.name().equals(pk.name())) continue;
                String name = json(f);
                // Not one whose row starts with a default: a create may leave that out.
                if (f.required() && !DtoDefaults.mayBeLeftOut(dto, f, false) && (ref != null || writable(e, f))) {
                    if (byPut) {
                        skip(e.getName() + "." + f.name() + " is required: an update keeps what it does not send, so"
                                + " it is checked by a create - " + noCreate);
                    } else {
                        Test t = test(f.name() + "IsRequired", f.name() + " is required (400 NotNull)");
                        t.lines.add(lang.stmt("assertFieldError(post(" + pathConstant + ", withValue(" + newRow() + ", "
                                + lang.string(name) + ", null)), " + lang.string(f.name()) + ", \"NotNull\")"));
                    }
                }
                if (ref != null) continue;
                if (f.isList()) {
                    if (byPut) {
                        if (f.dslValueAny("minsize") != null)
                            skip(e.getName() + "." + f.name() + " @minsize: checked by a create - " + noCreate);
                        continue;
                    }
                    listSize(f, pathConstant);
                    continue;
                }
                String type = simple(f.typeName());
                if (dto.isKnownEnum(type) || dto.isEmbeddableType(type)) continue;
                if (f.isStringType()) {
                    textMarks(f, pathConstant);
                    strings(f, pathConstant);
                    continue;
                }
                if (temporalKind(f) != null) {
                    clockMarks(f, pathConstant);
                    continue;
                }
                if (numeric(f)) bounds(f, pathConstant);
            }
            // Neither a create nor an update to send the values with: no field is checked (issue 358).
            if (!postsNew && !byPut && tests.size() > before) {
                tests.subList(before, tests.size()).clear();
                String update =
                        !updates() ? ", and no update" : noneOnly("update") ? ", and no update (update=none)" : "";
                skip(
                        storedRow() == null && update.isEmpty() && noRow != null
                                ? noRow
                                : e.getName() + ": its fields are not checked - " + noCreate + update);
            }
        }

        /**
         * The marks @notblank and @email, as the DTO writes them on text: a value passes,
         * blank text is refused (400 NotBlank), and the address without its @
         * (400 Email).
         */
        private void textMarks(FieldSpec f, String pathConstant) {
            String name = json(f);
            boolean blank = blankRefused(f);
            boolean email = f.hasDsl("email");
            if (!blank && !email) return;
            String passes = value(e, dto, f, promises, new ArrayDeque<String>(), new Builder(e));
            if (passes == null) {
                skip(e.getName() + "." + f.name() + " @" + (blank ? "notblank" : "email") + ": no value of "
                        + f.typeName() + " can be built");
                return;
            }
            if (blank) {
                // With a default the field may be missing, which @NotBlank refuses: a @Pattern stands for it
                // (dto-validation).
                String code = DtoDefaults.mayBeLeftOut(dto, f, false) ? "Pattern" : "NotBlank";
                Test t = fieldTest(
                        f.name() + "NotBlank", f.name() + ": text passes, blank text is refused (400 " + code + ")");
                t.lines.add(lang.stmt(taken(sending(pathConstant, name, passes))));
                t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, "\"   \"") + ", "
                        + lang.string(f.name()) + ", " + lang.string(code) + ")"));
            }
            if (!email) return;
            if (f.hasDsl("pattern")) {
                // The value is the pattern's: an address only where the pattern makes one.
                int max = f.validationMaxLength();
                String sample = PatternSample.matching(regex(f), Math.max(0, f.minLength()), max >= 0 ? max : 64);
                if (sample == null || sample.indexOf('@') <= 0) {
                    skip(e.getName() + "." + f.name() + " @email: the value its @pattern makes is no address");
                    return;
                }
            }
            Test t = fieldTest(
                    f.name() + "Email",
                    f.name() + ": an address passes, the address without its @ is refused (400 Email)");
            t.lines.add(lang.stmt(taken(sending(pathConstant, name, passes))));
            t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, passes + ".replace(\"@\", \"\")")
                    + ", " + lang.string(f.name()) + ", \"Email\")"));
        }

        /**
         * The marks @past, @pastorpresent, @future and @futureorpresent on a date or a
         * time: a year ago (from now) passes, a moment past now the other way is
         * refused - read from the clock when the test runs, so no time zone moves
         * it across now: a date two days from today (a midnight passing during
         * the request leaves it a day away), a datetime or a timestamp one day.
         */
        private void clockMarks(FieldSpec f, String pathConstant) {
            String name = json(f);
            String[][] marks = {
                {"past", "Past"},
                {"pastorpresent", "PastOrPresent"},
                {"future", "Future"},
                {"futureorpresent", "FutureOrPresent"}
            };
            boolean past = f.hasDslAny("past", "pastorpresent");
            boolean future = f.hasDslAny("future", "futureorpresent");
            if (past && future) {
                skip(e.getName() + "." + f.name() + ": @past and @future together - no value is both");
                return;
            }
            for (String[] mark : marks) {
                if (!f.hasDsl(mark[0])) continue;
                boolean before = mark[0].startsWith("past");
                String passes = moment(f, before ? -365 : 365, lang);
                int days = "date".equals(temporalKind(f)) ? 2 : 1;
                String refused = moment(f, before ? days : -days, lang);
                if (passes == null || refused == null) {
                    skip(e.getName() + "." + f.name() + " @" + mark[0] + ": "
                            + ("time".equals(temporalKind(f))
                                    ? "a time of day is past or future by the hour the test runs at"
                                    : "its format writes no date"));
                    continue;
                }
                Test t = fieldTest(
                        f.name() + mark[1],
                        f.name() + ": a year " + (before ? "ago" : "from now") + " passes, "
                                + (days == 2
                                        ? (before ? "two days ahead" : "two days ago")
                                        : (before ? "tomorrow" : "yesterday"))
                                + " is refused (400 " + mark[1] + ")");
                t.lines.add(lang.stmt(taken(sending(pathConstant, name, passes))));
                t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, refused) + ", "
                        + lang.string(f.name()) + ", " + lang.string(mark[1]) + ")"));
            }
        }

        private void strings(FieldSpec f, String pathConstant) {
            String name = json(f);
            String regexp = regex(f);
            int max = f.validationMaxLength();
            int min = f.minLength();
            if (regexp != null) {
                String matching = PatternSample.matching(regexp, Math.max(min, 0), max >= 0 ? max : 64);
                String other = PatternSample.notMatching(regexp, matching);
                if (matching != null && other == null && PatternSample.lookaheads(regexp)) {
                    // What a lookahead refuses is what is tested: a value the rest refuses would not show it.
                    skip(e.getName() + "." + f.name() + " @pattern: no value the generator can build matches the rest"
                            + " of " + f.patternRegexp() + " and misses one of its lookaheads");
                } else if (matching == null || other == null) {
                    skip(e.getName() + "." + f.name() + " @pattern: no value the generator can build "
                            + (matching == null ? "matches" : "fails") + " " + f.patternRegexp());
                } else {
                    Test t = fieldTest(
                            f.name() + "Pattern",
                            f.name() + ": a value that matches passes, one that does not is"
                                    + " refused (400 Pattern)");
                    // Varied per row where the pattern lets it: a unique field takes a value of its own each time.
                    String passes = text(f, false);
                    t.lines.add(lang.stmt(
                            taken(sending(pathConstant, name, passes != null ? passes : lang.string(matching)))));
                    t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, lang.string(other)) + ", "
                            + lang.string(f.name()) + ", \"Pattern\")"));
                }
                // A length past the bound is refused whatever it holds; the bound itself only by a value that matches.
                if (max >= 0) patternLength(f, pathConstant, regexp, max, max + 1);
                if (min > 0) patternLength(f, pathConstant, regexp, min, min - 1);
                return;
            }
            boolean email = f.hasDsl("email");
            if (max >= 0) {
                if (email && max < 6) {
                    skip(e.getName() + "." + f.name() + " length: no email is " + max + " characters long");
                } else {
                    Test t = fieldTest(
                            f.name() + "Length",
                            f.name() + ": " + max + " characters pass, " + (max + 1) + " are refused (400 Size)");
                    String fits = email ? "email(" + max + ")" : "text(" + max + ")";
                    String past = email ? "email(" + (max + 1) + ")" : "text(" + (max + 1) + ")";
                    t.lines.add(lang.stmt(taken(sending(pathConstant, name, fits))));
                    t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, past) + ", "
                            + lang.string(f.name()) + ", \"Size\")"));
                }
            }
            if (min > 0) {
                if (email && min < 7) {
                    skip(e.getName() + "." + f.name() + " length: no email is " + (min - 1) + " characters long");
                } else {
                    Test t = fieldTest(
                            f.name() + "LeastLength",
                            f.name() + ": " + min + " characters pass, " + (min - 1) + " are refused (400 Size)");
                    String fits = email ? "email(" + min + ")" : "text(" + min + ")";
                    String past = email ? "email(" + (min - 1) + ")" : "text(" + (min - 1) + ")";
                    t.lines.add(lang.stmt(taken(sending(pathConstant, name, fits))));
                    t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, past) + ", "
                            + lang.string(f.name()) + ", \"Size\")"));
                }
            }
        }

        /** The length of a field with @pattern: a matching value of the bound passes, when one exists; one past it is refused. */
        private void patternLength(FieldSpec f, String pathConstant, String regexp, int bound, int past) {
            String name = json(f);
            String fits = PatternSample.matching(regexp, bound, bound);
            Test t = fieldTest(
                    f.name() + (past > bound ? "Length" : "LeastLength"),
                    f.name() + ": " + (fits == null ? "" : bound + " characters pass, ") + past
                            + (past == 1 ? " character is" : " characters are") + " refused (400 Size)");
            if (fits != null) {
                t.lines.add(lang.stmt(taken(sending(pathConstant, name, lang.string(fits)))));
            }
            t.lines.add(lang.stmt("assertFieldError(" + sending(pathConstant, name, "text(" + past + ")") + ", "
                    + lang.string(f.name()) + ", \"Size\")"));
        }

        private void bounds(FieldSpec f, String pathConstant) {
            String name = json(f);
            Range promised = new Range();
            String promise = null;
            for (Promise p : promises) {
                if (f.name().equals(p.field) && !p.size && p.bound != null) {
                    bound(promised, p.operator, p.bound);
                    promise = p.condition;
                }
            }
            String[][] ends = {{"min", "Min", "atLeast"}, {"max", "Max", "atMost"}};
            for (String[] end : ends) {
                String declared = "min".equals(end[0])
                        ? f.dslValueAny("min", "minval", "minvalue")
                        : f.dslValueAny("max", "maxval", "maxvalue");
                BigDecimal v = number(declared);
                if (v == null) continue;
                if (whole(f) && v.stripTrailingZeros().scale() > 0) {
                    skip(e.getName() + "." + f.name() + " @" + end[0] + "(" + plain(v) + "): a whole number field");
                    continue;
                }
                if (float32(f) && fractional(v)) {
                    skip(e.getName() + "." + f.name() + " @" + end[0] + "(" + plain(v) + "): a float holds no exact "
                            + plain(v) + ", and its check compares the float widened to a double");
                    continue;
                }
                BigDecimal past = "min".equals(end[0]) ? v.subtract(step(f)) : v.add(step(f));
                if (!promised.admits(v)) {
                    skip(e.getName() + "." + f.name() + " @" + end[0] + "(" + plain(v) + "): @invariant(" + promise
                            + ") refuses the boundary");
                    continue;
                }
                // As the DTO writes it: the bound as declared decides (@max(5.0) on a double is a DecimalMax).
                String code = DtoBaseRules.decimalBound(f, DtoBaseRules.Bound.split(declared)[0].trim(), false)
                        ? "Decimal" + end[1]
                        : end[1];
                Test t = fieldTest(
                        f.name() + end[1],
                        f.name() + ": " + plain(v) + " passes, " + plain(past) + " is refused (400 " + code + ")");
                t.lines.add(lang.stmt(taken(sending(pathConstant, name, "num(" + lang.string(plain(v)) + ")"))));
                t.lines.add(lang.stmt("assertFieldError("
                        + sending(pathConstant, name, "num(" + lang.string(plain(past)) + ")") + ", "
                        + lang.string(f.name()) + ", " + lang.string(code) + ")"));
            }
        }

        /** The least size a list takes, minsize(n): n members pass (the row as built), n - 1 are refused (400 Size). */
        private void listSize(FieldSpec f, String pathConstant) {
            BigDecimal least = number(f.dslValueAny("minsize"));
            if (least == null || least.intValue() < 1) return;
            int n = least.intValue();
            String member = member(e, f, new ArrayDeque<String>(), new Builder(e));
            if (member == null) return;
            List<String> fewer = new ArrayList<String>();
            for (int i = 0; i < n - 1; i++) fewer.add(member);
            Test t = test(f.name() + "Size", f.name() + ": " + n + " pass, " + (n - 1) + " are refused (400 Size)");
            t.lines.add(lang.stmt("assertCreated(post(" + pathConstant + ", " + newRow() + "))"));
            t.lines.add(lang.stmt("assertFieldError(post(" + pathConstant + ", withValue(" + newRow() + ", "
                    + lang.string(json(f)) + ", list(" + String.join(", ", fewer) + "))), " + lang.string(f.name())
                    + ", \"Size\")"));
        }

        // ---- invariants

        /** Each promise the generator can read: its boundary passes, one past it is refused (422, its code). */
        void invariants(Builder own) {
            if (!postsNew && !promises.isEmpty()) {
                skip(e.getName() + " @invariant: checked by a create - " + noCreate);
                return;
            }
            String pathConstant = constant(e);
            for (Promise p : promises) {
                FieldSpec f = p.field == null ? null : field(dto, p.field);
                if (p.operator == null || f == null) {
                    skip(e.getName() + " @invariant(" + p.condition + "): only a field compared with a number, a"
                            + " collection's size, notNull and notEmpty are tested");
                    continue;
                }
                String name = json(f);
                if (p.size || "notEmpty".equals(p.operator)) {
                    int least = members(f, java.util.Collections.singletonList(p));
                    if (least < 1 || ("<".equals(p.operator) || "<=".equals(p.operator))) {
                        skip(e.getName() + " @invariant(" + p.condition + "): only a least size is tested");
                        continue;
                    }
                    BigDecimal minsize = number(f.dslValueAny("minsize"));
                    if ((minsize != null && minsize.intValue() >= least) || f.required()) {
                        skip(e.getName() + " @invariant(" + p.condition
                                + "): the DTO refuses fewer members first (400)");
                        continue;
                    }
                    String member = member(e, f, new ArrayDeque<String>(), new Builder(e));
                    if (member == null) continue;
                    List<String> fewer = new ArrayList<String>();
                    for (int i = 0; i < least - 1; i++) fewer.add(member);
                    Test t = test(
                            "invariant" + camel(f.name()) + "Size",
                            "@invariant(" + p.condition + "): " + least + " pass, " + (least - 1) + " are refused (422 "
                                    + p.code + ")");
                    t.lines.add(lang.stmt("assertCreated(post(" + pathConstant + ", " + newRow() + "))"));
                    t.lines.add(lang.stmt("assertRefused(post(" + pathConstant + ", withValue(" + newRow() + ", "
                            + lang.string(name) + ", list(" + String.join(", ", fewer) + "))), 422, "
                            + lang.string(p.code) + ")"));
                    continue;
                }
                if ("notNull".equals(p.operator)) {
                    if (f.required()) {
                        skip(e.getName() + " @invariant(" + p.condition + "): " + f.name() + " is required - the DTO"
                                + " refuses it first (400)");
                        continue;
                    }
                    Test t = test(
                            "invariant" + camel(f.name()) + "NotNull",
                            "@invariant(" + p.condition + "): a " + e.getName() + " without " + f.name()
                                    + " is refused (422 " + p.code + ")");
                    t.lines.add(lang.stmt("assertCreated(post(" + pathConstant + ", " + newRow() + "))"));
                    t.lines.add(lang.stmt("assertRefused(post(" + pathConstant + ", withValue(" + newRow() + ", "
                            + lang.string(name) + ", null)), 422, " + lang.string(p.code) + ")"));
                    continue;
                }
                if (!numeric(f)) {
                    skip(e.getName() + " @invariant(" + p.condition + "): " + f.name() + " is not a number");
                    continue;
                }
                if (float32(f) && fractional(p.bound)) {
                    skip(e.getName() + " @invariant(" + p.condition + "): a float holds no exact " + plain(p.bound));
                    continue;
                }
                BigDecimal[] whole = whole(f) ? wholeEnds(p.operator, p.bound) : null;
                if (whole(f) && whole == null) {
                    skip(e.getName() + " @invariant(" + p.condition + "): no whole number of " + f.name() + " is "
                            + plain(p.bound));
                    continue;
                }
                BigDecimal step = step(f);
                BigDecimal passes;
                BigDecimal fails;
                switch (whole != null ? "whole" : p.operator) {
                    case "whole":
                        passes = whole[0];
                        fails = whole[1];
                        break;
                    case ">":
                        passes = p.bound.add(step);
                        fails = p.bound;
                        break;
                    case ">=":
                        passes = p.bound;
                        fails = p.bound.subtract(step);
                        break;
                    case "<":
                        passes = p.bound.subtract(step);
                        fails = p.bound;
                        break;
                    case "<=":
                        passes = p.bound;
                        fails = p.bound.add(step);
                        break;
                    default:
                        passes = p.bound;
                        fails = p.bound.add(step);
                        break;
                }
                Range dtoBounds = dtoRange(f);
                if (!dtoBounds.admits(fails) || !dtoBounds.admits(passes)) {
                    skip(e.getName() + " @invariant(" + p.condition
                            + "): the DTO's @min/@max refuse the value first (400)");
                    continue;
                }
                Test t = test(
                        "invariant" + camel(f.name()),
                        "@invariant(" + p.condition + "): " + plain(passes) + " passes, " + plain(fails)
                                + " is refused (422 " + p.code + ")");
                t.lines.add(lang.stmt("assertCreated(post(" + pathConstant + ", withValue(" + newRow() + ", "
                        + lang.string(name) + ", num(" + lang.string(plain(passes)) + "))))"));
                t.lines.add(lang.stmt("assertRefused(post(" + pathConstant + ", withValue(" + newRow() + ", "
                        + lang.string(name) + ", num(" + lang.string(plain(fails)) + "))), 422, "
                        + lang.string(p.code) + ")"));
            }
        }

        // ---- @access

        /** How many of the tests are of @access: the support class then signs their callers in. */
        int accessTests;

        /** How many of them read the row back after a refused write: the support class then has what they call. */
        int readBackTests;

        /** How many of them are sent to the export: the support class then has exporting and what checks the file. */
        int exportAccessTests;

        /** How many of them are sent to PUT .../batch and POST .../delete: the support class then has their requests. */
        int batchTests;

        /** The levels @access names, operation -> its text as AccessPolicy reads it ("*" the default). */
        private final Map<String, String> entries = new LinkedHashMap<String, String>();

        /** How a test makes a row of a given owner: self, sent, claimed - or null, and ownershipProblem says why. */
        private String ownership;

        private String ownershipProblem;
        private FieldSpec ownerDto;
        /** The rows of the cases are made as the application itself: signIn() signs in no administrator. */
        boolean systemRows;

        /** Whether the owner is the key the request chooses: create keys the row by the caller's id. */
        private boolean keyedByOwner;
        /** The @owner field create claims for the caller, where it is required (!); null otherwise. */
        private String requiredClaim;

        private Callers callers;
        private Principal principal;

        boolean declaresAccess() {
            String declared = e.metaText("access");
            return declared != null && !declared.trim().isEmpty();
        }

        /**
         * The tests of @access: each operation the API serves - read, search, create,
         * update, delete and each command - at the level its entry gives it, else the
         * default (*), else admin. A caller each term of it lets in passes; a visitor, a
         * caller of a role no term lets in and, where owner is a word, a caller on
         * another's row are refused - by the status and code the generated checks
         * answer. Each test signs in principals of its own (signIn(role)) and makes its
         * own rows. The search's cases are sent to the export too, and those of update and delete to PUT .../batch
         * and POST .../delete. What the generator cannot test is counted, with why.
         */
        void access(Principal p, String noPrincipal) {
            if (!declaresAccess()) return;
            String name = e.getName();
            if (p == null) {
                accessSkip(name + " @access: not tested - no caller can be signed in ("
                        + (noPrincipal != null ? noPrincipal : "the run has no generated sign-in, @signin") + ")");
                return;
            }
            // The entries are read when the tests are planned (readEntries): create=none decides what else is.
            if (unreadAccess != null) {
                accessSkip(name + " @access: '" + unreadAccess + "' is not read as operation=level, so none of it"
                        + " is tested (the application would not start)");
                entries.clear();
                return;
            }
            principal = p;
            callers = new Callers(p, entries.values());
            systemRows = !callers.adminSignsIn();
            ownership();
            int before = tests.size();
            if (e.servedKey().size() != 1) {
                accessSkip(name + " @access: a composite key - only create is tested");
            }
            boolean rows = e.servedKey().size() == 1;
            if (rows && served("read")) accessOf("read", null);
            if (rows && served("search")) accessOf("search", null);
            // The export is the search's own call: the rows the caller's search holds, the same refusals.
            if (rows && exportServed()) accessOf("search", EXPORT_VIA);
            accessOf("create", null);
            if (rows && updates()) accessOf("update", null);
            if (rows && deletes()) accessOf("delete", null);
            // The batch endpoints run the one-row update and delete for each row; they may be all the API writes with.
            if (rows && batchServed("batchUpdate")) batchAccessOf("update", "PUT /batch", batchUpdated);
            if (rows && batchServed("deleteBatch")) batchAccessOf("delete", "POST /delete", batchDeleted);
            boolean split = s.commands && DddBehaviorRules.splits(e);
            // A layered CoreService writes each move as a command too, checked as the DDD ones are (issue 409).
            boolean layered = s.lifecycles && io.elasticore.base.model.pub.rules.base.ServiceStateRules.writes(e);
            if (rows && (split || layered)) {
                // POST /{id}/command: each declared command of a split root, and each move of a lifecycle.
                Set<String> done = new LinkedHashSet<String>();
                if (split) {
                    for (EntitySpec.CommandSpec c : e.commands()) done.add(c.name());
                }
                if (s.lifecycles) {
                    for (EntitySpec.StateMachine m : e.stateMachines()) {
                        for (EntitySpec.Move mv : m.moves()) {
                            if (DddStateRules.writesMove(e, mv.command())) done.add(mv.command());
                        }
                    }
                }
                for (String c : done) accessOf(c, null);
            }
            accessTests = tests.size() - before;
        }

        /** Whether the API serves an update of one row: PUT, not left out, and not a root with nothing to edit. */
        private boolean updates() {
            if (e.hasMeta("readonly")) return false;
            if (ControllerBaseRules.exposeOmitted(e).contains("update")) return false;
            if (ControllerBaseRules.restExcluded(e, true).contains("update")) return false;
            return !(s.commands && DddCommandRules.nothingEditable(e));
        }

        private boolean deletes() {
            if (e.hasMeta("readonly")) return false;
            if (ControllerBaseRules.exposeOmitted(e).contains("deleteById")) return false;
            return !ControllerBaseRules.restExcluded(e, true).contains("deleteById");
        }

        /** Where a case is sent to the export, or to a batch endpoint, rather than to the one-row or the search's request. */
        private static final String EXPORT_VIA = "export";

        private static final String BATCH_VIA = "batch";

        /**
         * Whether the controller serves PUT .../batch (batchUpdate) or POST .../delete (deleteBatch): neither
         * a readonly entity, nor what the methods of @expose or @restExclude leave out, nor a root with nothing to
         * edit leaves it out. It is served with the one-row update, and with the one-row delete, never without it:
         * updateBatch or deleteBatch alone, in the methods of @expose, serve neither endpoint, as the controller drops
         * a method with those it calls.
         */
        private boolean batchServed(String endpoint) {
            if (e.hasMeta("readonly") || !served(endpoint)) return false;
            return !("batchUpdate".equals(endpoint) && s.commands && DddCommandRules.nothingEditable(e));
        }

        /**
         * The cases of a batch endpoint the model serves, where this run wrote it on the controller: a rule set may
         * leave it out and a controller the merge keeps is the developer's, and a case sent to a missing endpoint is a 405.
         */
        private void batchAccessOf(String op, String endpoint, Set<String> written) {
            if (written.contains(key(modelOf.get(e), e.getName()))) {
                accessOf(op, BATCH_VIA);
                return;
            }
            accessSkip(e.getName() + " batch " + op + ": its controller has no " + endpoint + " - a rule set leaves it"
                    + " out, or the controller is yours without it");
        }

        /**
         * Whether this run wrote POST .../export for the entity, and its rows are told apart by the key the search
         * answers. The file is the rows of the search's call whether or not the API serves the search itself.
         */
        private boolean exportServed() {
            return ControllerBaseRules.exports(e)
                    && exported.contains(key(modelOf.get(e), e.getName()))
                    && searchAnswersKey();
        }

        /**
         * How a row of a given owner is made: the caller's own row where the entity is
         * the one they sign in as and @owner is its key (self); one the administrator
         * makes with the owner set, where a request may send it (sent); one the owner
         * makes, who owns what they create (claimed).
         */
        private void ownership() {
            FieldSpec owner = ServiceAccessRules.ownerField(e);
            if (owner == null) {
                ownershipProblem = e.metaValue("owner") == null
                        ? "it has no @owner"
                        : "@owner(" + e.metaValue("owner").trim() + ") names no field the row holds";
                return;
            }
            FieldSpec pk = e.servedKey().size() == 1 ? e.servedKey().get(0) : null;
            boolean ownerIsKey = pk != null && pk.name().equals(owner.name());
            // What create claims (ServiceAccessRules.accessCreate): a key the request chooses is the caller's id - a
            // visitor, who has none, is refused (401); any other owner is set to it - a visitor's to none.
            keyedByOwner = ownerIsKey && !ServiceAccessRules.keyGenerated(pk);
            requiredClaim = !ownerIsKey && owner.required() ? owner.name() : null;
            if (ownerIsKey && principal.spec != null && path(principal.spec).equals(path(e))) {
                ownership = "self";
                return;
            }
            if (ownerIsKey && ServiceAccessRules.keyGenerated(pk)) {
                ownershipProblem = "@owner(" + owner.name() + ") is its generated key, which no caller's is";
                return;
            }
            FieldSpec sent = field(dto, owner.name());
            // The administrator - and the application itself, where no administrator signs in (sys) - keeps the owner
            // a request names; anyone else owns what they create.
            if (sent != null
                    && !(ownerIsKey && ServiceAccessRules.keyGenerated(pk))
                    && writable(e, sent)
                    && !sent.hasDslAny("writeonly")
                    && !io.elasticore.base.model.pub.rules.base.WriteGuardRules.serverSet(sent)) {
                ownership = "sent";
                ownerDto = sent;
                return;
            }
            ownership = "claimed";
        }

        /** The level of an operation as the generated checks read it: its entry, else *, else admin. */
        private AccessExpression level(String operation) {
            String text = entries.containsKey(operation)
                    ? entries.get(operation)
                    : entries.containsKey("*") ? entries.get("*") : "admin";
            return AccessExpression.parse(text);
        }

        /**
         * What the generated code answers the caller, as AccessPolicy and the service
         * call it: null when let in, else 401, 403 or 404. A read and a write of one row
         * ask the level, then whether the row is the caller's (404 when it is not); the
         * API reads the row before it deletes it, so a delete asks the read first.
         */
        String outcome(String op, Who w, boolean mine) {
            return outcome(op, w, mine, true);
        }

        /**
         * As outcome, for a delete that is asked the read first or not: DELETE /{key} reads the row before it
         * deletes it (the controller's findById), POST .../delete calls deleteById for each key and asks the delete only.
         */
        private String outcome(String op, Who w, boolean mine, boolean readFirst) {
            if ("delete".equals(op) && readFirst) {
                String read = outcome("read", w, mine);
                if (read != null) return read;
            }
            AccessExpression x = level("search".equals(op) ? "read" : op);
            String refused = Policy.require(x, w);
            // Keyed by its owner: a visitor has no identity to key the row by.
            if ("create".equals(op) && refused == null && w.visitor && keyedByOwner) return "401";
            if (refused != null || "create".equals(op) || "search".equals(op)) return refused;
            return Policy.owns(x, w, mine);
        }

        /**
         * The tests of one operation - sent where via says: to the one-row request or the search's (null), to the
         * export (EXPORT_VIA: the search's cases) or to the batch endpoint of an update or a delete (BATCH_VIA).
         */
        private void accessOf(String op, String via) {
            boolean search = "search".equals(op);
            boolean create = "create".equals(op);
            boolean batch = BATCH_VIA.equals(via);
            // Only the one-row delete is read first (the controller finds the row); the batch asks the delete alone.
            boolean readFirst = !batch;
            String levelOp = search ? "read" : op;
            AccessExpression x = level(levelOp);
            String said = (EXPORT_VIA.equals(via)
                            ? "export, read="
                            : batch ? "batch " + op + "=" : search ? "search, read=" : op + "=")
                    + x.text()
                    + (entries.containsKey(levelOp) ? "" : entries.containsKey("*") ? " (from *)" : " (the default)");
            String where = e.getName() + " " + said;
            if (create && !modelRow) {
                accessSkip(where + ": " + noCreate);
                return;
            }
            boolean ownerWord = x.mentions("owner")
                    || ("delete".equals(op) && readFirst && level("read").mentions("owner"));
            if (!create && ownerWord && ownership == null) {
                accessSkip(where + ": owner is a word of it, and " + ownershipProblem + " - so no row of a caller's"
                        + " own is made");
                return;
            }
            String steps = null;
            if ("delete".equals(op) || (!create && !search && !"read".equals(op) && !"update".equals(op))) {
                steps = stepsTo(op);
            }
            String body = null;
            if (!create && !search && !"read".equals(op) && !"update".equals(op) && !"delete".equals(op)) {
                body = commandBody(op, true);
                if (body == null) {
                    accessSkip(where + ": no value can be built for a parameter the command requires");
                    return;
                }
            }
            Set<String> seen = new java.util.HashSet<String>();
            // A caller each term lets in.
            for (List<String> term : x.terms()) {
                if (term.contains("none")) continue;
                Who w = callers.forTerm(term);
                if (w == null) {
                    accessSkip(where + ": " + callers.problem);
                    continue;
                }
                if (create && !postsNew) {
                    accessSkip(where + ": " + w.label + " is let in by it, which a create of the model's row checks - "
                            + noCreate);
                    continue;
                }
                if (create && w.visitor && keyedByOwner) {
                    accessSkip(where + ": a visitor is let in by it, and refused (401) - @owner is the key the request"
                            + " chooses, and a visitor has no identity to key the row by");
                    continue;
                }
                if (create && w.visitor && requiredClaim != null) {
                    accessSkip(where + ": a visitor's create clears @owner(" + requiredClaim + "), which is required"
                            + " (!), so the row cannot be saved");
                    continue;
                }
                boolean mine = term.contains("owner") && !create;
                // A row not theirs first; theirs where the read before a delete would refuse another's.
                if (!create && !mine && outcome(op, w, false, readFirst) != null && canOwn(w)) mine = true;
                if (outcome(op, w, mine, readFirst) != null) {
                    accessSkip(where + ": " + w.label + " is let in by it, and refused "
                            + ("delete".equals(op) && readFirst
                                    ? "by read=" + level("read").text() + " first - the API reads the row before it"
                                            + " deletes it"
                                    : "on a row not theirs"));
                    continue;
                }
                if (!seen.add("in:" + w.key() + mine)) continue;
                if (steps == null && needsState(op)) {
                    accessSkip(where + ": no sequence of commands brings a new row to a state it is given in");
                    continue;
                }
                caseOf(op, via, said, w, mine, false, null, steps, body);
            }
            // A visitor, where the entry does not let one in.
            Who visitor = callers.visitor();
            String refusal = outcome(op, visitor, false, readFirst);
            if (refusal != null) caseOf(op, via, said, visitor, false, false, refusal, steps, body);
            // Nobody may (none): the administrator is refused too, as AccessPolicy answers it (403 forbidden).
            if (noneOnly(x)) {
                Who admin = callers.admin();
                if (admin == null) accessSkip(where + ": " + callers.problem);
                else if (seen.add("none:" + admin.key()))
                    caseOf(op, via, said, admin, false, false, "403", steps, body);
            }
            // A caller of a role no term lets in - on a row of theirs, where owner is a word: the role decides.
            for (Who w : callers.candidates()) {
                boolean byRole = Policy.require(x, w) != null
                        || ("delete".equals(op) && readFirst && Policy.require(level("read"), w) != null);
                if (!byRole) continue;
                boolean mine = !create && ownerWord && canOwn(w);
                String r = outcome(op, w, mine, readFirst);
                if (r != null && seen.add("role:" + w.key())) caseOf(op, via, said, w, mine, false, r, steps, body);
                break;
            }
            // Where owner is a word: a caller each owner term lets in, on another's row.
            if (create || !x.mentions("owner")) return;
            for (List<String> term : x.terms()) {
                if (!term.contains("owner") || term.contains("none")) continue;
                Who w = callers.forTerm(term);
                if (w == null || !seen.add("other:" + w.key())) continue;
                if (search) {
                    if (Policy.require(x, w) != null || Policy.seesAll(x, w)) continue;
                    caseOf(op, via, said, w, false, true, null, steps, body);
                    continue;
                }
                String r = outcome(op, w, false, readFirst);
                if (r != null) caseOf(op, via, said, w, false, true, r, steps, body);
            }
        }

        /** Whether the operation is a move of a lifecycle, or a delete a lifecycle guards: a new row may not be where it is given. */
        private boolean needsState(String op) {
            if ("delete".equals(op)) return s.lifecycles && DddStateRules.guardsDelete(e);
            if (!s.lifecycles) return false;
            for (EntitySpec.StateMachine m : e.machinesOf(op)) {
                if (e.lifecycleProblem(m) == null) return true;
            }
            return false;
        }

        /**
         * The commands that bring a new row to where the operation is given - a state
         * each guarding lifecycle deletes from, or one the command moves from - as
         * given(...) lines; "" when a new row is there already, null when none does.
         */
        private String stepsTo(String op) {
            if (!needsState(op)) return "";
            List<EntitySpec.StateMachine> machines = new ArrayList<EntitySpec.StateMachine>();
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                if (e.lifecycleProblem(m) == null) machines.add(m);
            }
            Map<String, String> bodies = new LinkedHashMap<String, String>();
            for (EntitySpec.StateMachine m : machines) {
                for (EntitySpec.Move mv : m.moves()) {
                    String c = mv.command();
                    if (bodies.containsKey(c) || !DddStateRules.writesMove(e, c)) continue;
                    String b = commandBody(c);
                    if (b != null) bodies.put(c, b);
                }
            }
            Graph graph = new Graph(machines, bodies.keySet());
            if (graph.start == null) return null;
            for (Map.Entry<String, List<String>> en : graph.paths.entrySet()) {
                String[] tuple = graph.tupleOf(en.getKey());
                boolean there = true;
                for (int i = 0; i < machines.size(); i++) {
                    EntitySpec.StateMachine m = machines.get(i);
                    if ("delete".equals(op)) {
                        if (m.deletable() != null
                                && (tuple[i] == null || !m.deletable().contains(tuple[i]))) there = false;
                    }
                }
                if (!"delete".equals(op) && graph.refusal(op, tuple) != null) there = false;
                if (!there) continue;
                StringBuilder lines = new StringBuilder();
                List<String> at = en.getValue();
                for (int i = 1; i < at.size(); i++) {
                    String c = at.get(i).substring(0, at.get(i).indexOf('@'));
                    if (lines.length() > 0) lines.append('\n');
                    lines.append(lang.stmt("given("
                            + sys("command(" + constant(e) + ", id, " + lang.string(DddCommandRules.kebab(c)) + ", "
                                    + bodies.get(c) + ")")
                            + ")"));
                }
                return lines.toString();
            }
            return null;
        }

        /**
         * One test: the caller signed in, the row made - theirs, another's, or one the
         * administrator made - the steps to the state the operation is given in, and the
         * request: let in (refusal null) or refused with that status and code.
         */
        private void caseOf(
                String op,
                String via,
                String said,
                Who w,
                boolean mine,
                boolean anothers,
                String refusal,
                String steps,
                String body) {
            boolean search = "search".equals(op);
            boolean create = "create".equals(op);
            boolean export = EXPORT_VIA.equals(via);
            boolean batch = BATCH_VIA.equals(via);
            String path = constant(e);
            String key = e.servedKey().size() == 1 ? json(e.servedKey().get(0)) : null;
            boolean hidden = search && anothers && refusal == null;
            String on = create || search ? "" : mine ? " on a row of theirs" : anothers ? " on another's row" : "";
            // The name a case is given: the operation, the export's own, or the batch's (batchUpdate, batchDelete).
            String named =
                    export ? "export" : batch ? "batch" + Character.toUpperCase(op.charAt(0)) + op.substring(1) : op;
            String display;
            String method;
            if (hidden) {
                display = said + ": " + w.label
                        + (export ? " does not export another's row" : " does not find another's row");
                method = named + "HidesAnothersRowFrom" + w.method;
            } else if (refusal == null) {
                String found = export ? " exports " : " finds ";
                display = said + ": " + w.label
                        + (search ? (mine ? found + "a row of theirs" : found + "the row") : " is let in" + on);
                method = named + "LetsIn" + w.method + (mine ? "OnTheirRow" : "");
            } else {
                display =
                        said + ": " + w.label + " is refused" + on + " (" + refusal + " " + Policy.code(refusal) + ")";
                method = named + "Refuses" + w.method + (mine ? "OnTheirRow" : anothers ? "OnAnothersRow" : "");
            }
            if (search && refusal == null && searchKey() == null) {
                // Not narrowed to the test's row, a search could leave it out by its page alone.
                accessSkip(e.getName() + " " + said + ": its search takes no " + key + ", so no "
                        + (export ? "export" : "search") + " is narrowed to the test's row");
                return;
            }
            List<String> lines = new ArrayList<String>();
            String caller = w.visitor ? "null" : "caller";
            String id = null;
            if (!create) {
                if (anothers) {
                    Who someone = callers.plain();
                    if (someone == null) {
                        accessSkip(e.getName() + " " + said + ": no caller of another role can be signed in to own"
                                + " the row");
                        return;
                    }
                    lines.add(lang.caller("owner", "signIn(" + roleArg(someone) + ")"));
                    if (!row(lines, "owner", someone, e.getName() + " " + said)) return;
                } else if (mine) {
                    lines.add(lang.caller("caller", "signIn(" + roleArg(w) + ")"));
                    if (!row(lines, "caller", w, e.getName() + " " + said)) return;
                } else {
                    if (!row(lines, null, null, e.getName() + " " + said)) return;
                }
                id = "id";
                if (refusal == null && steps != null && !steps.isEmpty()) {
                    for (String step : steps.split("\n", -1)) lines.add(step);
                }
            }
            if (!w.visitor && !mine) lines.add(lang.caller("caller", "signIn(" + roleArg(w) + ")"));
            String request;
            if (export) {
                // The search's body narrowed to the row, as the search case sends it; the file's first column is the
                // key.
                String narrowed = searchKey() == null || id == null ? "" : "\"search\", " + searchBody(id) + ", ";
                lines.add(lang.map(
                        "export",
                        "obj(" + narrowed + "\"columns\", list(" + lang.string(key) + "), \"headers\", list("
                                + lang.string(key) + "))"));
            }
            switch (create ? "create" : export ? "export" : search ? "search" : op) {
                case "create":
                    request = "creating(" + path + ", " + newRow() + ")";
                    break;
                case "search":
                    request = "searching(" + path + ", " + searchBody(id) + ")";
                    break;
                case "export":
                    request = "exporting(" + path + ", export)";
                    break;
                case "read":
                    request = "reading(" + path + ", id)";
                    break;
                case "update":
                    // A refused update sends a new value: let through by mistake, it would change what is read back.
                    // Not where the project makes the rows: update() validates what it is sent before it checks
                    // access, and the model's row may be one its application refuses (400, not 401, 403 or 404).
                    // Built as the application itself where no administrator signs in, as the rows are (sys).
                    String row = refusal != null && modelRow && !projectRow
                            ? "withValue(" + sys(newRow()) + ", " + lang.string(key) + ", id)"
                            : "obj(" + lang.string(key) + ", id)";
                    // The batch takes the rows as a list.
                    request = batch
                            ? "batchUpdating(" + path + ", list(" + row + "))"
                            : "updating(" + path + ", " + row + ")";
                    break;
                case "delete":
                    // The batch takes the keys of the rows as a list of key objects.
                    request = batch
                            ? "batchDeleting(" + path + ", list(obj(" + lang.string(key) + ", id)))"
                            : "deleting(" + path + ", id)";
                    break;
                default:
                    request = "commanding(" + path + ", id, " + lang.string(DddCommandRules.kebab(op)) + ", " + body
                            + ")";
            }
            String sent = "sentBy(" + caller + ", " + request + ")";
            List<String> readBack = new ArrayList<String>();
            if (refusal != null) {
                // A refused write of a row that is there: the row is read before and after, and is as it was.
                String reads = create || search || "read".equals(op) ? null : readBackRequest(path);
                if (reads != null) {
                    // A search that does not hold the row reads back nothing: two empty pages are the same.
                    if (reads.startsWith("searching("))
                        readBack.add(lang.stmt("assertFinds(asSystem(" + reads + "), " + lang.string(key) + ", id)"));
                    readBack.add(lang.text("before", "readAsTheSystem(" + reads + ")"));
                    lines.addAll(readBack);
                }
                lines.add(lang.stmt(
                        "assertDenied(" + sent + ", " + refusal + ", " + lang.string(Policy.code(refusal)) + ")"));
                if (reads != null) {
                    String again = lang.stmt("assertUnchanged(before, " + reads + ")");
                    readBack.add(again);
                    lines.add(again);
                }
            } else if (export) {
                lines.add(lang.stmt((anothers ? "assertNotExported(" : "assertExported(") + sent + ", id)"));
            } else if (search) {
                lines.add(lang.stmt(
                        (anothers ? "assertMisses(" : "assertFinds(") + sent + ", " + lang.string(key) + ", id)"));
            } else {
                lines.add(lang.stmt("assertAllowed(" + sent + ")"));
            }
            // Named only once it is written: a case left out takes no name a later one would then not get.
            Test t = new Test(method(method), display);
            t.access = true;
            // The export's cases need what the tests of the export bring, the batch's the requests of their own.
            t.export = export;
            t.exportAccess = export;
            t.batch = batch;
            t.lines.addAll(lines);
            t.readBack.addAll(readBack);
            if (!readBack.isEmpty()) readBackTests++;
            if (export) exportAccessTests++;
            if (batch) batchTests++;
            tests.add(t);
        }

        /**
         * Whether the controller serves the endpoint: neither @expose(methods) nor @restExclude leaves it out, nor a
         * method it calls - the controller drops a method with those it calls (SourceCode.withCallers), so update
         * takes PUT /batch and deleteById takes POST /delete along.
         */
        private boolean served(String endpoint) {
            Set<String> gone = new LinkedHashSet<String>(ControllerBaseRules.exposeOmitted(e));
            gone.addAll(ControllerBaseRules.restExcluded(e, true));
            return !SourceCode.withCallers(gone).contains(endpoint);
        }

        /** What leaves the read or the search out, as a skip says it: @expose(methods) where it does, else @restExclude. */
        private String leftOutBy(String endpoint) {
            return ControllerBaseRules.exposeOmitted(e).contains(endpoint) ? "@expose methods" : "@restExclude";
        }

        /**
         * The request that reads the row of key id back, as the application itself: the API's read, else the
         * search narrowed to the key where it takes it; null, and said, where the API serves neither.
         */
        private String readBackRequest(String path) {
            if (served("read")) return "reading(" + path + ", id)";
            if (served("search") && searchKey() != null) return "searching(" + path + ", " + searchBody("id") + ")";
            accessSkip(e.getName() + " @access: a refused write is not read back - its API serves no read, and no"
                    + " search by its key");
            return null;
        }

        /** Whether a row of this caller's can be made: as ownership says, the owner making it where the server sets @owner. */
        private boolean canOwn(Who w) {
            if (ownership == null || w.visitor) return false;
            return !"claimed".equals(ownership) || outcome("create", w, false) == null;
        }

        /** signIn's argument for the caller: the role as the principal's field takes it, or null. */
        private String roleArg(Who w) {
            return w.json == null ? "null" : lang.string(w.json);
        }

        /**
         * A row a case needs, made as signIn() makes rows - the administrator - or,
         * where no administrator signs in (the principal has no role to be one by), as
         * the application itself: asTheSystem(...), which passes every check and keeps
         * the owner a request names.
         */
        private String sys(String expression) {
            if (!systemRows) return expression;
            return lang.kotlin ? "asTheSystem { " + expression + " }" : "asTheSystem(() -> " + expression + ")";
        }

        /**
         * The line that makes the row a test checks, its key in id: of the caller named
         * (as ownership says), or - for none - one the administrator makes. False, with
         * why counted, when it cannot be made.
         */
        private boolean row(List<String> lines, String ownerVar, Who ownerWho, String where) {
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            if (ownerVar == null) {
                String stored = storedRow();
                if (stored == null) {
                    accessSkip(noRow);
                    return false;
                }
                // The project's row is made as the application itself already.
                lines.add(lang.val("id", projectRow ? stored : sys(stored)));
                return true;
            }
            if ("self".equals(ownership)) {
                lines.add(lang.val("id", ownerVar + ".id"));
                return true;
            }
            if (!postsNew) {
                accessSkip(where + ": a row of " + ownerWho.label + "'s own is made by a create of the model's row - "
                        + noCreate);
                return false;
            }
            if ("sent".equals(ownership)) {
                lines.add(lang.val(
                        "id",
                        sys("createdId(" + path + ", withValue(" + newRow() + ", " + lang.string(json(ownerDto)) + ", "
                                + ownerVar + ".id), " + key + ")")));
                return true;
            }
            if ("claimed".equals(ownership) && outcome("create", ownerWho, false) == null) {
                // The rows it needs first made as the rows of every case are; the row itself by its owner.
                lines.add(lang.val(
                        "id", "createdIdBy(" + ownerVar + ", " + path + ", " + sys(newRow()) + ", " + key + ")"));
                return true;
            }
            accessSkip(where + ": " + ownerWho.label + " cannot be made the owner of a row - the server sets @owner,"
                    + " and create=" + level("create").text() + " does not let them make one");
            return false;
        }

        /** The search's field of the key, as the request names it; null when the search takes none. */
        private String searchKey() {
            if (e.servedKey().size() != 1) return null;
            EntitySpec srch = searchDto(e);
            FieldSpec f = srch == null ? null : field(srch, e.servedKey().get(0).name());
            return f == null || f.isList() ? null : json(f);
        }

        /** A search narrowed to the row of key id, where the search takes the key; any row otherwise. */
        private String searchBody(String id) {
            String k = searchKey();
            return k == null || id == null ? "obj()" : "obj(" + lang.string(k) + ", " + id + ")";
        }

        // ---- @Mask and @encrypt

        /** How many of the tests are of @Mask and @encrypt: the support class then has what they call. */
        int privacyTests;

        /** Some of them read a value as the database holds it (stored). */
        boolean storedTests;

        /** Some of them decrypt what the database holds (decrypted, assertEncrypted). */
        boolean decryptedTests;

        /**
         * The tests of what the runtime's @Mask and @encrypt promise, of each field of the DTO that has
         * them: the read and the search show what the field's MaskType makes of the value sent; an update
         * that sends the masked text back keeps the stored value (issue 270), one with a new value replaces
         * it; the column holds no plain value, and the API the value; an equality search (@search(eq))
         * finds the row by its value and not by another. What cannot be tested is counted, with why.
         */
        void privacy() {
            Map<String, MaskedFields.Masked> maskOf = new HashMap<String, MaskedFields.Masked>();
            for (MaskedFields.Masked m : MaskedFields.of(e)) maskOf.put(m.field(), m);
            for (FieldSpec f : dto.ownFields()) {
                FieldSpec declared = field(e, f.name());
                MaskedFields.Masked maskType = maskOf.get(f.name());
                boolean encrypted = declared != null && declared.hasDsl(EncryptRules.ENCRYPT) && f.isStringType();
                if (maskType == null && !encrypted) continue;
                String where = e.getName() + "." + f.name() + (maskType != null ? " @Mask" : " @encrypt");
                if (e.servedKey().size() != 1) {
                    privacySkip(e.getName() + " @Mask, @encrypt: a composite key - no row is read back by its key");
                    return;
                }
                if (f.name().equals(e.servedKey().get(0).name())) {
                    privacySkip(where + ": it is the key, which a test reads its row back by");
                    continue;
                }
                if (!writable(e, f) || f.hasDslAny("writeonly")) {
                    privacySkip(where + ": a request does not write it, so no value of the test's is sent");
                    continue;
                }
                if (!postsNew) {
                    privacySkip(where + ": checked on a row a create makes with the value - " + noCreate);
                    continue;
                }
                Sample value = privateValue(f, declared, maskType);
                if (value == null) {
                    privacySkip(where + ": no value of " + f.typeName() + " the generator builds fits it"
                            + (maskType != null ? " and shows " + maskLabel(maskType) : ""));
                    continue;
                }
                if (maskType != null) {
                    shownMasked(f, maskType, value);
                    sentBackMasked(f, declared, maskType, value, encrypted);
                }
                if (encrypted) {
                    storedEncrypted(f, declared, maskType, value);
                    foundByValue(f, value);
                }
            }
        }

        /** The value a test of @Mask or @encrypt sends: an expression, and whether each evaluation is another. */
        final class Sample {
            final String expression;
            final boolean varies;

            Sample(String expression, boolean varies) {
                this.expression = expression;
                this.varies = varies;
            }
        }

        /**
         * A value the field takes, of the shape its mask changes - a phone of three groups for PHONE, an
         * address with a local part of three or more for EMAIL, enough digits for CARD, RRN and PLATE, three
         * letters or more for NAME - unique for each row; its @pattern's where it has one. Null when none
         * fits the field's length.
         */
        private Sample privateValue(FieldSpec f, FieldSpec declared, MaskedFields.Masked maskType) {
            if (regex(f) != null) {
                String v = text(f, false);
                return v == null ? null : new Sample(v, v.startsWith("vary("));
            }
            int max = f.validationMaxLength();
            if (max < 0) max = f.rawLength() > 0 ? f.rawLength() : 0;
            int min = Math.max(0, f.minLength());
            String type = maskType == null ? null : maskType.shape();
            if (f.hasDsl("email")) {
                // Its validation refuses any other value, whatever the mask.
                int n = fit(max, min, 24, "EMAIL".equals(type) ? 8 : 6);
                return n < 0 ? null : new Sample("email(" + n + ")", true);
            }
            if ("PARTS".equals(type)) {
                // Two parts at least, so that a mask keeping the first shows the second masked.
                String separator = maskType.separator() == null ? " " : maskType.separator();
                int n = separator.isEmpty() ? -1 : fit(max, min, 12 + separator.length(), 2 + separator.length());
                if (n >= 0) {
                    int first = (n - separator.length()) / 2;
                    return new Sample(
                            "text(" + first + ") + " + lang.string(separator) + " + text("
                                    + (n - separator.length() - first) + ")",
                            true);
                }
            }
            if ("DIGITS".equals(type)) {
                int n = fit(max, min, 12, 4);
                return n < 0 ? null : new Sample("digits(" + n + ")", true);
            }
            boolean digits = declared != null && EncryptRules.digits(declared.raw());
            if (f.hasDsl("email") || "EMAIL".equals(type)) {
                int n = fit(max, min, 24, "EMAIL".equals(type) ? 8 : 6);
                return n < 0 ? null : new Sample("email(" + n + ")", true);
            }
            if ("PHONE".equals(type) && fit(max, min, 13, 13) == 13) {
                return new Sample("\"010-\" + digits(4) + \"-\" + digits(4)", true);
            }
            int[] want = "PHONE".equals(type)
                    ? new int[] {11, 8}
                    : "CARD".equals(type)
                            ? new int[] {16, 9}
                            : "RRN".equals(type) ? new int[] {13, 8} : "PLATE".equals(type) ? new int[] {8, 5} : null;
            if (want != null || (type == null && digits)) {
                int n = want == null ? fit(max, min, 11, 1) : fit(max, min, want[0], want[1]);
                return n < 0 ? null : new Sample("digits(" + n + ")", true);
            }
            int n = fit(max, min, 12, "NAME".equals(type) ? 3 : 1);
            return n < 0 ? null : new Sample("text(" + n + ")", true);
        }

        /** The length to send: what is wanted within the field's bounds; -1 when it holds fewer than least. */
        private int fit(int max, int min, int want, int least) {
            int n = max > 0 ? Math.min(max, want) : want;
            n = Math.max(n, min);
            if (max > 0 && n > max) return -1;
            return n < least ? -1 : n;
        }

        /** The two lines every test of @Mask and @encrypt starts with: the value sent, and the row made with it. */
        private void rowWith(Test t, FieldSpec f, Sample value) {
            t.lines.add(lang.text("sent", value.expression));
            t.lines.add(lang.val(
                    "id",
                    "createdId(" + constant(e) + ", withValue(" + newRow() + ", " + lang.string(json(f)) + ", sent), "
                            + lang.string(json(e.servedKey().get(0))) + ")"));
        }

        private Test privacyTest(String method, String display) {
            Test t = new Test(method(method), display);
            t.privacy = true;
            tests.add(t);
            privacyTests++;
            return t;
        }

        /** The read and the search show the field as its mask writes the value sent. */
        private void shownMasked(FieldSpec f, MaskedFields.Masked maskType, Sample value) {
            String where = e.getName() + "." + f.name() + " @Mask";
            if (!served("read")) {
                privacySkip(
                        where + ": its API takes no read (" + leftOutBy("read") + "), so no answer of a row is read");
                // The export of a field masked in lists only needs the create and the export, not the read.
                if (maskType.inListOnly()) exportedMasked(f, maskType, value);
                return;
            }
            String narrowed = null;
            boolean searched = served("search") && searchDto(e) != null;
            String result = e.searchResultDtoName();
            if (searched
                    && result != null
                    && !result.trim().isEmpty()
                    && !result.trim().equals(e.dtoClassName())) {
                // Another DTO answers the search: whether it carries the field, and masked, is its own.
                privacySkip(where + ": its search answers with " + result.trim() + ", not " + e.dtoClassName()
                        + ", so the search's answer is not checked - the read is");
                searched = false;
            }
            if (searched) {
                narrowed = narrowedTo(f);
                if (narrowed == null) {
                    privacySkip(where + ": its search takes neither "
                            + json(e.servedKey().get(0)) + " nor " + f.name()
                            + ", so no search is narrowed to the test's row - the read is checked");
                }
            }
            String name = maskLabel(maskType);
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            if (maskType.inListOnly()) {
                // scope = LIST (issue 392): one row's answer shows the value, a list masks it.
                Test t = privacyTest(
                        f.name() + "IsMaskedInListsOnly",
                        f.name() + ": masked in lists only (@Mask " + name + ", scope LIST) - the read shows the"
                                + " value sent"
                                + (narrowed != null ? ", the search what " + name + " makes of it" : ""));
                rowWith(t, f, value);
                t.lines.add(lang.text("masked", "masked(sent, " + maskFunction(maskType) + ".apply(sent))"));
                t.lines.add(lang.stmt("assertValue(read(" + path + ", id), " + lang.string(json(f)) + ", sent)"));
                if (narrowed != null) {
                    t.lines.add(lang.stmt("assertFoundMasked(search(" + path + ", " + narrowed + "), " + key + ", id, "
                            + lang.string(json(f)) + ", masked)"));
                }
                exportedMasked(f, maskType, value);
                return;
            }
            Test t = privacyTest(
                    f.name() + "IsShownMasked",
                    f.name() + ": shown masked (@Mask " + name + ") - the read"
                            + (narrowed != null ? " and the search" : "") + " show what " + name
                            + " makes of the value sent");
            rowWith(t, f, value);
            t.lines.add(lang.text("masked", "masked(sent, " + maskFunction(maskType) + ".apply(sent))"));
            t.lines.add(lang.stmt("assertMasked(read(" + path + ", id), " + lang.string(json(f)) + ", masked)"));
            if (narrowed != null) {
                t.lines.add(lang.stmt("assertFoundMasked(search(" + path + ", " + narrowed + "), " + key + ", id, "
                        + lang.string(json(f)) + ", masked)"));
            }
        }

        /** How a test names the mask: its MaskType constant, or "using" for a class of the project's. */
        private String maskLabel(MaskedFields.Masked mask) {
            return "USING".equals(mask.shape()) ? "using" : mask.shape();
        }

        /**
         * The function a test masks the value sent with, as the generated update does: the MaskType constant, or the
         * runtime's function of the DTO field's own annotation.
         */
        private String maskFunction(MaskedFields.Masked mask) {
            String dtoClass = e.pkg("dto") + "." + e.dtoClassName();
            return mask.function(lang.kotlin ? dtoClass + "::class.java" : dtoClass + ".class");
        }

        /**
         * scope = LIST: the export is a list, so the file shows the field masked (issue 392) - the row of the test
         * exported with its key and the field. Where the API has no export, nothing is written.
         */
        private void exportedMasked(FieldSpec f, MaskedFields.Masked mask, Sample value) {
            if (!ControllerBaseRules.exports(e)) return;
            String where = e.getName() + "." + f.name() + " @Mask scope LIST";
            // No POST /export: export() says so once.
            if (!exported.contains(key(modelOf.get(e), e.getName()))) return;
            String result = e.searchResultDtoName();
            if (result != null && !result.trim().isEmpty() && !result.trim().equals(e.dtoClassName())) {
                exportSkip(where + ": its search answers with " + result.trim() + ", not " + e.dtoClassName()
                        + ", so the file's columns are its own");
                return;
            }
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            String name = lang.string(json(f));
            Test t = exportTest(
                    f.name() + "IsExportedMasked",
                    f.name() + ": masked in the export (@Mask " + maskLabel(mask) + ", scope LIST) - the file shows"
                            + " what the mask makes of the value sent");
            rowWith(t, f, value);
            t.lines.add(lang.text("masked", maskFunction(mask) + ".apply(sent)"));
            t.lines.add(lang.map(
                    "export",
                    "obj(\"search\", " + searchBody("id") + ", \"columns\", list(" + key + ", " + name
                            + "), \"headers\", list(" + key + ", " + name + "))"));
            t.lines.add(lang.stmt("assertExportedMasked(exportOf(" + path + ", export), id, masked)"));
            maskedExportTests = true;
        }

        /** Some test of the export checks a field masked in lists only: the support class has its check. */
        boolean maskedExportTests;

        /** Whether the search's answer names its rows by their key: the entity's DTO, or a @searchResult one with it. */
        private boolean searchAnswersKey() {
            String result = e.searchResultDtoName();
            if (result == null || result.trim().isEmpty() || result.trim().equals(e.dtoClassName())) return true;
            ECoreModel m = modelOf.get(e);
            io.elasticore.base.model.dto.DataTransfer d = m == null || m.getDataTransferModels() == null
                    ? null
                    : m.getDataTransferModels().findByName(result.trim());
            EntitySpec answer = d == null ? null : SpecFactory.fromDto(d, m, m.getInternalDomainName());
            return answer != null && field(answer, e.servedKey().get(0).name()) != null;
        }

        /** Whether the search answers with a @searchResult DTO other than the entity's own. */
        private boolean ownSearchResult() {
            String result = e.searchResultDtoName();
            return result != null && !result.trim().isEmpty() && !result.trim().equals(e.dtoClassName());
        }

        /** A search narrowed to the test's row: by its key, else by the value sent where the search takes it as text. */
        private String narrowedTo(FieldSpec f) {
            String k = searchKey();
            if (k != null) return "obj(" + lang.string(k) + ", id)";
            String by = searchedBy(f);
            return by == null ? null : "obj(" + lang.string(by) + ", sent)";
        }

        /** The search's field of this one, where it finds an equal value (eq, like, or none named); null otherwise. */
        private String searchedBy(FieldSpec f) {
            EntitySpec srch = searchDto(e);
            FieldSpec sf = srch == null ? null : field(srch, f.name());
            FieldSpec declared = field(e, f.name());
            if (sf == null || sf.isList() || declared == null) return null;
            String condition = declared.dslValueAny("search", "s", "srch", "filter", "searchable");
            String c = condition == null ? "" : condition.trim().toLowerCase(java.util.Locale.ROOT);
            if (!c.isEmpty() && !EncryptRules.equality(c) && !"like".equals(c)) return null;
            return json(sf);
        }

        /**
         * Issue 270: the masked text sent back by an update keeps the stored value - read past the
         * application, or found by an equality search of its value - and a new value replaces it.
         */
        private void sentBackMasked(
                FieldSpec f, FieldSpec declared, MaskedFields.Masked maskType, Sample value, boolean encrypted) {
            String where = e.getName() + "." + f.name() + " @Mask sent back";
            boolean byCommands = s.commands && DddCommandRules.nothingEditable(e);
            boolean noPut = e.hasMeta("readonly")
                    || ControllerBaseRules.exposeOmitted(e).contains("update")
                    || ControllerBaseRules.restExcluded(e, true).contains("update");
            if (noPut || byCommands) {
                privacySkip(where + ": its API takes no update"
                        + (noPut
                                ? " (@expose methods, @readonly)"
                                : " - its commands change the row (@editable opens a field to PUT)"));
                return;
            }
            if (s.commands && DddBehaviorRules.sealed(e, declared)) {
                privacySkip(
                        where + ": an update does not write it - its commands change it (@editable opens it to PUT)");
                return;
            }
            if (regex(f) != null) {
                privacySkip(where + ": its @pattern may refuse the masked text (400), so none is sent");
                return;
            }
            if (!value.varies) {
                privacySkip(where + ": the generator makes one value of it only, and a new one is sent");
                return;
            }
            String stored = storedCall(f, declared);
            String by =
                    encrypted && EncryptRules.indexOf(e, f.name()) != null && searchAnswersKey() ? searchedBy(f) : null;
            if (stored == null && (by == null || !served("search"))) {
                privacySkip(where + ": " + storageProblem + ", and no search finds the row by its value");
                return;
            }
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            String name = lang.string(json(f));
            Test t = privacyTest(
                    f.name() + "SentBackMaskedKeepsTheStoredValue",
                    f.name() + ": the masked text sent back keeps the stored value, a new value replaces it");
            rowWith(t, f, value);
            t.lines.add(lang.text("masked", "masked(sent, " + maskFunction(maskType) + ".apply(sent))"));
            t.lines.add(lang.stmt("assertUpdated(put(" + path + ", obj(" + key + ", id, " + name + ", masked)))"));
            String kept = stored != null && encrypted ? decrypted(declared, stored) : stored;
            decryptedTests |= stored != null && encrypted;
            keeps(t, kept, by, "sent", null);
            t.lines.add(lang.text("other", value.expression));
            t.lines.add(lang.stmt("assertUpdated(put(" + path + ", obj(" + key + ", id, " + name + ", other)))"));
            keeps(t, kept, by, "other", "sent");
        }

        /** What a column's text holds: read by the support class, a policy's by the TextEncryptor of its name. */
        private String decrypted(FieldSpec declared, String stored) {
            String policy = EncryptRules.policy(declared.raw());
            return policy == null
                    ? "decrypted(" + stored + ")"
                    : EncryptRules.CIPHER + ".decrypt(" + lang.string(policy) + ", " + stored + ")";
        }

        /** The line that proves the row holds this value: read past the application, else found by it (and not by gone). */
        private void keeps(Test t, String stored, String by, String value, String gone) {
            if (stored != null) {
                storedTests = true;
                t.lines.add(lang.stmt("assertStored(" + stored + ", " + value + ")"));
                return;
            }
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            t.lines.add(lang.stmt(
                    "assertFound(search(" + path + ", obj(" + lang.string(by) + ", " + value + ")), " + key + ", id)"));
            if (gone != null) {
                t.lines.add(lang.stmt("assertNotFound(search(" + path + ", obj(" + lang.string(by) + ", " + gone
                        + ")), " + key + ", id)"));
            }
        }

        /** The column holds no plain value - it decrypts to the value sent - and the API answers the value. */
        private void storedEncrypted(FieldSpec f, FieldSpec declared, MaskedFields.Masked maskType, Sample value) {
            String where = e.getName() + "." + f.name() + " @encrypt";
            String stored = storedCall(f, declared);
            if (stored == null) {
                privacySkip(where + ": " + storageProblem + ", so the column is not read");
                return;
            }
            Test t = privacyTest(
                    f.name() + "IsStoredEncrypted",
                    f.name() + ": kept encrypted (@encrypt) - the column holds no plain value, the API the value");
            rowWith(t, f, value);
            t.lines.add(lang.stmt("assertEncrypted(" + stored + ", sent)"));
            t.lines.add(lang.stmt("assertStored(" + decrypted(declared, stored) + ", sent)"));
            if (maskType == null && served("read")) {
                t.lines.add(
                        lang.stmt("assertValue(read(" + constant(e) + ", id), " + lang.string(json(f)) + ", sent)"));
            }
            storedTests = true;
            decryptedTests = true;
        }

        /** An equality search (@search(eq)) by the value sent finds the row; by another value it does not. */
        private void foundByValue(FieldSpec f, Sample value) {
            if (EncryptRules.indexOf(e, f.name()) == null) return;
            String where = e.getName() + "." + f.name() + " @encrypt @search(eq)";
            String by = served("search") ? searchedBy(f) : null;
            if (by == null) {
                privacySkip(where + ": its API's search does not take " + f.name());
                return;
            }
            if (!searchAnswersKey()) {
                privacySkip(where + ": its search answers with "
                        + e.searchResultDtoName().trim() + ", which shows no "
                        + json(e.servedKey().get(0)) + " to find the row by");
                return;
            }
            if (!value.varies) {
                privacySkip(where + ": the generator makes one value of it only, and another is searched");
                return;
            }
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            Test t = privacyTest(
                    f.name() + "IsFoundByItsValue",
                    f.name()
                            + ": an equality search (@encrypt @search(eq)) finds the row by its value, not by another");
            rowWith(t, f, value);
            t.lines.add(lang.stmt(
                    "assertFound(search(" + path + ", obj(" + lang.string(by) + ", sent)), " + key + ", id)"));
            t.lines.add(lang.stmt("assertNotFound(search(" + path + ", obj(" + lang.string(by) + ", " + value.expression
                    + ")), " + key + ", id)"));
        }

        /** Why storedCall gave null, as the summary says it. */
        private String storageProblem;

        /**
         * The read of the field as the database holds it, past the application: stored(table, column, key
         * column, id) - over MongoDB the collection, the name the field is stored under, and _id. Null, and
         * storageProblem says why, where the generator does not name them.
         */
        private String storedCall(FieldSpec f, FieldSpec declared) {
            storageProblem = null;
            boolean own = false;
            // A plain @abstract parent's fields are columns of the entity's own table.
            for (FieldSpec x : e.rowFields()) own |= x.name().equals(f.name());
            if (declared == null || !own) {
                storageProblem = "it is inherited, and the generator does not name the table it is kept in";
                return null;
            }
            if (!s.mongo && e.hasMeta("rollup")) {
                storageProblem = "a @rollup entity is kept in its parent's table, which the generator does not name";
                return null;
            }
            String table;
            String column;
            String keyColumn;
            if (s.mongo) {
                if (!MongoDocs.ownCollection(e.getName())) {
                    storageProblem = "its documents are kept inside another's, and the generator does not name them";
                    return null;
                }
                table = MongoDocs.collection(e);
                String named = MongoDocs.explicitName(declared);
                column = named != null ? named : declared.name();
                keyColumn = "_id";
            } else {
                // As Spring's naming writes them - a named table or column too - with the schema: MyBatisSql's names.
                table = MyBatisSql.table(e);
                column = MyBatisSql.column(declared);
                keyColumn = MyBatisSql.column(e.servedKey().get(0));
            }
            java.util.regex.Pattern plainName = java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_$.]*");
            for (String n : new String[] {table, column, keyColumn}) {
                if (n == null || !plainName.matcher(n).matches()) {
                    storageProblem = "the generator does not name the "
                            + (s.mongo ? "collection and field" : "table and" + " column") + " it is kept in plainly ("
                            + n + ")";
                    return null;
                }
            }
            return "stored(" + lang.string(table) + ", " + lang.string(column) + ", " + lang.string(keyColumn)
                    + ", id)";
        }

        // ---- the export

        /** How many of the tests are of the export: the support class then has what they call. */
        int exportTests;

        /**
         * The tests of POST .../export (issue 271), where @expose(methods) lists it: the file holds the rows
         * the search answers with the same body, in its order - sorted by the key, which every response
         * shows and a search may sort by (issue 304) - and as many rows as elasticore.export.max-rows lets
         * are written, one more is refused (400 export.too-many-rows) before anything is written. The rows
         * are the test's own: two of them, narrowed to by a text the search finds them by, where it takes
         * one; else every row the caller may see, the search's first page compared. What cannot be tested
         * is counted, with why.
         */
        void export() {
            if (!ControllerBaseRules.exports(e)) return;
            String name = e.getName() + " export";
            if (!exported.contains(key(modelOf.get(e), e.getName()))) {
                exportSkip(name + ": its controller has no POST /export - a rule set leaves it out, or the controller"
                        + " is yours without it");
                return;
            }
            if (e.servedKey().size() != 1) {
                exportSkip(name + ": a composite key - the rows of the file are not told apart by one key");
                return;
            }
            if (!postsNew) {
                exportSkip(name + ": its rows are made by a create - " + noCreate);
                return;
            }
            if (!searchAnswersKey()) {
                exportSkip(name + ": its search answers with "
                        + e.searchResultDtoName().trim() + ", which shows no "
                        + json(e.servedKey().get(0)) + " to tell the rows of the file by");
                return;
            }
            FieldSpec pk = e.servedKey().get(0);
            String path = constant(e);
            String key = lang.string(json(pk));
            String[] narrowed = narrowing();
            String sort = pk.name() + "-";
            EntitySpec srch = served("search") ? searchDto(e) : null;
            boolean searched = srch != null;
            List<String> sortable = searched ? srch.sortableProperties() : null;
            if (!searched) {
                exportSkip(name + ": its API takes no search (" + leftOutBy("search")
                        + "), so the file is not compared with one");
            } else if (sortable != null && !sortable.contains(pk.name())) {
                exportSkip(name + ": its search may not sort by " + pk.name() + ", so the order is not compared");
                searched = false;
            }
            if (searched) {
                Test t = exportTest(
                        "exportHoldsTheSearchsRowsInItsOrder",
                        "export: the rows the search answers with the same body, in its order (sortCode " + sort + ")");
                rows(t, narrowed);
                t.lines.add(lang.map(
                        "search",
                        narrowed == null
                                ? "obj(\"sortCode\", " + lang.string(sort) + ")"
                                : "obj(" + lang.string(narrowed[1]) + ", shared, \"sortCode\", " + lang.string(sort)
                                        + ")"));
                t.lines.add(lang.map(
                        "export",
                        "obj(\"search\", search, \"columns\", list(" + key + "), \"headers\", list(" + key + "))"));
                t.lines.add(lang.stmt("assertSameRows(" + path + ", search, export, " + key + ", first, second)"));
            }
            Test t = exportTest(
                    "exportAboveMaxRowsIsRefusedBeforeAnythingIsWritten",
                    "export: as many rows as elasticore.export.max-rows are written, one more is refused (400"
                            + " export.too-many-rows) before anything is written");
            rows(t, narrowed);
            t.lines.add(lang.map(
                    "export",
                    (narrowed == null ? "obj(" : "obj(\"search\", obj(" + lang.string(narrowed[1]) + ", shared), ")
                            + "\"columns\", list(" + key + "), \"headers\", list(" + key + "))"));
            t.lines.add(lang.typed("long", "rows", "exportedRows(exportOf(" + path + ", export), first, second)"));
            t.lines.add(lang.stmt("assertWritten(" + path + ", export, rows)"));
            t.lines.add(lang.stmt("assertTooManyRows(" + path + ", export, rows - 1)"));
        }

        private Test exportTest(String method, String display) {
            Test t = new Test(method(method), display);
            t.export = true;
            tests.add(t);
            exportTests++;
            return t;
        }

        /**
         * The two rows of the test: with the text the search is narrowed to, where it takes one; else as
         * the model makes them, among every row the caller may see.
         */
        private void rows(Test t, String[] narrowed) {
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            if (narrowed == null) {
                t.lines.add(
                        "// No search narrows the export to the test's rows: every row the caller may see is in it.");
                t.lines.add(lang.object("first", "createdId(" + path + ", " + newRow() + ", " + key + ")"));
                t.lines.add(lang.object("second", "createdId(" + path + ", " + newRow() + ", " + key + ")"));
                return;
            }
            t.lines.add(lang.text("shared", narrowed[2]));
            for (String row : new String[] {"first", "second"}) {
                t.lines.add(lang.object(
                        row,
                        "createdId(" + path + ", withValue(" + newRow() + ", " + lang.string(narrowed[0])
                                + ", shared), " + key + ")"));
            }
        }

        /**
         * A text field the two rows of a test of the export share, and the search finds them by: the
         * request's name of it, the search's, and the value - unique text of six characters or more, which
         * no other row holds. Null where the search takes none: a field without a @pattern, @email,
         * a @unique, a @Mask or an @encrypt, which the search finds an equal value of (eq, like, or none
         * named).
         */
        private String[] narrowing() {
            if (ControllerBaseRules.exposeOmitted(e).contains("search")) return null;
            Set<String> masked = new java.util.HashSet<String>();
            for (MaskedFields.Masked m : MaskedFields.of(e)) masked.add(m.field());
            FieldSpec pk = e.servedKey().get(0);
            for (FieldSpec f : dto.ownFields()) {
                FieldSpec declared = field(e, f.name());
                if (declared == null
                        || !f.isStringType()
                        || f.isList()
                        || f.name().equals(pk.name())) continue;
                if (!writable(e, f)
                        || f.hasDslAny("writeonly", "email", "pattern")
                        || masked.contains(f.name())
                        || declared.hasDsl(EncryptRules.ENCRYPT)
                        || unique(e, f)
                        || io.elasticore.base.model.pub.rules.base.WriteGuardRules.serverSet(f)) continue;
                String by = searchedBy(f);
                if (by == null) continue;
                int max = f.validationMaxLength();
                if (max < 0) max = f.rawLength() > 0 ? f.rawLength() : 0;
                int n = fit(max, Math.max(0, f.minLength()), 12, 6);
                if (n < 0) continue;
                return new String[] {json(f), by, "text(" + n + ")"};
            }
            return null;
        }

        // ---- what no answer shows

        /** How many of the tests check what no answer shows: the support class then has assertShowsNone. */
        int answerTests;

        /** Some of them read, search or update the row: the support class then has read, search and put. */
        boolean answerReads;

        /** How many of them are the sign-in's: the support class then has signInAnswer. */
        int signInAnswerTests;

        /** How many of them export the row: the support class then has the export's members. */
        int answerExportTests;

        /**
         * The tests of what no answer shows - @password, @writeonly and @nooutput, one promise: a row made with a
         * value of each field of hidden(), and no answer of it shows the field - by name, and by value where it is
         * text the test makes unique - the create's, the read's, the search's, a command's and the update's, each
         * where the API serves it and the default caller may have it (not none); where the controller writes
         * POST .../export, no column of the file is one, and asking for one is refused. What cannot be tested is
         * counted, with why.
         */
        void answers() {
            List<Hidden> hidden = hidden();
            if (hidden.isEmpty()) return;
            if (e.servedKey().size() != 1) {
                Set<String> marks = new LinkedHashSet<String>();
                for (Hidden h : hidden) marks.add(h.marks);
                answerSkip(e.getName() + " " + String.join(", ", marks)
                        + ": a composite key - no row is read back by its key");
                return;
            }
            if (!postsNew && !byPut) {
                String update =
                        !updates() ? ", and no update" : noneOnly("update") ? ", and no update (update=none)" : "";
                for (Hidden h : hidden) {
                    answerSkip(e.getName() + "." + h.field + " " + h.marks + ": not checked in any answer - " + noCreate
                            + update + ", so no row is made with the value");
                }
                return;
            }
            answersShowNone(hidden);
            for (Hidden h : hidden) {
                if (h.unsent != null)
                    answerSkip(e.getName() + "." + h.field + " " + h.marks + ": no value is sent - " + h.unsent
                            + " - so the answers are checked for its name only");
            }
            boolean exported = exportServed() && !noneOnly("read");
            if (!ownSearchResult()) {
                if (exported) fileShowsNone(hidden);
                return;
            }
            boolean searched = served("search") && !noneOnly("read");
            if (!searched && !exported) return;
            String what = searched && exported
                    ? "neither the search's answer nor the export's file is"
                    : searched ? "the search's answer is not" : "the export's file is not";
            answerSkip(e.getName() + ": its search answers with "
                    + e.searchResultDtoName().trim() + ", a DTO of its own, so " + what
                    + " checked here for its hidden fields");
        }

        /**
         * The fields no answer shows, in the DTO's order: each @password, @writeonly and @nooutput field - a
         * relation's key too - each @ref that reads a @password (which the DTO the generator writes leaves out,
         * access-dto-ref-password), and each such part of a value the DTO carries (layered JPA leaves a value
         * without @dto out).
         */
        private List<Hidden> hidden() {
            List<Hidden> out = new ArrayList<Hidden>();
            for (FieldSpec f : dto.ownFields()) {
                if (removedKey(dto, f)) continue;
                if (ServiceAccessRules.refsAPassword(dto, f)) {
                    out.add(new Hidden(f.name(), json(f), null, "@ref to a @password", null, false, null));
                    continue;
                }
                String marks = writeOnly(f);
                if (marks != null) out.add(hiddenField(f, marks));
                else parts(out, f);
            }
            return out;
        }

        /**
         * What keeps the field out of every answer, as the tests say it: "@password", "@writeonly"; null for nothing.
         * A word is named by its first spelling, @writeonly for @nooutput too: either spelling generates the same.
         */
        private String writeOnly(FieldSpec f) {
            List<String> marks = new ArrayList<String>();
            if (f.hasDsl("password")) marks.add("@password");
            if (f.hasDslAny("writeonly", "nooutput")) marks.add("@writeonly");
            return marks.isEmpty() ? null : String.join(" ", marks);
        }

        /** The field, sent with a value where a request may write it, its value looked for where it is unique text. */
        private Hidden hiddenField(FieldSpec f, String marks) {
            String column = f.hasDslAny("readonly", "noinput") ? "@readonly " + marks : null;
            if (reference(f) != null) {
                String[] why = {null};
                String key = relationKey(f, why);
                Hidden h = new Hidden(f.name(), json(f), null, marks, key, false, column);
                if (key == null) h.unsent = why[0];
                return h;
            }
            String[] why = {null};
            String sent = writable(e, f) || column != null ? hiddenValue(e, dto, f, promises, why) : null;
            Hidden h = new Hidden(
                    f.name(), json(f), null, marks, sent, !f.isList() && uniqueText(sent) && regex(f) == null, column);
            if (sent == null) h.unsent = why[0];
            return h;
        }

        /**
         * A value of a field or part no answer shows, as an expression the generated DTO takes: an enumeration's
         * constant as its JSON writes it, whichever domain declares it; a list of values (below); a value object
         * part by part; anything else as the row builder makes it. Null where none is made, with why in why[0].
         */
        private String hiddenValue(
                EntitySpec target, EntitySpec targetDto, FieldSpec f, List<Promise> rules, String[] why) {
            if (f.isList()) return valueList(target, f, rules, why);
            String type = simple(f.typeName());
            EntitySpec codes = enumOwner(target, type);
            if (codes != null && unique(target, f)) {
                // As the row builder: too few constants to make one per row.
                why[0] = f.name() + " is unique, and the generator makes no value of " + type + " for each row";
                return null;
            }
            if (codes != null && codes.enumSpec(type).constants().isEmpty()) {
                why[0] = type + " has no constant";
                return null;
            }
            if (codes != null) return firstConstant(codes, type);
            EntitySpec value = type != null && (targetDto.isEmbeddableType(type) || target.isEmbeddableType(type))
                    ? entity(target, type)
                    : null;
            if (value != null) {
                List<String[]> parts = new ArrayList<String[]>();
                for (FieldSpec part : value.allFields()) {
                    if (!sent(part) || !writable(value, part)) continue;
                    String v = hiddenValue(value, value, part, java.util.Collections.<Promise>emptyList(), why);
                    if (v == null) {
                        why[0] = "its value takes " + part.name() + " - " + why[0];
                        return null;
                    }
                    parts.add(new String[] {json(part), v});
                }
                return obj(parts);
            }
            if (holdsJson(f)) {
                why[0] = "its column holds JSON, which the test makes none of";
                return null;
            }
            Builder into = new Builder(e);
            String v = value(target, targetDto, f, rules, new ArrayDeque<String>(), into);
            if (v == null)
                why[0] = into.problem != null ? into.problem : "the test makes no value of " + type + " for it";
            return v;
        }

        /**
         * A list of values no answer shows, as an expression: as many members as its least size asks for ({@code @size},
         * {@code @length}, {@code @minsize}, a promise), one at least, and no more than its most - text and numbers each
         * their own value, an enumeration's constants in turn, again from the first where the list is the longer. Null for a list of rows or of other values, or where its bounds
         * take no such list, with why.
         */
        private String valueList(EntitySpec target, FieldSpec f, List<Promise> rules, String[] why) {
            String type = simple(f.coreItemType());
            EntitySpec codes = enumOwner(target, type);
            boolean text = "String".equals(type);
            boolean number = NUMBERS.contains(type);
            if (codes == null && !text && !number) {
                EntitySpec rows = entity(target, type);
                if (rows == null && type != null && type.endsWith("DTO"))
                    rows = entity(target, type.substring(0, type.length() - 3));
                why[0] = rows != null && !rows.hasMeta("embeddable")
                        ? "a list of rows"
                        : "the test makes no member of " + type;
                return null;
            }
            int least = Math.max(1, Math.max(members(f, rules), f.minLength()));
            int most = f.validationMaxLength() >= 0 ? f.validationMaxLength() : Integer.MAX_VALUE;
            BigDecimal maxsize = number(f.dslValueAny("maxsize"));
            if (maxsize != null) most = Math.min(most, maxsize.intValue());
            for (Promise p : rules) {
                if (!f.name().equals(p.field) || !p.size || p.bound == null) continue;
                if ("<".equals(p.operator)) most = Math.min(most, p.bound.intValue() - 1);
                if ("<=".equals(p.operator) || "==".equals(p.operator)) most = Math.min(most, p.bound.intValue());
            }
            if (least > most) {
                why[0] = "its size bounds, " + least + " to " + most + ", take no list";
                return null;
            }
            int constants = codes == null ? 0 : codes.enumSpec(type).constants().size();
            if (codes != null && constants == 0) {
                why[0] = type + " has no constant";
                return null;
            }
            // A member of text is no longer than the column's length, which the list's most size is too (JPA).
            int width = f.maxLength() > 0 ? Math.min(12, f.maxLength()) : 12;
            List<String> members = new ArrayList<String>();
            for (int i = 0; i < least; i++) {
                members.add(
                        text
                                ? "text(" + width + ")"
                                : number
                                        ? "num(" + lang.string(String.valueOf(i + 1)) + ")"
                                        : constantAt(codes, type, i % constants));
            }
            return "list(" + String.join(", ", members) + ")";
        }

        /**
         * Whether the field's column holds JSON: its {@code @jdbctype}, or else its {@code @columndef}, as the JPA rules
         * read them. MyBatis and MongoDB read neither: the field holds what its type does.
         */
        private boolean holdsJson(FieldSpec f) {
            if (s.mongo || s.mybatis) return false;
            String jdbc = f.dslValue("jdbctype");
            if (jdbc != null && !jdbc.isEmpty()) return "JSON".equalsIgnoreCase(jdbc.trim());
            String def = f.dslValue("columndef");
            String key = def == null ? "" : def.trim().toLowerCase(java.util.Locale.ROOT);
            return "json".equals(key) || "jsonb".equals(key);
        }

        /** The JSON value of the enumeration's constant at that place, as an expression. */
        private String constantAt(EntitySpec owner, String type, int at) {
            String v = enumValue(
                    owner, type, owner.enumSpec(type).constants().get(at).name());
            return codeIsNoText(owner, type) ? EnumValues.bare(v) : lang.string(v);
        }

        /**
         * Where the enumeration is known with its constants' codes: the domain of the entity or value the field is of,
         * where it declares one of that name - a part of another domain's value is of that domain's type, as the row
         * builder's; else the entity's DTO, which knows the other domains' too, or the entity; null for none.
         */
        private EntitySpec enumOwner(EntitySpec target, String type) {
            if (type == null) return null;
            EntitySpec home = new EntitySpec(type);
            SpecFactory.registerEnums(home, modelOf.get(target), true);
            if (home.enumSpec(type) != null) return home;
            return dto.enumSpec(type) != null ? dto : e.enumSpec(type) != null ? e : null;
        }

        /** Whether the value is text the support class makes unique and long enough to be no other's: text(8) on. */
        private boolean uniqueText(String sent) {
            if (sent == null) return false;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:text|email)\\((\\d+)\\)")
                    .matcher(sent);
            return m.matches() && Integer.parseInt(m.group(1)) >= 8;
        }

        /**
         * The key of a row the test makes for a relation's key property to point at, as fields() makes one; null for
         * none, with why: a property of the row that is not its key shows it, and only the key sets the relation; a
         * part of a value points at no row.
         */
        private String relationKey(FieldSpec f, String[] why) {
            String ref = reference(f);
            int dot = ref.indexOf('.');
            FieldSpec held = dot <= 0 ? null : field(e, ref.substring(0, dot));
            why[0] = "no row is made for it to point at";
            if (held == null || held.isList()) return null;
            EntitySpec other = entity(e, simple(held.typeName()));
            String keyName = ref.substring(dot + 1);
            if (other != null && other.hasMeta("embeddable")) {
                why[0] = "it shows the " + held.name() + "'s " + keyName
                        + ", a part of a value, and the test sends a @ref only where it is a relation's key";
                return null;
            }
            if (other == null || !other.served()) return null;
            if (!keyName.isEmpty() && !keyName.equals(other.servedKey().get(0).name())) {
                why[0] = "it shows the " + held.name() + "'s " + keyName + ", and only the key sets the relation";
                return null;
            }
            Builder needs = builder(other, new ArrayDeque<String>());
            if (needs.problem != null) return null;
            guarded |= ServiceAccessRules.guarded(other);
            return needs.id(other.servedKey().get(0).name());
        }

        /**
         * The parts no answer shows of a value the DTO carries (a value object, or its DTO), each at its path in the
         * value; the value is sent whole, with what it requires and a value of each such part a request writes.
         */
        private void parts(List<Hidden> out, FieldSpec f) {
            String type = simple(f.typeName());
            if (type == null || f.isList()) return;
            EntitySpec value = dto.isEmbeddableType(type) || e.isEmbeddableType(type) ? entity(e, type) : null;
            if (value == null && type.endsWith("DTO")) value = entity(e, type.substring(0, type.length() - 3));
            if (value == null || !value.hasMeta("embeddable")) return;
            List<String[]> sent = new ArrayList<String[]>();
            List<Hidden> found = new ArrayList<Hidden>();
            String missing = null;
            for (FieldSpec part : value.allFields()) {
                String marks = writeOnly(part);
                boolean required = sent(part);
                boolean written = writable(value, part) && (marks != null || required);
                String[] why = {null};
                String v = written
                        ? hiddenValue(value, value, part, java.util.Collections.<Promise>emptyList(), why)
                        : null;
                if (v != null) sent.add(new String[] {json(part), v});
                // A part the value cannot go without, hidden or not: with none made of it, the value is not sent.
                if (written && v == null && required && missing == null)
                    missing = "its value takes " + part.name() + " - " + why[0];
                if (marks != null) {
                    Hidden h = new Hidden(f.name() + "." + part.name(), json(f), json(part), marks, null, false, null);
                    if (written && v == null) h.unsent = why[0];
                    found.add(h);
                }
            }
            if (found.isEmpty()) return;
            String whole = missing == null ? obj(sent) : null;
            boolean outOfJson = f.raw() != null && outOfJson(f.raw());
            for (Hidden h : found) {
                Hidden s = h.sentAs(whole, outOfJson);
                if (missing != null) s.unsent = missing;
                out.add(s);
            }
        }

        private Test answerTest(String method, String display) {
            Test t = new Test(method(method), display);
            t.answerGuard = true;
            tests.add(t);
            answerTests++;
            return t;
        }

        /**
         * A1: no answer of the row shows a field of these - the create's, the read's, the search's narrowed to the
         * row, a command's (a move a new row is given, from where it starts) and the update's of new values; through
         * the update where the project makes the rows (new&lt;Entity&gt;Row()). Each where the API serves it and the
         * default caller may have it.
         */
        private void answersShowNone(List<Hidden> hidden) {
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            List<String> answers = new ArrayList<String>();
            List<String> lines = new ArrayList<String>();
            boolean read = served("read") && !noneOnly("read");
            boolean search = served("search") && !noneOnly("read");
            if (byPut) {
                answers.add("update");
                lines.add(lang.val("id", storedRow()));
                sentRow(lines, hidden, "row", "obj(" + key + ", id)", false);
                lines.add(lang.map("hidden", shownMap(hidden, "row")));
                lines.add(lang.val("updated", "put(" + path + ", row)"));
                lines.add(lang.stmt("assertUpdated(updated)"));
                lines.add(lang.stmt("assertShowsNone(updated, hidden)"));
            } else {
                answers.add("create");
                lines.addAll(createdRow(hidden, hidden));
                lines.add(lang.stmt("assertShowsNone(created, hidden)"));
                lines.add(lang.val("id", "value(created, " + key + ")"));
            }
            if (read) {
                answers.add("read");
                lines.add(lang.stmt("assertShowsNone(read(" + path + ", id), hidden)"));
            }
            // A @searchResult DTO of the entity's search's own: its rows are not looked at here (answers()).
            boolean searched = search && !ownSearchResult();
            if (searched) {
                answers.add("search");
                lines.add(lang.stmt("assertShowsNone(search(" + path + ", " + searchBody("id") + "), hidden)"));
            }
            String[] command = byPut ? null : answeredCommand();
            if (command != null) {
                answers.add("command");
                lines.add(lang.stmt("assertShowsNone(command(" + path + ", id, "
                        + lang.string(DddCommandRules.kebab(command[0])) + ", " + command[1] + "), hidden)"));
            }
            if (!byPut && updates() && !noneOnly("update")) {
                answers.add("update");
                sentRow(lines, hidden, "changed", "obj(" + key + ", id)", false);
                lines.add(lang.val("updated", "put(" + path + ", changed)"));
                lines.add(lang.stmt("assertUpdated(updated)"));
                lines.add(lang.stmt("assertShowsNone(updated, " + shownMap(hidden, "changed") + ")"));
            }
            answerReads |= byPut || read || searched || answers.contains("update");
            StringBuilder said = new StringBuilder("answers: no ");
            for (int i = 0; i < answers.size(); i++) {
                said.append(i == 0 ? "" : i == answers.size() - 1 ? " or " : ", ")
                        .append(answers.get(i));
            }
            said.append(" answer shows ").append(named(hidden));
            Test t = answerTest("answersShowNoWriteOnlyField", said.toString());
            t.lines.addAll(lines);
        }

        /**
         * A2: no column of the export is a field of these - asking for one as a column is refused, and the file's
         * columns are those a request may ask for - and the file of the row, narrowed to it by the search's body,
         * holds none of the values looked for; a value's cell, in a file that asks for that one column titled by its
         * name (the export titles a column by its label otherwise), holds no such part. The refusals come first, so
         * that a file refused unexpectedly hides none. A field a request does not write either keeps its column,
         * always empty: left out here, and said.
         */
        private void fileShowsNone(List<Hidden> hidden) {
            List<Hidden> checked = new ArrayList<Hidden>();
            for (Hidden h : hidden) {
                if (h.column != null) {
                    answerSkip(e.getName() + "." + h.field + ": " + h.column
                            + " - the export names its column, always empty, so only the answers are checked for it");
                    continue;
                }
                checked.add(h);
            }
            if (checked.isEmpty()) return;
            String path = constant(e);
            String key = lang.string(json(e.servedKey().get(0)));
            List<String> columns = new ArrayList<String>();
            List<String> cells = new ArrayList<String>();
            // The parts, by the value they are in; a value JSON leaves out is no column either.
            Map<String, List<Hidden>> parts = new LinkedHashMap<String, List<Hidden>>();
            for (Hidden l : checked) {
                if (l.part == null || l.outOfJson) {
                    if (!columns.contains(l.name)) columns.add(l.name);
                    continue;
                }
                cells.add(l.name + "." + l.part);
                if (!parts.containsKey(l.name)) parts.put(l.name, new ArrayList<Hidden>());
                parts.get(l.name).add(l);
            }
            String display = "export: "
                    + (columns.isEmpty() ? "" : "no column of the file is " + String.join(", ", columns))
                    + (columns.isEmpty() || cells.isEmpty() ? "" : ", and ")
                    + (cells.isEmpty() ? "" : "no cell of the file shows " + String.join(", ", cells))
                    + (columns.isEmpty() ? "" : "; asking for one is refused (400 export.no-such-column)");
            Test t = answerTest("exportShowsNoWriteOnlyField", display);
            // It needs what the tests of the export bring.
            t.export = true;
            answerExportTests++;
            // The values looked for in the default file.
            List<Hidden> values = new ArrayList<Hidden>();
            for (Hidden h : checked) {
                if (h.part == null && h.valued) values.add(h);
            }
            if (byPut) {
                t.lines.add(lang.val("id", storedRow()));
                sentRow(t.lines, checked, "row", "obj(" + key + ", id)", false);
                if (!values.isEmpty()) t.lines.add(lang.map("hidden", shownMap(values, "row")));
                t.lines.add(lang.stmt("assertUpdated(put(" + path + ", row))"));
                answerReads = true;
            } else {
                t.lines.addAll(createdRow(checked, values));
                t.lines.add(lang.val("id", "value(created, " + key + ")"));
            }
            // Each refusal first: a file the application refuses unexpectedly aborts the test after them.
            for (String column : columns) {
                t.lines.add(lang.stmt("assertRefused(exportOf(" + path + ", obj(\"columns\", list("
                        + lang.string(column) + "))), 400, \"export.no-such-column\")"));
            }
            String search = "\"search\", " + searchBody("id");
            if (!values.isEmpty()) {
                t.lines.add(lang.stmt("assertShowsNone(exportOf(" + path + ", obj(" + search + ")), hidden)"));
            }
            for (Map.Entry<String, List<Hidden>> value : parts.entrySet()) {
                String column = lang.string(value.getKey());
                t.lines.add(lang.stmt("assertShowsNone(exportOf(" + path + ", obj(" + search + ", \"columns\", list("
                        + column + "), \"headers\", list(" + column + "))), " + shownMap(value.getValue(), "row")
                        + ")"));
            }
        }

        /**
         * The lines that make the row with the values sent, and the map of what no answer of it may show (shown;
         * none where it is empty): created, hidden.
         */
        private List<String> createdRow(List<Hidden> sent, List<Hidden> shown) {
            List<String> lines = new ArrayList<String>();
            sentRow(lines, sent, "row", newRow(), true);
            if (!shown.isEmpty()) lines.add(lang.map("hidden", shownMap(shown, "row")));
            lines.add(lang.val("created", "post(" + constant(e) + ", row)"));
            lines.add(lang.stmt("assertCreated(created)"));
            return lines;
        }

        /**
         * The body sent, in a variable of that name: what it starts as, with a value of each field a request writes -
         * once for a value's parts, and not again where the model's row sends the field already (model).
         */
        private void sentRow(List<String> lines, List<Hidden> hidden, String var, String start, boolean model) {
            lines.add(lang.map(var, start));
            Set<String> sent = new java.util.HashSet<String>();
            Builder own = builders.get(e.getName());
            if (model && own != null && !own.project) {
                for (String[] kv : own.fields) sent.add(kv[0]);
            }
            for (Hidden h : hidden) {
                if (h.sent == null || !sent.add(h.name)) continue;
                lines.add(
                        lang.kotlin
                                ? var + "[" + lang.string(h.name) + "] = " + h.sent
                                : var + ".put(" + lang.string(h.name) + ", " + h.sent + ");");
            }
        }

        /** obj(...) of what no answer may show: each name, with its value where it is looked for - a part inside its value's. */
        private String shownMap(List<Hidden> hidden, String var) {
            Map<String, List<String[]>> parts = new LinkedHashMap<String, List<String[]>>();
            List<String[]> top = new ArrayList<String[]>();
            for (Hidden h : hidden) {
                if (h.part != null) {
                    if (!parts.containsKey(h.name)) {
                        parts.put(h.name, new ArrayList<String[]>());
                        top.add(new String[] {h.name, null});
                    }
                    parts.get(h.name).add(new String[] {h.part, "null"});
                    continue;
                }
                String get =
                        lang.kotlin ? var + "[" + lang.string(h.name) + "]" : var + ".get(" + lang.string(h.name) + ")";
                top.add(new String[] {h.name, h.valued ? get : "null"});
            }
            for (String[] kv : top) {
                if (kv[1] == null) kv[1] = obj(parts.get(kv[0]));
            }
            return obj(top);
        }

        /** The fields as a test's name says them: "pin (@password), wallet.cardNo (@writeonly)". */
        private String named(List<Hidden> hidden) {
            List<String> out = new ArrayList<String>();
            for (Hidden h : hidden) out.add(h.name + (h.part == null ? "" : "." + h.part) + " (" + h.marks + ")");
            return String.join(", ", out);
        }

        /**
         * A command a new row is given, from where its lifecycles start, with a body the generator builds and a
         * level that is not none: its name and body; null for none.
         */
        private String[] answeredCommand() {
            if (!s.lifecycles || e.servedKey().size() != 1) return null;
            List<EntitySpec.StateMachine> machines = new ArrayList<EntitySpec.StateMachine>();
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                if (e.lifecycleProblem(m) == null) machines.add(m);
            }
            Map<String, String> bodies = new LinkedHashMap<String, String>();
            for (EntitySpec.StateMachine m : machines) {
                for (EntitySpec.Move mv : m.moves()) {
                    String c = mv.command();
                    if (bodies.containsKey(c) || !DddStateRules.writesMove(e, c)) continue;
                    String b = commandBody(c);
                    if (b != null) bodies.put(c, b);
                }
            }
            Graph graph = new Graph(machines, bodies.keySet());
            if (graph.start == null) return null;
            String[] start = graph.tupleOf(graph.start);
            for (Map.Entry<String, String> en : bodies.entrySet()) {
                if (graph.refusal(en.getKey(), start) == null && !noneOnly(en.getKey()))
                    return new String[] {en.getKey(), en.getValue()};
            }
            return null;
        }

        /**
         * A3, where callers sign in as this entity and it holds a @password: neither the generated sign-in's answer
         * nor me (GET .../me, where the service has it) shows the password - by name, as each caller's is their own.
         */
        void signInAnswers(Principal p) {
            if (p == null || p.spec == null || !path(p.spec).equals(path(e))) return;
            FieldSpec password = null;
            for (FieldSpec f : dto.ownFields()) {
                if (f.hasDsl("password")) password = f;
            }
            if (password == null) return;
            String name = json(password);
            boolean me = ServiceAccessRules.hasMe(e);
            Test t = answerTest(
                    "signInShowsNoPassword",
                    "sign-in: " + (me ? "neither the sign-in's answer nor me shows " : "the sign-in's answer shows no ")
                            + name + " (@password)");
            // It needs the callers the tests of @access bring.
            t.access = true;
            signInAnswerTests++;
            String hidden = "obj(" + lang.string(name) + ", null)";
            t.lines.add(lang.stmt("assertShowsNone(signInAnswer(null), " + hidden + ")"));
            if (!me) return;
            t.lines.add(lang.caller("caller", "signIn(null)"));
            t.lines.add(
                    lang.stmt("assertShowsNone(sentBy(caller, reading(" + constant(e) + ", \"me\")), " + hidden + ")"));
        }

        // ---- the class

        /** The tests a class with these groups holds. */
        List<Test> written(int groups) {
            List<Test> out = new ArrayList<Test>();
            for (Test t : tests) {
                if (((groups & Groups.ACCESS) != 0 || !t.access)
                        && ((groups & Groups.PRIVACY) != 0 || !t.privacy)
                        && ((groups & Groups.EXPORT) != 0 || !t.export)
                        && ((groups & Groups.EXPORT_ACCESS) != 0 || !t.exportAccess)
                        && ((groups & Groups.BATCH) != 0 || !t.batch)
                        && ((groups & Groups.ANSWER_GUARD) != 0 || !t.answerGuard)) out.add(t);
            }
            return out;
        }

        String render(String pkg, String support, int groups) {
            boolean withAccess = (groups & Groups.ACCESS) != 0;
            boolean withPrivacy = (groups & Groups.PRIVACY) != 0;
            boolean withReadBack = (groups & Groups.READ_BACK) != 0;
            List<Test> tests = written(groups);
            StringBuilder s = new StringBuilder();
            s.append(OWNED).append('\n');
            s.append("package ").append(pkg).append(lang.kotlin ? "\n\n" : ";\n\n");
            s.append(lang.importLine("org.junit.jupiter.api.DisplayName"));
            s.append(lang.importLine("org.junit.jupiter.api.Test"));
            boolean results = false;
            for (Test t : tests) {
                for (String line : t.lines) results |= line.startsWith("MvcResult ");
            }
            if (results) s.append(lang.importLine("org.springframework.test.web.servlet.MvcResult"));
            if (!lang.kotlin) s.append("\nimport java.util.Map;\n");
            s.append('\n');
            s.append("/**\n")
                    .append(" * What the DSL declares of ")
                    .append(e.getName())
                    .append(", checked over its API (testCode: contract): each\n")
                    .append(" * move of its lifecycles, and the constraints of what a request writes - by\n")
                    .append(" * status and code, never by message. Every request goes through ")
                    .append(support)
                    .append(".\n");
            if (withAccess && accessTests > 0) {
                s.append(" * Who @access lets in is checked too: for each operation, a caller each of its\n")
                        .append(" * terms lets in, and those it refuses - each signed in for the test.\n");
                boolean viaExport = false;
                boolean viaBatch = false;
                for (Test t : tests) {
                    viaExport |= t.exportAccess;
                    viaBatch |= t.batch;
                }
                if (viaExport || viaBatch) {
                    String batches = "PUT .../batch and POST .../delete";
                    String sent = viaExport && viaBatch
                            ? "The search's cases are sent to the export too, and those of update and delete to "
                                    + batches
                            : viaExport
                                    ? "The search's cases are sent to the export too"
                                    : "The cases of update and delete are sent to " + batches + " too";
                    StringBuilder line = new StringBuilder();
                    for (String word : (sent + ".").split(" ", -1)) {
                        if (line.length() > 0 && line.length() + 1 + word.length() > 84) {
                            s.append(" * ").append(line).append('\n');
                            line.setLength(0);
                        }
                        if (line.length() > 0) line.append(' ');
                        line.append(word);
                    }
                    s.append(" * ").append(line).append('\n');
                }
            }
            if (withPrivacy && privacyTests > 0) {
                List<String> promised = new ArrayList<String>();
                for (Test t : tests) {
                    if (t.method.contains("IsShownMasked")) add(promised, "the answer shows the value masked");
                    if (t.method.contains("SentBackMasked"))
                        add(promised, "the masked text sent back keeps the stored value");
                    if (t.method.contains("IsStoredEncrypted")) add(promised, "the column holds no plain value");
                    if (t.method.contains("IsFoundByItsValue"))
                        add(promised, "an equality search finds the row by its value");
                }
                StringBuilder said = new StringBuilder("What @Mask and @encrypt promise is checked too: ");
                for (int i = 0; i < promised.size(); i++) {
                    said.append(i == 0 ? "" : i == promised.size() - 1 ? " and " : ", ")
                            .append(promised.get(i));
                }
                StringBuilder line = new StringBuilder();
                for (String word : said.append('.').toString().split(" ", -1)) {
                    if (line.length() > 0 && line.length() + 1 + word.length() > 84) {
                        s.append(" * ").append(line).append('\n');
                        line.setLength(0);
                    }
                    if (line.length() > 0) line.append(' ');
                    line.append(word);
                }
                s.append(" * ").append(line).append('\n');
            }
            boolean exportWritten = false;
            boolean ordered = false;
            for (Test t : tests) {
                // The cases of @access sent to the export say nothing of its file's rows or its limit, nor does the
                // test of what no answer shows.
                exportWritten |= t.export && !t.exportAccess && !t.answerGuard;
                ordered |= t.export && t.method.startsWith("exportHoldsTheSearchsRows");
            }
            if (exportWritten) {
                s.append(" * What the export promises is checked too: ")
                        .append(ordered ? "the file holds the rows the search\n * answers, in its order, and " : "")
                        .append("elasticore.export.max-rows refuses more")
                        .append(ordered ? "\n * before anything is written.\n" : " before\n * anything is written.\n");
            }
            s.append(" *\n")
                    .append(" * Written once, then merged when the DSL changes: yours from here. Change a test\n")
                    .append(" * where you changed a rule on purpose.\n")
                    .append(" */\n");
            if (lang.kotlin)
                s.append("class ")
                        .append(e.getName())
                        .append("ContractTest : ")
                        .append(support)
                        .append("() {\n");
            else
                s.append("class ")
                        .append(e.getName())
                        .append("ContractTest extends ")
                        .append(support)
                        .append(" {\n");
            s.append('\n');
            for (Builder b : builders.values()) {
                if (lang.kotlin) {
                    s.append("    private val ")
                            .append(constant(b.e))
                            .append(" = ")
                            .append(lang.string(path(b.e)))
                            .append('\n');
                } else {
                    s.append("    private static final String ")
                            .append(constant(b.e))
                            .append(" = ")
                            .append(lang.string(path(b.e)))
                            .append(";\n");
                }
            }
            for (Builder b : builders.values()) {
                if (b.project) s.append(rowMethodText(b, support));
                // The model's row: of the entity itself where a create of it is sent, never of another the project
                // makes.
                if (b.project && (b.e != e || !modelRow)) continue;
                s.append('\n');
                s.append("    /** ")
                        .append(capital(article(b.e.getName())))
                        .append(b.e.getName())
                        .append(" the API takes: what the model requires, unique where it must be. */\n");
                String body = obj(b.fields, "            ");
                if (lang.kotlin) {
                    s.append("    private fun ")
                            .append(b.method)
                            .append("(): MutableMap<String, Any?> =\n")
                            .append("        ")
                            .append(body)
                            .append("\n");
                } else {
                    s.append("    private Map<String, Object> ")
                            .append(b.method)
                            .append("() throws Exception {\n")
                            .append("        return ")
                            .append(body)
                            .append(";\n")
                            .append("    }\n");
                }
            }
            for (Test t : tests) {
                s.append('\n');
                s.append("    @Test\n");
                s.append("    @DisplayName(").append(lang.string(t.display)).append(")\n");
                if (lang.kotlin) s.append("    fun ").append(t.method).append("() {\n");
                else s.append("    void ").append(t.method).append("() throws Exception {\n");
                for (String line : t.lines) {
                    if (withReadBack || !t.readBack.contains(line))
                        s.append("        ").append(line).append('\n');
                }
                s.append("    }\n");
            }
            s.append("}\n");
            return s.toString();
        }

        /**
         * The key of a row new&lt;Entity&gt;Row(), the project's, makes - called as the application itself
         * (CurrentUser.runAsSystem), as newSignInRow is: every check passes, create=none too.
         */
        private String rowMethodText(Builder b, String support) {
            String entity = b.name;
            String made = rowMember(entity) + "()";
            String key = json(b.e.servedKey().get(0));
            StringBuilder s = new StringBuilder("\n");
            s.append("    /** The key of ")
                    .append(article(entity))
                    .append(entity)
                    .append(" ")
                    .append(made)
                    .append(" makes - yours, in ")
                    .append(support)
                    .append(" - as the application itself. */\n");
            if (lang.kotlin) {
                s.append("    private fun ")
                        .append(b.rowMethod())
                        .append("(): Any {\n")
                        .append("        val row: Map<String, Any?> =\n")
                        .append(
                                "            io.elasticore.springboot3.security.CurrentUser.callAsSystem<Map<String, Any?>> { ")
                        .append(made)
                        .append(" }\n")
                        .append("        return row[")
                        .append(lang.string(key))
                        .append("] ?: org.junit.jupiter.api.Assertions.fail<Any>(")
                        .append(lang.string(made + " answered no " + key + ": "))
                        .append(" + row)\n")
                        .append("    }\n");
                return s.toString();
            }
            s.append("    private Object ")
                    .append(b.rowMethod())
                    .append("() throws Exception {\n")
                    .append("        Exception[] failure = new Exception[1];\n")
                    .append(
                            "        Map<String, Object> row = io.elasticore.springboot3.security.CurrentUser.callAsSystem(() -> {\n")
                    .append("            try {\n")
                    .append("                return ")
                    .append(made)
                    .append(";\n")
                    .append("            } catch (Exception e) {\n")
                    .append("                failure[0] = e;\n")
                    .append("                return null;\n")
                    .append("            }\n")
                    .append("        });\n")
                    .append("        if (failure[0] != null) throw failure[0];\n")
                    .append("        Object id = row == null ? null : row.get(")
                    .append(lang.string(key))
                    .append(");\n")
                    .append("        org.junit.jupiter.api.Assertions.assertNotNull(id, () -> ")
                    .append(lang.string(made + " answered no " + key + ": "))
                    .append(" + row);\n")
                    .append("        return id;\n")
                    .append("    }\n");
            return s.toString();
        }

        /** obj(...) on one line, or over several when it is long. */
        private String obj(List<String[]> fields) {
            return obj(fields, null);
        }

        private String obj(List<String[]> fields, String indent) {
            if (fields.isEmpty()) return "obj()";
            List<String> parts = new ArrayList<String>();
            int length = 0;
            for (String[] kv : fields) {
                String part = lang.string(kv[0]) + ", " + kv[1];
                parts.add(part);
                length += part.length() + 2;
            }
            if (indent == null || length < 80) return "obj(" + String.join(", ", parts) + ")";
            StringBuilder sb = new StringBuilder("obj(\n");
            for (int i = 0; i < parts.size(); i++) {
                sb.append(indent).append(parts.get(i)).append(i < parts.size() - 1 ? ",\n" : ")");
            }
            return sb.toString();
        }

        // ---- the state graph

        /** The states the lifecycles can be in together, from the initial ones, by the commands the tests send. */
        final class Graph {
            final List<EntitySpec.StateMachine> machines;
            /** Tuple key -> the path to it: the start, then command@tuple for each step. */
            final Map<String, List<String>> paths = new LinkedHashMap<String, List<String>>();

            final String start;

            Graph(List<EntitySpec.StateMachine> machines, Set<String> commands) {
                this.machines = machines;
                String[] first = new String[machines.size()];
                boolean any = false;
                for (int i = 0; i < first.length; i++) {
                    first[i] = machines.get(i).initial();
                    any |= first[i] != null;
                }
                start = any ? key(first) : null;
                if (start == null) return;
                Deque<String> queue = new ArrayDeque<String>();
                List<String> origin = new ArrayList<String>();
                origin.add(start);
                paths.put(start, origin);
                queue.add(start);
                while (!queue.isEmpty() && paths.size() < 2000) {
                    String at = queue.poll();
                    String[] tuple = tupleOf(at);
                    for (String c : commands) {
                        if (refusal(c, tuple) != null) continue;
                        String[] next = tuple.clone();
                        for (int i = 0; i < machines.size(); i++) {
                            EntitySpec.Move mv = machines.get(i).moveOf(c);
                            if (mv != null) next[i] = mv.to();
                        }
                        String k = key(next);
                        if (paths.containsKey(k)) continue;
                        List<String> path = new ArrayList<String>(paths.get(at));
                        path.add(c + "@" + k);
                        paths.put(k, path);
                        queue.add(k);
                    }
                }
            }

            /** The code the command is refused with in this tuple; null when it is given. */
            String refusal(String command, String[] tuple) {
                for (EntitySpec.StateMachine m : e.machinesOf(command)) {
                    int i = machines.indexOf(m);
                    if (i < 0) return "state." + e.getName() + "." + m.field() + "." + command;
                    if (tuple[i] == null || !m.moveOf(command).from().contains(tuple[i])) {
                        return "state." + e.getName() + "." + m.field() + "." + command;
                    }
                }
                return null;
            }

            /**
             * The shortest path to a tuple with the lifecycle in that state - one
             * the command is given in (allowed), or one only this lifecycle
             * refuses it in, else any (refused); null when none is reached.
             */
            List<String> reach(EntitySpec.StateMachine m, String state, String command, boolean allowed) {
                int i = machines.indexOf(m);
                List<String> fallback = null;
                for (Map.Entry<String, List<String>> en : paths.entrySet()) {
                    String[] tuple = tupleOf(en.getKey());
                    if (!state.equals(tuple[i])) continue;
                    String code = refusal(command, tuple);
                    if (allowed) {
                        if (code == null) return en.getValue();
                        continue;
                    }
                    if (code == null) continue;
                    if (code.equals("state." + e.getName() + "." + m.field() + "." + command)) {
                        boolean onlyThis = true;
                        for (EntitySpec.StateMachine other : e.machinesOf(command)) {
                            int j = machines.indexOf(other);
                            if (other == m || j < 0) continue;
                            if (tuple[j] == null
                                    || !other.moveOf(command).from().contains(tuple[j])) onlyThis = false;
                        }
                        if (onlyThis) return en.getValue();
                    }
                    if (fallback == null) fallback = en.getValue();
                }
                return fallback;
            }

            String last(List<String> path) {
                String l = path.get(path.size() - 1);
                int at = l.indexOf('@');
                return at < 0 ? l : l.substring(at + 1);
            }

            String key(String[] tuple) {
                StringBuilder sb = new StringBuilder();
                for (String t : tuple) sb.append(t == null ? "-" : t).append('|');
                return sb.toString();
            }

            String[] tupleOf(String key) {
                String[] parts = key.split("\\|", -1);
                String[] out = new String[machines.size()];
                for (int i = 0; i < out.length; i++) out[i] = "-".equals(parts[i]) ? null : parts[i];
                return out;
            }
        }
    }

    /** What a lower or upper bound of a promise does to a range. */
    private static void bound(Range r, String operator, BigDecimal v) {
        if (">".equals(operator)) r.atLeast(v, true);
        else if (">=".equals(operator)) r.atLeast(v, false);
        else if ("<".equals(operator)) r.atMost(v, true);
        else if ("<=".equals(operator)) r.atMost(v, false);
        else if ("==".equals(operator)) {
            r.atLeast(v, false);
            r.atMost(v, false);
        }
    }

    private static void add(List<String> list, String item) {
        if (!list.contains(item)) list.add(item);
    }

    /** The article of a role's name, read letter by letter: an ADMIN, an EDITOR, a USER, a MANAGER. */
    static String roleArticle(String role) {
        return role != null && !role.isEmpty() && "AEIOaeio".indexOf(role.charAt(0)) >= 0 ? "an " : "a ";
    }

    /** "an " before a vowel, "a " before anything else. */
    static String article(String noun) {
        return noun != null && !noun.isEmpty() && "AEIOUaeiou".indexOf(noun.charAt(0)) >= 0 ? "an " : "a ";
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String camel(String text) {
        StringBuilder sb = new StringBuilder();
        boolean up = true;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '_' || ch == '-' || ch == ' ' || ch == '.') {
                up = true;
                continue;
            }
            sb.append(up ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
            up = false;
        }
        return sb.toString();
    }

    /** A builder method of a test class: a valid row of one entity, and its key read back. */
    final class Builder {
        final EntitySpec e;
        final String name;
        final String method;
        List<String[]> fields = new ArrayList<String[]>();
        String problem;
        /** Its rows are made by new&lt;Entity&gt;Row(), the project's, in the support class (issue 358). */
        boolean project;

        Builder(EntitySpec e) {
            this.e = e;
            this.name = called(e);
            this.method = "new" + name;
        }

        String call() {
            return method + "()";
        }

        /** The test class's method that answers the key of a row new&lt;Entity&gt;Row() makes: noticeRow. */
        String rowMethod() {
            return Character.toLowerCase(name.charAt(0)) + name.substring(1) + "Row";
        }

        /**
         * The row made through the API, and its key: createdId(ITEM, newItem(), "itemId") - or, for a row the
         * project makes, the key of the one its new&lt;Entity&gt;Row() makes: itemRow().
         */
        String id(String keyField) {
            if (project) return rowMethod() + "()";
            FieldSpec key = field(e, keyField);
            String name = key == null ? keyField : json(key);
            return "createdId(" + constant(e) + ", " + call() + ", \"" + name + "\")";
        }
    }

    /** A field no answer shows, as the tests of it look for it: its path in an answer's row, and what is sent. */
    static final class Hidden {
        /** As the summary names it: the field, or the value's field and the part (wallet.cardNo). */
        final String field;
        /** Its name in a row: its JSON name, or the JSON name of the value that holds the part. */
        final String name;
        /** The part's JSON name inside that value; null for a field of the row's own. */
        final String part;
        /** What keeps it out of the answers, as a test's name says it: @password, @writeonly, @ref to a @password. */
        final String marks;
        /** The value a row is sent with, as an expression - for a part, the whole value; null where none is sent. */
        final String sent;
        /** Whether its value is looked for in the answers: text the support class makes unique. */
        final boolean valued;
        /** Its marks where a request does not write it either (@readonly @writeonly): the export names its column. */
        final String column;

        /** For a part: JSON leaves the value that holds it out (outOfJson), so the file has no column of it. */
        final boolean outOfJson;

        Hidden(String field, String name, String part, String marks, String sent, boolean valued, String column) {
            this(field, name, part, marks, sent, valued, column, false);
        }

        private Hidden(
                String field,
                String name,
                String part,
                String marks,
                String sent,
                boolean valued,
                String column,
                boolean outOfJson) {
            this.field = field;
            this.name = name;
            this.part = part;
            this.marks = marks;
            this.sent = sent;
            this.valued = valued;
            this.column = column;
            this.outOfJson = outOfJson;
        }

        /** Why no value of it is sent, where none is: its name is then all the answers are checked for. */
        String unsent;

        /** The same part, its value sent whole as this, in the JSON or out of it. */
        Hidden sentAs(String value, boolean valueOutOfJson) {
            Hidden h = new Hidden(field, name, part, marks, value, valued, column, valueOutOfJson);
            h.unsent = unsent;
            return h;
        }
    }

    // ---- enums and time --------------------------------------------------------------

    /** Whether the JSON has a number or a boolean for the enumeration's constants. */
    private static boolean codeIsNoText(EntitySpec owner, String type) {
        EnumSpec spec = owner.enumSpec(type);
        if (spec == null || spec.constants().isEmpty()) return false;
        return !(EnumValues.wire(spec, spec.constants().get(0)) instanceof String);
    }

    /** The JSON value of an enum constant (the first one when none is named): its @json field's, or its name. */
    private static String enumValue(EntitySpec owner, String type, String constant) {
        EnumSpec spec = owner.enumSpec(type);
        if (spec == null || spec.constants().isEmpty()) {
            List<String> names = owner.enumConstantNamesOf(type);
            if (constant != null) return constant;
            return names == null || names.isEmpty() ? null : names.get(0);
        }
        EnumSpec.Constant chosen = null;
        for (EnumSpec.Constant c : spec.constants()) {
            if (constant == null || c.name().equals(constant)) {
                chosen = c;
                break;
            }
        }
        if (chosen == null) return constant;
        String jsonField = spec.jsonFieldName();
        if (jsonField == null) return chosen.name();
        for (int i = 0; i < spec.fields().size(); i++) {
            if (spec.fields().get(i).name().equals(jsonField)
                    && i < chosen.values().size()) {
                return unquote(chosen.values().get(i));
            }
        }
        return chosen.name();
    }

    private static String unquote(String v) {
        String t = v == null ? "" : v.trim();
        if (t.length() >= 2 && (t.charAt(0) == '"' || t.charAt(0) == '\'') && t.charAt(t.length() - 1) == t.charAt(0)) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    /**
     * A date or a time the field takes, as an expression of the test class,
     * formatted as its DTO reads it; null for a field that is not one. One the
     * DTO checks against the clock (@past, @future) is a year from it, read
     * when the test runs, so it holds whenever the test runs and in any time
     * zone; any other is a fixed one.
     */
    static String temporal(FieldSpec f, Lang lang) {
        String kind = temporalKind(f);
        if (kind == null) return null;
        boolean past = f.hasDslAny("past", "pastorpresent");
        boolean future = f.hasDslAny("future", "futureorpresent");
        if (past != future && !"time".equals(kind)) return moment(f, past ? -365 : 365, lang);
        String pattern = FieldDoc.formatPattern(f);
        if (!formats(f, pattern)) return null;
        java.time.LocalDateTime at = java.time.LocalDateTime.of(2026, 1, 15, 10, 0, 0);
        switch (kind) {
            case "date":
                return lang.string(
                        pattern == null
                                ? at.toLocalDate().toString()
                                : at.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern(pattern)));
            case "datetime":
                return lang.string(
                        pattern == null
                                ? at.toString() + ":00"
                                : at.format(java.time.format.DateTimeFormatter.ofPattern(pattern)));
            case "time":
                // A time of day against the clock is past or future by the hour the test runs at: no value is made.
                return past || future ? null : lang.string("10:00:00");
            default:
                return lang.string("2026-01-15T10:00:00Z");
        }
    }

    /** Whether the field's format, if it has one, formats its type (a pattern the DTO's @JsonFormat would refuse is not). */
    private static boolean formats(FieldSpec f, String pattern) {
        if (pattern == null) return true;
        String kind = temporalKind(f);
        try {
            java.time.format.DateTimeFormatter format = java.time.format.DateTimeFormatter.ofPattern(pattern);
            String written = "date".equals(kind)
                    ? java.time.LocalDate.of(2026, 1, 15).format(format)
                    : "datetime".equals(kind)
                            ? java.time.LocalDateTime.of(2026, 1, 15, 10, 0, 0).format(format)
                            : "";
            return written != null;
        } catch (IllegalArgumentException | java.time.DateTimeException notAPattern) {
            return false;
        }
    }

    /**
     * The expression of a moment days from the test's now, as the DTO reads
     * the field: java.time.LocalDate.now().minusYears(1).toString(). A year is
     * written plusYears(1); null for a time of day, or a format that formats
     * no date.
     */
    static String moment(FieldSpec f, int days, Lang lang) {
        String kind = temporalKind(f);
        if (kind == null || "time".equals(kind)) return null;
        if ("instant".equals(kind)) {
            return "java.time.Instant.now()." + (days < 0 ? "minus" : "plus") + "(java.time.Duration.ofDays("
                    + Math.abs(days) + ")).toString()";
        }
        String pattern = FieldDoc.formatPattern(f);
        if (!formats(f, pattern)) return null;
        String shift = days == 365
                ? "plusYears(1)"
                : days == -365 ? "minusYears(1)" : (days < 0 ? "minusDays(" : "plusDays(") + Math.abs(days) + ")";
        // A date's ISO form is what toString() writes.
        if ("date".equals(kind) && "yyyy-MM-dd".equals(pattern)) pattern = null;
        String format = pattern != null
                ? ".format(java.time.format.DateTimeFormatter.ofPattern(" + lang.string(pattern) + "))"
                : "date".equals(kind)
                        ? ".toString()"
                        : ".format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)";
        return "date".equals(kind)
                ? "java.time.LocalDate.now()." + shift + format
                : "java.time.LocalDateTime.now()." + shift + ".withNano(0)" + format;
    }

    // ---- the principal ---------------------------------------------------------------

    /** Whom the tests sign in as: an administrator of the entity the API signs in through. */
    static final class Principal {
        String path;
        String constant;
        String body;
        String login;
        String password;
        String role;
        String roleValue;
        String entity;
        /** The JSON name of its key: what signIn(role) reads back as the caller's id. */
        String key;
        /** The role field, and the spec its enum - if it is one - is known to; null without a role. */
        FieldSpec roleField;

        EntitySpec roleOwner;
        /** The administrator's role as the session holds it (adminRole, ADMIN by default). */
        String admin;
        /** The entity a caller signs in as, and the model it is of: a row of it is the caller's own. */
        EntitySpec spec;
        /**
         * Made by the project's newSignInRow(role), not from the model: no body, the row's login,
         * password and key read from the map it answers.
         */
        boolean external;
    }

    // ---- the callers of the @access tests ------------------------------------------------

    /** An entry of @access as ServiceAccessRules reads it: operation=level, quotes aside. */
    private static final java.util.regex.Pattern ACCESS_ENTRY =
            java.util.regex.Pattern.compile("^\\s*([\\w*]+)\\s*=\\s*(\\S.*?)\\s*$");

    /** Whom a test of @access sends a request as. */
    static final class Who {
        /** "a visitor", "the administrator", "a MANAGER". */
        final String label;
        /** The same in a method name: AVisitor, TheAdministrator, AManager. */
        final String method;
        /** The role as the session holds it - and @access names it; null for none. */
        final String role;
        /** The role as signIn(role) sends it (an enum's JSON value); null to set none. */
        final String json;

        final boolean visitor;
        final boolean admin;

        Who(String label, String role, String json, boolean visitor, boolean admin) {
            this.label = label;
            this.method = camel(label.replace("'", ""));
            this.role = role;
            this.json = json;
            this.visitor = visitor;
            this.admin = admin;
        }

        String key() {
            return visitor ? "-" : admin ? "*" : String.valueOf(role);
        }
    }

    /**
     * What the generated checks answer a caller - AccessPolicy's reading, as the
     * service calls it: require the level, then (one row) whether it is the
     * caller's. The administrator passes every term without none.
     */
    static final class Policy {
        private Policy() {}

        /** null when the caller may do it at all; 401 for a visitor signing in would help, else 403. */
        static String require(AccessExpression x, Who w) {
            boolean signingInHelps = false;
            for (List<String> all : x.terms()) {
                if (mayHold(all, w, w.admin)) return null;
                if (!all.contains("none")) signingInHelps = true;
            }
            return w.visitor && signingInHelps ? "401" : "403";
        }

        /** Whether every word of the term may hold - owner taken as signed in. */
        static boolean mayHold(List<String> all, Who w, boolean admin) {
            for (String word : all) {
                if ("none".equals(word)) return false;
                if (admin || "public".equals(word)) continue;
                if (w.visitor) return false;
                if ("admin".equals(word)) return false;
                if (!AccessExpression.LEVELS.contains(word) && !word.equals(w.role)) return false;
            }
            return true;
        }

        /** null when the row may be the caller's to do it to - theirs (mine), or a term without owner holds; else 404. */
        static String owns(AccessExpression x, Who w, boolean mine) {
            if (!x.mentions("owner") || w.admin) return null;
            for (List<String> all : x.terms()) {
                if (mayHold(all, w, false) && (mine || !all.contains("owner"))) return null;
            }
            return "404";
        }

        /** Whether the caller's search is not narrowed to their own rows. */
        static boolean seesAll(AccessExpression x, Who w) {
            if (w.admin) return true;
            for (List<String> all : x.terms()) {
                if (!all.contains("owner") && mayHold(all, w, false)) return true;
            }
            return false;
        }

        /** The problem's code the generated error handler answers with that status. */
        static String code(String status) {
            if ("401".equals(status)) return "not-signed-in";
            if ("403".equals(status)) return "forbidden";
            return "not-found";
        }
    }

    /**
     * The callers a principal can be signed in as: a visitor, the administrator, one
     * of a role - each role as the session holds it and as signIn(role) sends it -
     * and a plain one, of a role no entry names. Null, with problem said, for one
     * that cannot be made.
     */
    static final class Callers {
        private final Principal p;
        private final List<String> named = new ArrayList<String>();
        private final List<String> constants;
        String problem;
        private Who plain;
        private boolean plainAsked;

        Callers(Principal p, java.util.Collection<String> levels) {
            this.p = p;
            for (String level : levels) {
                AccessExpression x = AccessExpression.parse(level);
                if (x == null) continue;
                for (String r : x.roles()) {
                    if (!named.contains(r)) named.add(r);
                }
            }
            String type = p.roleField == null ? null : simple(p.roleField.typeName());
            constants = type != null && p.roleOwner.isKnownEnum(type) ? p.roleOwner.enumConstantNamesOf(type) : null;
        }

        Who visitor() {
            return new Who("a visitor", null, null, true, false);
        }

        /** The value of the role field that holds the role; null, with problem said, where it cannot. */
        private String value(String role) {
            if (p.roleField == null) {
                problem = p.entity + " has no role field (@role, @access(admin)) to sign in " + roleArticle(role) + role
                        + " with";
                return null;
            }
            String type = simple(p.roleField.typeName());
            if (constants != null) {
                if (!constants.contains(role)) {
                    problem = role + " is not a constant of " + type + ", " + p.entity + "." + p.roleField.name()
                            + "'s type";
                    return null;
                }
                return enumValue(p.roleOwner, type, role);
            }
            int max = p.roleField.validationMaxLength();
            if (max < 0) max = p.roleField.rawLength();
            String regexp = regex(p.roleField);
            if ((max > 0 && role.length() > max)
                    || role.length() < Math.max(0, p.roleField.minLength())
                    || (regexp != null && !role.matches(regexp))) {
                problem = p.entity + "." + p.roleField.name() + " cannot hold " + role;
                return null;
            }
            return role;
        }

        Who admin() {
            String v = value(p.admin);
            return v == null ? null : new Who("the administrator", p.admin, v, false, true);
        }

        /** Whether signIn() signs in the administrator: the principal has a role field that holds the administrator's role. */
        boolean adminSignsIn() {
            String before = problem;
            boolean admin = p.roleValue != null && value(p.admin) != null;
            problem = before;
            return admin;
        }

        Who role(String role) {
            String v = value(role);
            return v == null ? null : new Who(roleArticle(role) + role, role, v, false, role.equals(p.admin));
        }

        /** One signed in of a role no entry names: the first such constant, else USER, GUEST, MEMBER; no role without a field. */
        Who plain() {
            if (plainAsked) return plain;
            plainAsked = true;
            if (p.roleField == null) {
                plain = new Who("a signed-in caller", null, null, false, false);
                return plain;
            }
            List<String> tried = constants != null ? constants : java.util.Arrays.asList("USER", "GUEST", "MEMBER");
            for (String c : tried) {
                if (c.equals(p.admin) || named.contains(c)) continue;
                String before = problem;
                Who w = role(c);
                problem = before;
                if (w != null) {
                    plain = w;
                    return plain;
                }
            }
            return null;
        }

        /** The caller each term lets in: the administrator, one of its role, a plain one, a visitor for public alone. */
        Who forTerm(List<String> term) {
            List<String> roles = new ArrayList<String>();
            boolean admin = false;
            boolean signedIn = false;
            for (String word : term) {
                if ("admin".equals(word)) admin = true;
                else if ("user".equals(word) || "owner".equals(word)) signedIn = true;
                else if (!"public".equals(word) && !"none".equals(word) && !roles.contains(word)) roles.add(word);
            }
            if (admin) return admin();
            if (roles.size() > 1) {
                problem = String.join("&", term) + " asks for " + String.join(" and ", roles)
                        + ", and a session holds one role";
                return null;
            }
            if (roles.size() == 1) return role(roles.get(0));
            if (signedIn) {
                Who w = plain();
                if (w == null)
                    problem = "every role of " + p.entity + " is named or the administrator's, so no caller"
                            + " of another is signed in";
                return w;
            }
            return visitor();
        }

        /** The callers of a role that may be refused, in order: the plain one, then each other role the field takes. */
        List<Who> candidates() {
            List<Who> out = new ArrayList<Who>();
            Who first = plain();
            if (first != null) out.add(first);
            List<String> more = constants != null ? constants : named;
            for (String c : more) {
                if (c.equals(p.admin) || (first != null && c.equals(first.role))) continue;
                String before = problem;
                Who w = role(c);
                problem = before;
                if (w != null) out.add(w);
            }
            return out;
        }
    }

    /** The search DTO the entity's API reads: its fields as a search sends them; null when there is none. */
    private EntitySpec searchDto(EntitySpec e) {
        ECoreModel m = modelOf.get(e);
        if (m == null || m.getDataTransferModels() == null || e.searchDtoClassName() == null) return null;
        io.elasticore.base.model.dto.DataTransfer d = m.getDataTransferModels().findByName(e.searchDtoClassName());
        return d == null ? null : SpecFactory.fromDto(d, m, m.getInternalDomainName());
    }

    /**
     * The run's generated sign-in: the one entity that @signin and has it;
     * null when there is none, or when no principal of it can be built - then
     * principalProblem says why, as the summary does.
     */
    private Principal principal(Lang lang, Settings s, String support) {
        principalProblem = null;
        signInRowWanted = null;
        Principal found = signInPrincipal(lang, s.signInRowWritten);
        if (found != null) {
            principalProblem = null;
            signInRowWanted = null;
        } else if (principalProblem != null) {
            // Said once, with what to write where the run has a sign-in to sign a caller in through.
            skip(principalProblem + (signInRowWanted == null ? "" : signInRowHint(signInRowWanted, lang, support)));
        }
        return found;
    }

    /**
     * What the summary adds to why no principal is built, where a generated sign-in could sign one in:
     * " - to sign callers in, write protected Map<String, Object> newSignInRow(String role) in
     * ShopContractSupport: a Staff of that role made your way, answered as obj("login", ...)".
     */
    static String signInRowHint(EntitySpec p, Lang lang, String support) {
        String login = ServiceAccessRules.loginField(p);
        String password = null;
        for (FieldSpec f : p.ownFields()) {
            if (f.hasDsl("password")) password = f.name();
        }
        return " - to sign callers in, write " + signInRowSignature(lang.kotlin) + " in " + support + ": "
                + article(p.getName()) + p.getName() + " of that role made your way, answered as obj(\"" + login
                + "\", <its login>, \"" + password + "\", <its plain password>, \""
                + json(p.servedKey().get(0))
                + "\", <its key>)";
    }

    private Principal signInPrincipal(Lang lang, boolean signInRowWritten) {
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null) continue;
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                EntitySpec p = entityIn(m, items.get(i).getIdentity().getName());
                if (p == null || !ServiceAccessRules.signsIn(p)) continue;
                boolean signsInWith = signsInWith(p);
                // The project makes the callers its way (newSignInRow): preferred to the model's row, which its
                // sign-up may refuse or make otherwise - and the only way where the API takes no create.
                if (signInRowWritten && signsInWith) {
                    Principal out = known(p);
                    out.external = true;
                    return out;
                } // From here no principal may be built from the model: then newSignInRow would make one.
                if (signsInWith) signInRowWanted = p;
                if (!creates(p)) {
                    if (principalProblem == null)
                        principalProblem = p.getName() + " (signing in): its API takes no create, so no administrator"
                                + " is made to sign in as";
                    continue;
                }
                Principal out = known(p);
                EntityTests plan = new EntityTests(p, lang, new Settings());
                plan.dto = dto(p);
                if (plan.dto == null) {
                    principalProblem = p.getName() + " (signing in): no " + p.dtoClassName() + " to send";
                    return null;
                }
                Builder b = plan.builder(p, new ArrayDeque<String>());
                if (b.problem != null) {
                    principalProblem = p.getName() + " (signing in): " + b.problem;
                    return null;
                }
                // What the principal needs made first is made as the application too: the support class has no
                // builders of its own beside this one.
                for (String[] kv : b.fields) {
                    if (kv[1].contains("createdId(")) {
                        principalProblem = p.getName() + " (signing in): it needs other rows made first, which the"
                                + " support class does not make";
                        return null;
                    }
                }
                boolean hasLogin = false;
                boolean hasPassword = false;
                for (String[] kv : b.fields) {
                    hasLogin |= kv[0].equals(out.login);
                    hasPassword |= kv[0].equals(out.password);
                }
                if (!hasLogin || !hasPassword) {
                    principalProblem = p.getName() + " (signing in): its " + out.login + " and password are not both"
                            + " required, so the support class does not know what to sign in with";
                    return null;
                }
                out.body = plan.obj(b.fields, "                ");
                return out;
            }
        }
        return null;
    }

    /** Whether the generated sign-in of the entity takes a login and a password a caller's row can be read for. */
    private static boolean signsInWith(EntitySpec p) {
        if (p.servedKey().size() != 1 || ServiceAccessRules.loginField(p) == null) return false;
        for (FieldSpec f : p.ownFields()) {
            if (f.hasDsl("password")) return true;
        }
        return false;
    }

    /** What a principal of the sign-in entity is known by from the model: its path, login, password, key, role. */
    private Principal known(EntitySpec p) {
        Principal out = new Principal();
        out.entity = p.getName();
        out.path = path(p);
        out.constant = "PRINCIPAL";
        out.login = ServiceAccessRules.loginField(p);
        for (FieldSpec f : p.ownFields()) {
            if (f.hasDsl("password")) out.password = f.name();
        }
        FieldSpec role = ServiceAccessRules.roleField(p);
        // One the DTO leaves out is in no request and in no session.
        if (role != null && p.leftOutOfDto(role.name())) role = null;
        String admin = p.config("adminRole");
        if (admin == null || admin.trim().isEmpty()) admin = "ADMIN";
        out.admin = admin.trim();
        out.spec = p;
        out.key = json(p.servedKey().get(0));
        if (role != null) {
            out.role = json(role);
            String type = simple(role.typeName());
            EntitySpec pdto = dto(p);
            EntitySpec owner = pdto != null && pdto.isKnownEnum(type) ? pdto : p;
            out.roleValue = owner.isKnownEnum(type) ? enumValue(owner, type, admin.trim()) : admin.trim();
            out.roleField = role;
            out.roleOwner = owner;
        }
        return out;
    }

    // ---- the support class -------------------------------------------------------------

    static final String OWNED = "// Initially generated by ElastiCORE; no longer managed - do not remove this line.";

    /**
     * The support class's cookies field, said (Java, Kotlin): under Spring Session the signed-in session
     * is the one the cookie the sign-in answers with names, not the container's (issue 295).
     */
    private static final String SESSION_COOKIES_DOC = ""
            + "    /**\n"
            + "     * The cookies signIn()'s sign-in answered with, sent with the session: where Spring Session\n"
            + "     * keeps the sessions, its SESSION cookie names the one signed in. None where the container does.\n"
            + "     */\n";

    private String supportClass(
            String pkg,
            String name,
            String domainName,
            Settings s,
            Lang lang,
            boolean guarded,
            Principal principal,
            Access access,
            Privacy privacy,
            Export export,
            Answers answers) {
        String mockMvc = s.boot4
                ? "org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc"
                : "org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc";
        boolean system = guarded && principal == null;
        boolean tx = !s.mongo;
        String why = system ? principalProblem : null;
        return lang.kotlin
                ? kotlinSupport(
                        pkg,
                        name,
                        domainName,
                        s,
                        mockMvc,
                        guarded,
                        system,
                        principal,
                        tx,
                        why,
                        access,
                        privacy,
                        export,
                        answers)
                : javaSupport(
                        pkg,
                        name,
                        domainName,
                        s,
                        mockMvc,
                        guarded,
                        system,
                        principal,
                        tx,
                        why,
                        access,
                        privacy,
                        export,
                        answers);
    }

    /** What the support class's comment says of the export: how its tests work, and what is not tested and why. */
    private static void exportDoc(StringBuilder d, Export export) {
        if (export.compared) {
            d.append(" * The tests of the export send the search's body to POST .../export (exportOf) and\n")
                    .append(" * compare the file with the search (searched); elasticore.export.max-rows is set\n")
                    .append(" * for one request at a time (exportAtMost) - the export reads it at each request,\n")
                    .append(" * so tests run in parallel would see it too: run these one at a time.\n");
            if (export.access) {
                d.append(
                                " * The cases of @access sent to the export ask for it as a caller (exporting) and look for the\n")
                        .append(" * row in its file (assertExported, assertNotExported).\n");
            }
        }
        if (!export.skipped.isEmpty()) {
            d.append(" * Not tested of the export, as the build's summary says:\n");
            for (String reason : export.skipped)
                d.append(" *   - ").append(comment(reason)).append('\n');
        }
    }

    /** What the support class's comment says of what no answer shows: how its tests look, and what is not tested and why. */
    private static void answerDoc(StringBuilder d, Answers answers) {
        if (answers.tests) {
            d.append(" * The tests of what no answer shows make a row with a value of each field a request\n")
                    .append(" * writes and no answer shows (@password, @writeonly), and look for it in each\n")
                    .append(
                            answers.file
                                    ? " * row of the answers and in the export's file (assertShowsNone): by its name, and by\n"
                                            + " * its value where that is text the test makes unique.\n"
                                    : " * row of the answers (assertShowsNone): by its name, and by its value where that is\n"
                                            + " * text the test makes unique.\n");
            if (answers.signIn) {
                d.append(" * The sign-in's answer is the generated sign-in's to a principal signIn(role) makes\n")
                        .append(" * (signInAnswer).\n");
            }
        }
        if (!answers.skipped.isEmpty()) {
            d.append(" * Not tested of what no answer shows, as the build's summary says:\n");
            for (String reason : answers.skipped)
                d.append(" *   - ").append(comment(reason)).append('\n');
        }
    }

    /**
     * Where nobody can be signed in, but a generated sign-in could sign a caller in: what to write in the
     * support class - newSignInRow(role), its signature and a short example - to have the callers made
     * the project's way and the tests of @access written.
     */
    static void signInRowDoc(StringBuilder d, EntitySpec p, boolean kotlin) {
        String login = ServiceAccessRules.loginField(p);
        String password = null;
        FieldSpec loginField = null;
        for (FieldSpec f : p.ownFields()) {
            if (f.hasDsl("password")) password = f.name();
            if (f.name().equals(login)) loginField = f;
        }
        int max = loginField == null ? -1 : loginField.validationMaxLength();
        boolean email = loginField != null
                && (loginField.hasDsl("email") || "email".equalsIgnoreCase(simple(loginField.typeName())));
        String value = email
                ? "email(" + (max > 0 ? Math.min(24, max) : 24) + ")"
                : "text(" + (max > 0 ? Math.min(12, max) : 12) + ")";
        String key = json(p.servedKey().get(0));
        String entity = p.getName();
        d.append(" *\n")
                .append(" * To sign callers in - and have the tests of @access written - write the row of a\n")
                .append(" * caller of a role here, your way (as your sign-up makes ")
                .append(article(entity).trim())
                .append(' ')
                .append(entity)
                .append("); the generated\n")
                .append(" * sign-in then signs it in, and the next run writes the tests. At the end of the\n")
                .append(" * class, where a run's changes to it do not meet yours:\n")
                .append(" *\n")
                .append(" *     ")
                .append(signInRowSignature(kotlin))
                .append(" {\n");
        if (kotlin) {
            d.append(" *         val login = ")
                    .append(value)
                    .append('\n')
                    .append(" *         val id: Any? = TODO() // ")
                    .append(article(entity))
                    .append(entity)
                    .append(" of this role, with this login and password, saved your way\n")
                    .append(" *         return obj(\"")
                    .append(login)
                    .append("\", login, \"")
                    .append(password)
                    .append("\", \"Secret-1\", \"")
                    .append(key)
                    .append("\", id)\n");
        } else {
            d.append(" *         String login = ")
                    .append(value)
                    .append(";\n")
                    .append(" *         Object id = null; // ")
                    .append(article(entity))
                    .append(entity)
                    .append(" of this role, with this login and password, saved your way\n")
                    .append(" *         return obj(\"")
                    .append(login)
                    .append("\", login, \"")
                    .append(password)
                    .append("\", \"Secret-1\", \"")
                    .append(key)
                    .append("\", id);\n");
        }
        d.append(" *     }\n")
                .append(" *\n")
                .append(" * role is the role field's value as a request sends it (null: a caller of no role);\n")
                .append(" * it runs as the application itself (CurrentUser.runAsSystem). Answer the login,\n")
                .append(" * the plain password and the key: signIn() and signIn(role) sign in with them.\n");
    }

    /**
     * The support class's comment. Without a sign-in it says why: the run has
     * no @signin, or its principal cannot be built - with the summary's reason.
     * With tests of @access, how they sign in, and what of it is not tested.
     */
    private static String doc(
            String domainName,
            Settings s,
            boolean guarded,
            boolean system,
            Principal principal,
            String why,
            Access access,
            Privacy privacy,
            Export export,
            Answers answers) {
        StringBuilder d = new StringBuilder();
        d.append("/**\n")
                .append(" * What every contract test of the ")
                .append(domainName)
                .append(" domain goes through (testCode: contract): the\n")
                .append(" * application they start, how each request is sent and signed in, and the checks\n")
                .append(" * they make - by the status and the problem's code, never by message text.\n")
                .append(" *\n")
                .append(" * Written once: yours from here. request(...) is what every request gets added -\n")
                .append(" * nothing as generated; a project that asks every write for a CSRF token adds its\n")
                .append(" * cookie and header there. signIn() is how a test signs in");
        if (!guarded) d.append(" - nobody, as no operation of\n * the domain asks who is calling (@access).\n");
        else if (system && why != null)
            d.append(": the generated sign-in's\n * principal cannot be built (")
                    .append(comment(why))
                    .append("),\n * so the requests run as the application itself (CurrentUser.runAsSystem); sign\n"
                            + " * in your way there and set the session and its cookies.\n");
        else if (system)
            d.append(": the run has no generated\n * sign-in (@signin), so the requests run as the application itself\n"
                    + " * (CurrentUser.runAsSystem); sign in your way there and set the session and its cookies.\n");
        else if (principal.external)
            d.append(": as an administrator, through the\n * generated sign-in of " + principal.entity
                    + " - one newSignInRow(role), yours, makes.\n");
        else
            d.append(": as an administrator, through the\n * generated sign-in of " + principal.entity
                    + ", made for the test as the application itself.\n");
        if (access.callers) {
            d.append(" * The tests of @access sign in callers of their own the same way - signIn(role),\n")
                    .append(" * a principal of a role - and send their requests as them (sentBy).\n");
        } else if (access.declared && principal == null) {
            d.append(" * No test of @access is written: each needs callers signed in through it.\n");
        }
        if (access.signInRow != null) signInRowDoc(d, access.signInRow, s.kotlin);
        if (!access.rows.isEmpty()) {
            d.append(" * The rows the tests need of ")
                    .append(access.rows.size() == 1 ? "an entity are made by " : "some entities are made by ")
                    .append(String.join(", ", access.rows))
                    .append(" - yours, in this class:\n")
                    .append(" * called as the application itself, each answers a row with its key; their fields\n")
                    .append(" * are checked through an update of it, where the API takes one.\n");
        }
        if (!access.skipped.isEmpty()) {
            d.append(" * Not tested of @access, as the build's summary says:\n");
            for (String reason : access.skipped)
                d.append(" *   - ").append(comment(reason)).append('\n');
        }
        if (!access.unowned.isEmpty()) {
            d.append(" * Rows made without their owner (withoutOwner), as the build's summary says:\n");
            for (String[] reason : access.unowned.values())
                d.append(" *   - ").append(comment(reason[0])).append('\n');
        }
        if (privacy.tests) {
            d.append(" * The tests of @Mask and @encrypt read a row back (read), search it (search) and\n")
                    .append(" * update it (put); what a mask makes of the value sent is its own MaskType's\n")
                    .append(" * apply, as the generated update compares it")
                    .append(
                            privacy.stored
                                    ? (s.mongo
                                            ? "; what is stored is read past the\n * application, with MongoTemplate (stored).\n"
                                            : "; what is stored is read past the\n * application, with JdbcTemplate (stored)"
                                                    + (privacy.decrypted
                                                            ? " and decrypted with its key (decrypted).\n"
                                                            : ".\n"))
                                    : ".\n");
            if (privacy.decrypted) {
                d.append(" * An application with an @encrypt field starts only with its keys\n")
                        .append(" * (elasticore.crypto.key, elasticore.crypto.index-key): give the tests theirs -\n")
                        .append(" * an environment variable, never the repository.\n");
            }
        }
        if (!privacy.skipped.isEmpty()) {
            d.append(" * Not tested of @Mask and @encrypt, as the build's summary says:\n");
            for (String reason : privacy.skipped)
                d.append(" *   - ").append(comment(reason)).append('\n');
        }
        exportDoc(d, export);
        answerDoc(d, answers);
        d.append(" *\n")
                .append(" * Every test class extends this one, so all of them start the same application and\n")
                .append(" * Spring keeps one context for the suite");
        if (s.mongo) {
            d.append(". The tests run on the MongoDB server\n * " + MONGO_URI + " names (mongodb://host:port) and are"
                    + " skipped without it; each\n * test's rows are its own, with unique values.\n");
        } else {
            d.append("; each test's rows are rolled back.\n");
        }
        if (!s.mongo) {
            d.append(" * The tests write an in-memory H2 of their own, whatever the application's\n")
                    .append(" * datasource is - the properties below")
                    .append(
                            s.mybatis
                                    ? "; the schema is the application's (spring.sql.init, Flyway).\n"
                                    : ", Hibernate making the tables.\n")
                    .append(" * Change them here to test on another database.\n");
        }
        d.append(" * The project's test classpath needs spring-boot-starter-test");
        d.append(s.mongo ? ".\n" : " and H2.\n");
        d.append(" */\n");
        return d.toString();
    }

    /**
     * Text safe inside a Java or Kotlin block comment: a reason may quote a
     * pattern, whose * / would end the comment, whose / * would open one in
     * Kotlin (they nest there), and whose backslash-u Java reads as a
     * character before it reads the comment - every backslash is doubled, so
     * none starts one, however many stand before a u.
     */
    static String comment(String text) {
        return text.replace("*/", "* /").replace("/*", "/ *").replace("\\", "\\\\");
    }

    /**
     * The @SpringBootTest of the support class: the application, when the
     * build names it, and - over JPA and MyBatis - the in-memory H2 the
     * tests write, whatever datasource the application's own properties
     * name. Plain properties, so it compiles on Spring Boot 3 and 4 with
     * spring-boot-starter-test alone.
     */
    static String springBootTest(Settings s, Lang lang) {
        List<String> properties = new ArrayList<String>();
        if (!s.mongo) {
            properties.add("spring.datasource.url=jdbc:h2:mem:elasticore-contract-${random.uuid};DB_CLOSE_DELAY=-1");
            properties.add("spring.datasource.driver-class-name=org.h2.Driver");
            properties.add("spring.datasource.username=sa");
            properties.add("spring.datasource.password=");
            if (!s.mybatis) {
                // Hibernate makes the tables; a migration written for another database would not run here.
                properties.add("spring.jpa.hibernate.ddl-auto=create-drop");
                properties.add("spring.jpa.database-platform=org.hibernate.dialect.H2Dialect");
                properties.add("spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect");
                properties.add("spring.flyway.enabled=false");
                properties.add("spring.liquibase.enabled=false");
            }
        }
        List<String> args = new ArrayList<String>();
        if (s.application != null) {
            args.add(
                    lang.kotlin ? "classes = [" + s.application + "::class]" : "classes = " + s.application + ".class");
        }
        if (!properties.isEmpty()) {
            StringBuilder p = new StringBuilder(lang.kotlin ? "properties = [\n" : "properties = {\n");
            for (int i = 0; i < properties.size(); i++) {
                p.append(lang.kotlin ? "        " : "            ").append(lang.string(properties.get(i)));
                p.append(i < properties.size() - 1 ? ",\n" : "\n");
            }
            p.append(lang.kotlin ? "    ]" : "        }");
            args.add(p.toString());
        }
        if (args.isEmpty()) return "@SpringBootTest\n";
        StringBuilder a = new StringBuilder("@SpringBootTest(\n");
        for (int i = 0; i < args.size(); i++) {
            a.append(lang.kotlin ? "    " : "        ").append(args.get(i)).append(i < args.size() - 1 ? ",\n" : ")\n");
        }
        return a.toString();
    }

    private static String javaSupport(
            String pkg,
            String name,
            String domainName,
            Settings s,
            String mockMvc,
            boolean guarded,
            boolean system,
            Principal principal,
            boolean tx,
            String why,
            Access access,
            Privacy privacy,
            Export export,
            Answers answers) {
        Lang lang = new Lang(false);
        StringBuilder j = new StringBuilder();
        j.append(OWNED).append('\n').append("package ").append(pkg).append(";\n\n");
        j.append("import com.jayway.jsonpath.JsonPath;\n");
        if (guarded) j.append("import io.elasticore.springboot3.security.CurrentUser;\n");
        j.append("import jakarta.servlet.http.Cookie;\n");
        j.append("import org.junit.jupiter.api.Assertions;\n").append("import org.junit.jupiter.api.Assumptions;\n");
        if (s.mongo) j.append("import org.junit.jupiter.api.BeforeAll;\n");
        j.append("import org.springframework.beans.factory.annotation.Autowired;\n")
                .append("import ")
                .append(mockMvc)
                .append(";\n")
                .append("import org.springframework.boot.test.context.SpringBootTest;\n")
                .append("import org.springframework.http.MediaType;\n")
                .append("import org.springframework.mock.web.MockHttpSession;\n");
        if (s.mongo) {
            j.append("import org.springframework.test.context.DynamicPropertyRegistry;\n")
                    .append("import org.springframework.test.context.DynamicPropertySource;\n");
        }
        j.append("import org.springframework.test.web.servlet.MockMvc;\n")
                .append("import org.springframework.test.web.servlet.MvcResult;\n")
                .append("import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;\n")
                .append("import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;\n");
        if (tx) j.append("import org.springframework.transaction.annotation.Transactional;\n");
        j.append("\n")
                .append("import java.math.BigDecimal;\n")
                .append("import java.nio.charset.StandardCharsets;\n")
                .append("import java.util.ArrayList;\n")
                .append("import java.util.Arrays;\n")
                .append("import java.util.Collection;\n")
                .append("import java.util.LinkedHashMap;\n")
                .append("import java.util.List;\n")
                .append("import java.util.Map;\n")
                .append("import java.util.concurrent.ThreadLocalRandom;\n")
                .append("import java.util.concurrent.atomic.AtomicLong;\n\n");
        j.append(doc(domainName, s, guarded, system, principal, why, access, privacy, export, answers));
        j.append(springBootTest(s, lang));
        j.append("@AutoConfigureMockMvc\n");
        if (tx) j.append("@Transactional\n");
        j.append("public abstract class ").append(name).append(" {\n\n");
        j.append("    /** A test's values are its own (logins, unique fields): each run starts somewhere new. */\n")
                .append(
                        "    private static final AtomicLong SEQUENCE = new AtomicLong(ThreadLocalRandom.current().nextLong(1L << 30));\n\n");
        if (principal != null) {
            j.append("    private static final String ")
                    .append(principal.constant)
                    .append(" = ")
                    .append(lang.string(principal.path))
                    .append(";\n\n");
        }
        j.append("    @Autowired\n")
                .append("    protected MockMvc mvc;\n\n")
                .append("    /** The session signIn() opened, sent with every request after it; null for none. */\n")
                .append("    protected MockHttpSession session;\n\n")
                .append(SESSION_COOKIES_DOC)
                .append("    protected Cookie[] cookies = new Cookie[0];\n\n")
                .append("    private boolean signedIn;\n\n");
        if (privacy.stored) {
            if (s.mongo) {
                j.append("    /** What the tests of @Mask read past the application: the documents as stored. */\n")
                        .append("    @Autowired\n")
                        .append("    protected org.springframework.data.mongodb.core.MongoTemplate mongo;\n\n");
            } else {
                j.append(
                                "    /** What the tests of @Mask and @encrypt read past the application: the columns as stored. */\n")
                        .append("    @Autowired\n")
                        .append("    protected org.springframework.jdbc.core.JdbcTemplate jdbc;\n\n");
                if (!s.mybatis) {
                    j.append(
                                    "    /** Written to the database before a column is read: the test's transaction holds the rest. */\n")
                            .append("    @Autowired\n")
                            .append("    protected jakarta.persistence.EntityManager entityManager;\n\n");
                }
            }
        }
        if (export.tests) {
            j.append(
                            "    /** Where the tests of the export set elasticore.export.max-rows for one request (exportAtMost). */\n")
                    .append("    @Autowired\n")
                    .append("    protected org.springframework.core.env.ConfigurableEnvironment environment;\n\n");
        }
        if (s.mongo) {
            j.append("    /** The tests run on the MongoDB server " + MONGO_URI
                            + " names; without one they are skipped. */\n")
                    .append("    @BeforeAll\n")
                    .append("    static void mongoServer() {\n")
                    .append("        Assumptions.assumeTrue(System.getenv(\"" + MONGO_URI + "\") != null,\n")
                    .append("                \"" + MONGO_URI + " names no MongoDB server (mongodb://host:port)\");\n")
                    .append("    }\n\n")
                    .append("    @DynamicPropertySource\n")
                    .append("    static void mongo(DynamicPropertyRegistry registry) {\n")
                    .append("        String server = System.getenv(\"" + MONGO_URI + "\");\n")
                    .append("        if (server == null) return;\n")
                    .append(
                            "        String uri = (server.endsWith(\"/\") ? server : server + \"/\") + \"elasticore_contract\";\n")
                    .append("        registry.add(\"spring.data.mongodb.uri\", () -> uri);\n")
                    .append("        registry.add(\"spring.mongodb.uri\", () -> uri);\n")
                    .append("        registry.add(\"spring.data.mongodb.database\", () -> \"elasticore_contract\");\n")
                    .append("        registry.add(\"spring.mongodb.database\", () -> \"elasticore_contract\");\n")
                    .append("    }\n\n");
        }
        j.append("    /**\n")
                .append("     * What every request gets added: nothing, as generated. Add the application's\n")
                .append("     * CSRF cookie and header here, say.\n")
                .append("     */\n")
                .append(
                        "    protected MockHttpServletRequestBuilder request(MockHttpServletRequestBuilder builder) {\n")
                .append("        return builder;\n")
                .append("    }\n\n");
        if (principal != null && principal.external) {
            j.append(javaSignInRow(principal, lang));
        } else if (principal != null) {
            j.append("    /**\n")
                    .append("     * Signs in before a test's first request: as an administrator, through the\n")
                    .append("     * generated sign-in - ")
                    .append(article(principal.entity))
                    .append(principal.entity)
                    .append(" made for the test as the application itself\n")
                    .append("     * (CurrentUser.runAsSystem). The tests check what the model declares, not who\n")
                    .append("     * may ask; sign in your way here if the application does.\n")
                    .append("     */\n")
                    .append("    protected void signIn() throws Exception {\n")
                    .append("        Map<String, Object> principal = ")
                    .append(principal.body)
                    .append(";\n");
            if (principal.role != null) {
                j.append("        principal.put(")
                        .append(lang.string(principal.role))
                        .append(", ")
                        .append(lang.string(principal.roleValue))
                        .append(");\n");
            }
            j.append("        MvcResult made = asSystem(MockMvcRequestBuilders.post(")
                    .append(principal.constant)
                    .append(")\n")
                    .append("                .contentType(MediaType.APPLICATION_JSON).content(json(principal)));\n")
                    .append(
                            "        Assertions.assertTrue(ok(made), () -> \"the administrator to sign in as was not made: \" + answer(made));\n")
                    .append("        MvcResult in = mvc.perform(request(MockMvcRequestBuilders.post(")
                    .append(principal.constant)
                    .append(" + \"/signin\")\n")
                    .append(
                            "                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                    .append("                .content(json(obj(")
                    .append(lang.string(principal.login))
                    .append(", principal.get(")
                    .append(lang.string(principal.login))
                    .append("), ")
                    .append(lang.string(principal.password))
                    .append(", principal.get(")
                    .append(lang.string(principal.password))
                    .append(")))))).andReturn();\n")
                    .append(
                            "        Assertions.assertTrue(ok(in), () -> \"the generated sign-in refused the administrator: \" + answer(in));\n")
                    .append("        session = (MockHttpSession) in.getRequest().getSession(false);\n")
                    .append("        cookies = in.getResponse().getCookies();\n")
                    .append("    }\n\n");
        } else {
            j.append("    /** Signs in before a test's first request: ")
                    .append(
                            guarded
                                    ? "nobody - the requests run as the application itself."
                                    : "nobody, as nothing asks who is calling.")
                    .append(" */\n")
                    .append("    protected void signIn() throws Exception {\n")
                    .append("    }\n\n");
        }
        j.append(
                        "    /** Sends a request as every contract test does: JSON, signed in, with what request(...) adds. */\n")
                .append("    protected MvcResult perform(MockHttpServletRequestBuilder builder) throws Exception {\n")
                .append("        if (!signedIn) {\n")
                .append("            signedIn = true;\n")
                .append("            signIn();\n")
                .append("        }\n")
                .append("        builder.accept(MediaType.APPLICATION_JSON);\n")
                .append("        if (session != null) builder.session(session);\n")
                .append("        if (cookies.length > 0) builder.cookie(cookies);\n");
        if (system) j.append("        if (session == null && cookies.length == 0) return asSystem(builder);\n");
        j.append("        return mvc.perform(request(builder)).andReturn();\n").append("    }\n\n");
        if (guarded) {
            j.append("    /** The request as the application itself: every @access check passes. */\n")
                    .append(
                            "    protected MvcResult asSystem(MockHttpServletRequestBuilder builder) throws Exception {\n")
                    .append("        Exception[] failure = new Exception[1];\n")
                    .append("        MvcResult result = CurrentUser.callAsSystem(() -> {\n")
                    .append("            try {\n")
                    .append(
                            "                return mvc.perform(request(builder.accept(MediaType.APPLICATION_JSON))).andReturn();\n")
                    .append("            } catch (Exception e) {\n")
                    .append("                failure[0] = e;\n")
                    .append("                return null;\n")
                    .append("            }\n")
                    .append("        });\n")
                    .append(
                            access.unowned.isEmpty()
                                    ? "        if (failure[0] != null) throw failure[0];\n"
                                    : "        if (failure[0] != null) {\n"
                                            + "            thrownWithoutOwner(builder, failure[0]);\n"
                                            + "            throw failure[0];\n"
                                            + "        }\n")
                    .append("        return result;\n")
                    .append("    }\n\n");
        }
        if (access.callers && principal != null)
            j.append(javaCallers(principal, lang, access.system, tx, answers.signIn));
        if (privacy.tests) j.append(javaPrivacy(s, privacy));
        else if (answers.reads) j.append(JAVA_READS);
        else if (privacy.puts) j.append(JAVA_PUT);
        if (answers.tests) j.append(JAVA_ANSWERS);
        if (export.tests) j.append(JAVA_EXPORT);
        if (export.tests && export.masked) j.append(JAVA_EXPORT_MASKED);
        if (export.tests && export.access) j.append(JAVA_EXPORT_ACCESS);
        j.append(access.unowned.isEmpty() ? JAVA_HELPERS : javaWithoutOwner(access.unowned, lang));
        j.append("}\n");
        return j.toString();
    }

    /** The text with that part replaced once; a part the text does not hold is a fault of this class. */
    static String replacedOnce(String text, String part, String with) {
        int at = text.indexOf(part);
        if (at < 0 || text.indexOf(part, at + 1) >= 0)
            throw new IllegalStateException("not found once in the helpers: " + part);
        return text.substring(0, at) + with + text.substring(at + part.length());
    }

    /** What the check of a row made without its owner says, and the paths it is asked of. */
    private static final String WITHOUT_OWNER_DOC = ""
            + "    /**\n"
            + "     * A 5xx answer on a row made without its owner aborts the test with the reason: nobody is\n"
            + "     * signed in, so the application itself makes the rows, and the server sets no @owner - the\n"
            + "     * application's own code may need it. Any other answer is checked as ever: a refusal where\n"
            + "     * the move is allowed, or a 2xx where it is refused, still fails.\n"
            + "     */\n";

    /** Why the rows of a request's path are made without their owner (Java, Kotlin): the entity and its @owner, or null. */
    private static String rowsWithoutOwner(Map<String, String[]> unowned, Lang lang) {
        StringBuilder j = new StringBuilder();
        j.append(
                        "    /** The entity and @owner of the rows this path is of, where they are made without their owner; else null. */\n")
                .append(
                        lang.kotlin
                                // Spring 7 says that a request may have no path, and Kotlin holds it to that.
                                ? "    private fun rowsWithoutOwner(path: String?): String? {\n        if (path == null) return null\n"
                                : "    private String rowsWithoutOwner(String path) {\n");
        for (Map.Entry<String, String[]> en : unowned.entrySet()) {
            j.append(lang.kotlin ? "        if (path == " : "        if (path.equals(")
                    .append(lang.string(en.getKey()))
                    .append(lang.kotlin ? " || path.startsWith(" : ") || path.startsWith(")
                    .append(lang.string(en.getKey() + "/"))
                    .append(")) return ")
                    .append(lang.string(en.getValue()[1]))
                    .append(lang.kotlin ? "\n" : ";\n");
        }
        j.append(lang.kotlin ? "        return null\n" : "        return null;\n")
                .append("    }\n\n");
        return j.toString();
    }

    /** The helpers (Java), the 5xx answers on a row made without its owner aborting the test (withoutOwner). */
    private static String javaWithoutOwner(Map<String, String[]> unowned, Lang lang) {
        StringBuilder j = new StringBuilder(WITHOUT_OWNER_DOC);
        j.append("    protected void withoutOwner(MvcResult result, String what) {\n")
                .append("        if (result.getResponse().getStatus() < 500) return;\n")
                .append("        String owner = rowsWithoutOwner(result.getRequest().getRequestURI());\n")
                .append(
                        "        if (owner != null) skip(what + \" failed on a row made without its owner (\" + owner + \" - nobody is signed in): \" + answer(result));\n")
                .append("    }\n\n")
                .append(
                        "    /** As withoutOwner: what the application let out of the request - a 5xx on a server - on such a row. */\n")
                .append(
                        "    private void thrownWithoutOwner(MockHttpServletRequestBuilder builder, Exception failure) {\n")
                .append("        if (!(failure instanceof jakarta.servlet.ServletException)) return;\n")
                .append(
                        "        String owner = rowsWithoutOwner(builder.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI());\n")
                .append(
                        "        if (owner != null) skip(\"the request failed on a row made without its owner (\" + owner + \" - nobody is signed in): \" + failure);\n")
                .append("    }\n\n");
        j.append(rowsWithoutOwner(unowned, lang));
        String helpers = replacedOnce(
                JAVA_HELPERS,
                "    private void succeeded(MvcResult result, String what) throws Exception {\n"
                        + "        if (ok(result)) return;\n",
                "    private void succeeded(MvcResult result, String what) throws Exception {\n"
                        + "        if (ok(result)) return;\n"
                        + "        withoutOwner(result, what);\n");
        helpers = replacedOnce(
                helpers,
                "    protected void assertRefused(MvcResult result, int status, String code) throws Exception {\n",
                "    protected void assertRefused(MvcResult result, int status, String code) throws Exception {\n"
                        + "        withoutOwner(result, \"the request refused\");\n");
        return j.append(helpers).toString();
    }

    /** The helpers (Kotlin), as javaWithoutOwner. */
    private static String kotlinWithoutOwner(Map<String, String[]> unowned, Lang lang) {
        StringBuilder k = new StringBuilder(WITHOUT_OWNER_DOC);
        k.append("    protected fun withoutOwner(result: MvcResult, what: String) {\n")
                .append("        if (result.response.status < 500) return\n")
                .append("        val owner = rowsWithoutOwner(result.request.requestURI) ?: return\n")
                .append(
                        "        skip(\"$what failed on a row made without its owner ($owner - nobody is signed in): \" + answer(result))\n")
                .append("    }\n\n")
                .append(
                        "    /** As withoutOwner: what the application let out of the request - a 5xx on a server - on such a row. */\n")
                .append(
                        "    private fun thrownWithoutOwner(builder: MockHttpServletRequestBuilder, failure: Exception) {\n")
                .append(
                        "        val owner = rowsWithoutOwner(builder.buildRequest(org.springframework.mock.web.MockServletContext()).requestURI) ?: return\n")
                .append(
                        "        skip(\"the request failed on a row made without its owner ($owner - nobody is signed in): $failure\")\n")
                .append("    }\n\n");
        k.append(rowsWithoutOwner(unowned, lang));
        String helpers = replacedOnce(
                KOTLIN_HELPERS,
                "    private fun succeeded(result: MvcResult, what: String) {\n" + "        if (ok(result)) return\n",
                "    private fun succeeded(result: MvcResult, what: String) {\n"
                        + "        if (ok(result)) return\n"
                        + "        withoutOwner(result, what)\n");
        helpers = replacedOnce(
                helpers,
                "    protected fun assertRefused(result: MvcResult, status: Int, expected: String) {\n",
                "    protected fun assertRefused(result: MvcResult, status: Int, expected: String) {\n"
                        + "        withoutOwner(result, \"the request refused\")\n");
        return k.append(helpers).toString();
    }

    /**
     * signIn() where the project makes its callers (Java): the row newSignInRow(role) makes - as the
     * application itself - signed in through the generated sign-in; and the call of newSignInRow itself,
     * which checks the row answers what the sign-in and the tests read of it.
     */
    private static String javaSignInRow(Principal p, Lang lang) {
        StringBuilder j = new StringBuilder();
        j.append("    /**\n")
                .append("     * Signs in before a test's first request: as an administrator, through the\n")
                .append("     * generated sign-in - ")
                .append(article(p.entity))
                .append(p.entity)
                .append(" newSignInRow(role) makes, yours. The tests check what the\n")
                .append("     * model declares, not who may ask; sign in your way here if the application does.\n")
                .append("     */\n")
                .append("    protected void signIn() throws Exception {\n")
                .append("        Map<String, Object> principal = signInRow(")
                .append(p.roleValue == null ? "null" : lang.string(p.roleValue))
                .append(");\n")
                .append("        MvcResult in = mvc.perform(request(MockMvcRequestBuilders.post(")
                .append(p.constant)
                .append(" + \"/signin\")\n")
                .append("                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                .append("                .content(json(obj(")
                .append(lang.string(p.login))
                .append(", principal.get(")
                .append(lang.string(p.login))
                .append("), ")
                .append(lang.string(p.password))
                .append(", principal.get(")
                .append(lang.string(p.password))
                .append(")))))).andReturn();\n")
                .append(
                        "        Assertions.assertTrue(ok(in), () -> \"the generated sign-in refused the administrator newSignInRow made: \" + answer(in));\n")
                .append("        session = (MockHttpSession) in.getRequest().getSession(false);\n")
                .append("        cookies = in.getResponse().getCookies();\n")
                .append("    }\n\n");
        j.append("    /**\n")
                .append("     * The row of a caller of this role - the role as a request sends it, null for none -\n")
                .append("     * made by newSignInRow, yours, as the application itself (CurrentUser.runAsSystem):\n")
                .append("     * its login and plain password to sign in with, and its key.\n")
                .append("     */\n")
                .append("    private Map<String, Object> signInRow(String role) throws Exception {\n")
                .append("        Exception[] failure = new Exception[1];\n")
                .append("        Map<String, Object> row = CurrentUser.callAsSystem(() -> {\n")
                .append("            try {\n")
                .append("                return newSignInRow(role);\n")
                .append("            } catch (Exception e) {\n")
                .append("                failure[0] = e;\n")
                .append("                return null;\n")
                .append("            }\n")
                .append("        });\n")
                .append("        if (failure[0] != null) throw failure[0];\n")
                .append(
                        "        Assertions.assertNotNull(row, () -> \"newSignInRow(\" + role + \") answered no row\");\n")
                .append("        for (String field : Arrays.asList(")
                .append(lang.string(p.login))
                .append(", ")
                .append(lang.string(p.password))
                .append(", ")
                .append(lang.string(p.key))
                .append(")) {\n")
                .append(
                        "            Assertions.assertNotNull(row.get(field), () -> \"newSignInRow(\" + role + \") answered no \" + field + \": \" + row);\n")
                .append("        }\n")
                .append("        return row;\n")
                .append("    }\n\n");
        return j.toString();
    }

    /**
     * What the tests of @access send their requests with (Java): a principal of a
     * role signed in as signIn() signs in the administrator, the request as it or
     * as a visitor, and the checks of what @access answers.
     */
    private static String javaCallers(Principal p, Lang lang, boolean system, boolean tx, boolean signInAnswer) {
        StringBuilder j = new StringBuilder();
        j.append("    // ---- the callers of the @access tests\n\n")
                .append(
                        "    /** Whom a test of @access sends a request as: a principal signIn(role) made, and the session it opened. */\n")
                .append("    protected static final class Caller {\n")
                .append("        /** The principal's key: what the @owner of a row of theirs holds. */\n")
                .append("        public final Object id;\n")
                .append("        public final MockHttpSession session;\n")
                .append(
                        "        /** The cookies its sign-in answered with: Spring Session's SESSION names its session. */\n")
                .append("        public final Cookie[] cookies;\n\n")
                .append("        public Caller(Object id, MockHttpSession session) {\n")
                .append("            this(id, session, new Cookie[0]);\n")
                .append("        }\n\n")
                .append("        public Caller(Object id, MockHttpSession session, Cookie[] cookies) {\n")
                .append("            this.id = id;\n")
                .append("            this.session = session;\n")
                .append("            this.cookies = cookies;\n")
                .append("        }\n")
                .append("    }\n\n");
        if (p.external) {
            j.append("    /**\n")
                    .append("     * Signs in a principal of its own for a test of @access: ")
                    .append(article(p.entity))
                    .append(p.entity)
                    .append(" of this role\n")
                    .append("     * newSignInRow(role) makes, yours, signed in through the generated sign-in, as\n")
                    .append(
                            "     * signIn() signs in the administrator. Sign in your way here if the application does.\n")
                    .append("     */\n")
                    .append("    protected Caller signIn(String role) throws Exception {\n")
                    .append("        Map<String, Object> principal = signInRow(role);\n")
                    .append("        MvcResult in = mvc.perform(request(MockMvcRequestBuilders.post(")
                    .append(p.constant)
                    .append(" + \"/signin\")\n")
                    .append(
                            "                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                    .append("                .content(json(obj(")
                    .append(lang.string(p.login))
                    .append(", principal.get(")
                    .append(lang.string(p.login))
                    .append("), ")
                    .append(lang.string(p.password))
                    .append(", principal.get(")
                    .append(lang.string(p.password))
                    .append(")))))).andReturn();\n")
                    .append(
                            "        Assertions.assertTrue(ok(in), () -> \"the generated sign-in refused the principal newSignInRow made: \" + answer(in));\n")
                    .append("        return new Caller(principal.get(")
                    .append(lang.string(p.key))
                    .append("), (MockHttpSession) in.getRequest().getSession(false), in.getResponse().getCookies());\n")
                    .append("    }\n\n");
            if (signInAnswer) {
                j.append(SIGN_IN_ANSWER_DOC)
                        .append("    protected MvcResult signInAnswer(String role) throws Exception {\n")
                        .append("        Map<String, Object> principal = signInRow(role);\n")
                        .append("        return ")
                        .append(signInRequest(p, lang))
                        .append(";\n")
                        .append("    }\n\n");
            }
            j.append(JAVA_CALLER_HELPERS).append(javaReadBack(tx));
            if (system) j.append(JAVA_SYSTEM_ROWS);
            return j.toString();
        }
        j.append("    /**\n")
                .append("     * Signs in a principal of its own for a test of @access: ")
                .append(article(p.entity))
                .append(p.entity)
                .append(" made as the\n")
                .append("     * application itself (CurrentUser.runAsSystem) with this role")
                .append(p.role == null ? " - it has none to set -" : ", as its " + p.role + " sends it,")
                .append("\n")
                .append("     * and signed in through the generated sign-in, as signIn() signs in the administrator.\n")
                .append("     * Sign in your way here if the application does.\n")
                .append("     */\n")
                .append("    protected Caller signIn(String role) throws Exception {\n")
                .append("        Map<String, Object> principal = ")
                .append(p.body)
                .append(";\n");
        if (p.role != null) {
            j.append("        if (role != null) principal.put(")
                    .append(lang.string(p.role))
                    .append(", role);\n");
        }
        j.append("        MvcResult made = asSystem(MockMvcRequestBuilders.post(")
                .append(p.constant)
                .append(")\n")
                .append("                .contentType(MediaType.APPLICATION_JSON).content(json(principal)));\n")
                .append(
                        "        Assertions.assertTrue(ok(made), () -> \"the principal to sign in as was not made: \" + answer(made));\n")
                .append("        MvcResult in = mvc.perform(request(MockMvcRequestBuilders.post(")
                .append(p.constant)
                .append(" + \"/signin\")\n")
                .append("                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                .append("                .content(json(obj(")
                .append(lang.string(p.login))
                .append(", principal.get(")
                .append(lang.string(p.login))
                .append("), ")
                .append(lang.string(p.password))
                .append(", principal.get(")
                .append(lang.string(p.password))
                .append(")))))).andReturn();\n")
                .append(
                        "        Assertions.assertTrue(ok(in), () -> \"the generated sign-in refused the principal: \" + answer(in));\n")
                .append("        return new Caller(value(made, ")
                .append(lang.string(p.key))
                .append("), (MockHttpSession) in.getRequest().getSession(false), in.getResponse().getCookies());\n")
                .append("    }\n\n");
        if (signInAnswer) {
            j.append(SIGN_IN_ANSWER_DOC)
                    .append("    protected MvcResult signInAnswer(String role) throws Exception {\n")
                    .append("        Map<String, Object> principal = ")
                    .append(p.body)
                    .append(";\n");
            if (p.role != null) {
                j.append("        if (role != null) principal.put(")
                        .append(lang.string(p.role))
                        .append(", role);\n");
            }
            j.append("        MvcResult made = asSystem(MockMvcRequestBuilders.post(")
                    .append(p.constant)
                    .append(")\n")
                    .append("                .contentType(MediaType.APPLICATION_JSON).content(json(principal)));\n")
                    .append(
                            "        Assertions.assertTrue(ok(made), () -> \"the principal to sign in as was not made: \" + answer(made));\n")
                    .append("        return ")
                    .append(signInRequest(p, lang))
                    .append(";\n")
                    .append("    }\n\n");
        }
        j.append(JAVA_CALLER_HELPERS).append(javaReadBack(tx));
        if (system) j.append(JAVA_SYSTEM_ROWS);
        return j.toString();
    }

    /** What signInAnswer says of itself (Java, Kotlin). */
    private static final String SIGN_IN_ANSWER_DOC =
            "    /** The answer of the generated sign-in to a principal made as signIn(role) makes it. */\n";

    /** The generated sign-in with the principal's login and password, as signIn(role) sends it: its answer. */
    private static String signInRequest(Principal p, Lang lang) {
        String indent = lang.kotlin ? "            " : "                ";
        String login = lang.string(p.login);
        String password = lang.string(p.password);
        String get = lang.kotlin ? "principal[%s]" : "principal.get(%s)";
        return "mvc.perform(request(MockMvcRequestBuilders.post(" + p.constant + " + \"/signin\")\n" + indent
                + ".contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n" + indent
                + ".content(json(obj(" + login + ", " + String.format(get, login) + ", " + password + ", "
                + String.format(get, password) + "))))).andReturn()";
    }

    /** The requests and checks of the @access tests (Java). */
    private static final String JAVA_CALLER_HELPERS = ""
            + "    /** The request as this caller - or as a visitor, for null: with what request(...) adds, and no other session. */\n"
            + "    protected MvcResult sentBy(Caller caller, MockHttpServletRequestBuilder builder) throws Exception {\n"
            + "        builder.accept(MediaType.APPLICATION_JSON);\n"
            + "        if (caller != null && caller.session != null) builder.session(caller.session);\n"
            + "        if (caller != null && caller.cookies.length > 0) builder.cookie(caller.cookies);\n"
            + "        return mvc.perform(request(builder)).andReturn();\n"
            + "    }\n"
            + "\n"
            + "    protected MockHttpServletRequestBuilder reading(String path, Object id) {\n"
            + "        return MockMvcRequestBuilders.get(path + \"/\" + id);\n"
            + "    }\n"
            + "\n"
            + "    protected MockHttpServletRequestBuilder searching(String path, Object body) {\n"
            + "        return MockMvcRequestBuilders.post(path + \"/search\").contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "    }\n"
            + "\n"
            + "    protected MockHttpServletRequestBuilder creating(String path, Object body) {\n"
            + "        return MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "    }\n"
            + "\n"
            + "    /** An update of the row the body names by its key: a let-in case sends the key alone, a refused one the model's row where the model makes the rows. */\n"
            + "    protected MockHttpServletRequestBuilder updating(String path, Object body) {\n"
            + "        return MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "    }\n"
            + "\n"
            + "    protected MockHttpServletRequestBuilder deleting(String path, Object id) {\n"
            + "        return MockMvcRequestBuilders.delete(path + \"/\" + id);\n"
            + "    }\n"
            + "\n"
            + "    /** PUT path/batch: a list of the rows to update, each named by its key. */\n"
            + "    protected MockHttpServletRequestBuilder batchUpdating(String path, Object body) {\n"
            + "        return MockMvcRequestBuilders.put(path + \"/batch\").contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "    }\n"
            + "\n"
            + "    /** POST path/delete: a list of the keys of the rows to delete, each as an object. */\n"
            + "    protected MockHttpServletRequestBuilder batchDeleting(String path, Object body) {\n"
            + "        return MockMvcRequestBuilders.post(path + \"/delete\").contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "    }\n"
            + "\n"
            + "    protected MockHttpServletRequestBuilder commanding(String path, Object id, String command, Object body) {\n"
            + "        MockHttpServletRequestBuilder builder = MockMvcRequestBuilders.post(path + \"/\" + id + \"/\" + command);\n"
            + "        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "        return builder;\n"
            + "    }\n"
            + "\n"
            + "    /** A row this caller makes, and its key: let in (assertAllowed says how it fails or is aborted). */\n"
            + "    protected Object createdIdBy(Caller caller, String path, Object body, String key) throws Exception {\n"
            + "        MvcResult made = sentBy(caller, creating(path, body));\n"
            + "        assertAllowed(made);\n"
            + "        Object id = value(made, key);\n"
            + "        Assertions.assertNotNull(id, () -> \"POST \" + path + \" answered no \" + key + \": \" + answer(made));\n"
            + "        return id;\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * Let in: 2xx. Refused as @access refuses - 401, 403, or 404 not-found for a row the caller\n"
            + "     * may not see - or failed (5xx), the test fails; refused by another rule of the\n"
            + "     * application's own (a reference to a row it needs, say), it is aborted with the reason, as\n"
            + "     * succeeded says.\n"
            + "     */\n"
            + "    protected void assertAllowed(MvcResult result) throws Exception {\n"
            + "        int status = result.getResponse().getStatus();\n"
            + "        String code = code(result);\n"
            + "        if (status == 401 || status == 403 || (status == 404 && (code == null || \"not-found\".equals(code)))) {\n"
            + "            Assertions.fail(\"let in by @access, and refused: \" + answer(result));\n"
            + "        }\n"
            + "        succeeded(result, \"the request\");\n"
            + "    }\n"
            + "\n"
            + "    /** Refused by @access: this status, and this problem code where the answer carries one. */\n"
            + "    protected void assertDenied(MvcResult result, int status, String code) throws Exception {\n"
            + "        Assertions.assertEquals(status, result.getResponse().getStatus(), () -> \"expected \" + status + \" \" + code + \": \" + answer(result));\n"
            + "        String sent = code(result);\n"
            + "        if (sent != null) Assertions.assertEquals(code, sent, () -> answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The search let the caller in, and its answer holds the row of this key. */\n"
            + "    protected void assertFinds(MvcResult result, String key, Object id) throws Exception {\n"
            + "        assertAllowed(result);\n"
            + "        Assertions.assertTrue(keysOf(result, key).contains(String.valueOf(id)), () -> \"the search does not hold \" + key + \" \" + id + \": \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The search let the caller in, and its answer does not hold the row of this key. */\n"
            + "    protected void assertMisses(MvcResult result, String key, Object id) throws Exception {\n"
            + "        assertAllowed(result);\n"
            + "        Assertions.assertFalse(keysOf(result, key).contains(String.valueOf(id)), () -> \"the search holds \" + key + \" \" + id + \": \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The keys of the rows a search answered: those of its page, or of the list it is. */\n"
            + "    protected List<String> keysOf(MvcResult result, String key) {\n"
            + "        Object rows;\n"
            + "        try {\n"
            + "            rows = JsonPath.read(body(result), \"$.content\");\n"
            + "        } catch (RuntimeException notAPage) {\n"
            + "            rows = null;\n"
            + "        }\n"
            + "        if (!(rows instanceof List)) {\n"
            + "            try {\n"
            + "                rows = JsonPath.read(body(result), \"$\");\n"
            + "            } catch (RuntimeException notAList) {\n"
            + "                rows = null;\n"
            + "            }\n"
            + "        }\n"
            + "        List<String> keys = new ArrayList<>();\n"
            + "        if (rows instanceof List) {\n"
            + "            for (Object row : (List<?>) rows) {\n"
            + "                if (row instanceof Map) keys.add(String.valueOf(((Map<?, ?>) row).get(key)));\n"
            + "            }\n"
            + "        }\n"
            + "        return keys;\n"
            + "    }\n"
            + "\n";

    /**
     * What the read-back of a refused write says of itself: the test claims that the access check comes before
     * any write. Under JPA and MyBatis the support class is @Transactional, so the refused request and the read
     * share one transaction, rolled back at the end - the read also sees a write that production would roll back
     * with the refusal. Under JPA the read shares the persistence context too: it sees a change made before the
     * refusal, flushed or not, except one made inside the generated try of an update or a command and not yet
     * flushed - the service's catch reads that row again (RefusedWrite.discard) first, the case it exists for.
     * Over MongoDB there is no such transaction.
     */
    private static String readBackDoc(boolean tx) {
        return tx
                ? "     * A refused write is read back to claim that the access check comes before any write. Being @Transactional,\n"
                        + "     * this class makes the refused request and the read share the test's transaction, rolled back at the end:\n"
                        + "     * the read also sees a write that production would roll back with the refusal. Under JPA it shares the\n"
                        + "     * persistence context too, so it sees a change made before the refusal, flushed or not - except one made\n"
                        + "     * inside the generated try of an update or a command and not yet flushed: the service's catch reads that\n"
                        + "     * row again (RefusedWrite.discard) before the read, the case it exists for, and the test passes. A change\n"
                        + "     * made outside that try (a delete, the mapping moved before it), a flushed JPA update or a MyBatis\n"
                        + "     * statement is seen; production rolls the transaction back with the refusal either way.\n"
                : "     * A refused write is read back to claim that the access check comes before any write. These tests run\n"
                        + "     * in no transaction: a write made before the refusal stays, and the read sees it.\n";
    }

    /** The read-back of a refused write (Java): the row as the application itself reads it, and the check that it is as it was. */
    private static String javaReadBack(boolean tx) {
        return "    /**\n"
                + "     * The row as the application itself reads it - no session, every check passes - as its status and body.\n"
                + readBackDoc(tx)
                + "     */\n"
                + "    protected String readAsTheSystem(MockHttpServletRequestBuilder builder) throws Exception {\n"
                + "        MvcResult result = asSystem(builder);\n"
                + "        return result.getResponse().getStatus() + \" \" + body(result);\n"
                + "    }\n"
                + "\n"
                + "    /** The request was refused, and the row reads as it did before (readAsTheSystem): a row there to read, the same. */\n"
                + "    protected void assertUnchanged(String before, MockHttpServletRequestBuilder again) throws Exception {\n"
                + "        Assertions.assertTrue(before.startsWith(\"2\"), () -> \"the row could not be read before the request: \" + before);\n"
                + "        Assertions.assertEquals(before, readAsTheSystem(again), \"the write was refused, but the row is not as it was\");\n"
                + "    }\n"
                + "\n";
    }

    /** The read-back of a refused write (Kotlin): as javaReadBack. */
    private static String kotlinReadBack(boolean tx) {
        return "    /**\n"
                + "     * The row as the application itself reads it - no session, every check passes - as its status and body.\n"
                + readBackDoc(tx)
                + "     */\n"
                + "    protected fun readAsTheSystem(builder: MockHttpServletRequestBuilder): String {\n"
                + "        val result = asSystem(builder)\n"
                + "        return \"${result.response.status} ${body(result)}\"\n"
                + "    }\n"
                + "\n"
                + "    /** The request was refused, and the row reads as it did before (readAsTheSystem): a row there to read, the same. */\n"
                + "    protected fun assertUnchanged(before: String, again: MockHttpServletRequestBuilder) {\n"
                + "        Assertions.assertTrue(before.startsWith(\"2\")) { \"the row could not be read before the request: \" + before }\n"
                + "        Assertions.assertEquals(before, readAsTheSystem(again), \"the write was refused, but the row is not as it was\")\n"
                + "    }\n"
                + "\n";
    }

    /** Where no administrator signs in: the rows of the @access tests made as the application itself (Java). */
    private static final String JAVA_SYSTEM_ROWS = ""
            + "    /**\n"
            + "     * Work as the application itself (CurrentUser.runAsSystem): the rows of a test of @access, where\n"
            + "     * signIn() signs in no administrator to make them - every check passes, the owner sent is kept.\n"
            + "     */\n"
            + "    protected <T> T asTheSystem(java.util.concurrent.Callable<T> work) throws Exception {\n"
            + "        Exception[] failure = new Exception[1];\n"
            + "        T result = CurrentUser.callAsSystem(() -> {\n"
            + "            try {\n"
            + "                return work.call();\n"
            + "            } catch (Exception e) {\n"
            + "                failure[0] = e;\n"
            + "                return null;\n"
            + "            }\n"
            + "        });\n"
            + "        if (failure[0] != null) throw failure[0];\n"
            + "        return result;\n"
            + "    }\n"
            + "\n";

    /**
     * What the tests of @Mask and @encrypt call (Java): the requests, the values and the checks, and - where
     * a test reads what is stored - the read past the application (JdbcTemplate, after the test's
     * transaction is written out under JPA; MongoTemplate over MongoDB) and the decryption.
     */
    private static String javaPrivacy(Settings s, Privacy p) {
        StringBuilder j = new StringBuilder(JAVA_PRIVACY);
        if (p.stored) {
            j.append(
                    s.mongo
                            ? JAVA_STORED_MONGO
                            : JAVA_STORED_JDBC.replace(FLUSH, s.mybatis ? "" : "        entityManager.flush();\n"));
        }
        if (p.decrypted) j.append(JAVA_DECRYPTED);
        return j.toString();
    }

    /** What a field checked through PUT calls (Java), where no test of @Mask brings it: the update and its check. */
    private static final String JAVA_PUT = ""
            + "    // ---- the fields checked through an update (a row made your way)\n"
            + "\n"
            + "    /** An update of the row the body's key names: PUT path. */\n"
            + "    protected MvcResult put(String path, Object body) throws Exception {\n"
            + "        return perform(MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json(body)));\n"
            + "    }\n"
            + "\n"
            + "    /** The update was made: 2xx (refused as succeeded says). */\n"
            + "    protected void assertUpdated(MvcResult result) throws Exception {\n"
            + "        succeeded(result, \"the update\");\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static final String KOTLIN_PUT = ""
            + "    // ---- the fields checked through an update (a row made your way)\n"
            + "\n"
            + "    /** An update of the row the body's key names: PUT path. */\n"
            + "    protected fun put(path: String, body: Any?): MvcResult =\n"
            + "        perform(MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json(body)))\n"
            + "\n"
            + "    /** The update was made: 2xx (refused as succeeded says). */\n"
            + "    protected fun assertUpdated(result: MvcResult) = succeeded(result, \"the update\")\n"
            + "\n";

    /** Where the JPA read of a column writes the test's transaction out first. */
    private static final String FLUSH = "        // flush\n";

    /** The row read, searched and updated (Java): what the tests of @Mask and @encrypt and of what no answer shows call. */
    private static final String JAVA_READ_MEMBERS = ""
            + "    /** The row as the API reads it: GET path/{id}. */\n"
            + "    protected MvcResult read(String path, Object id) throws Exception {\n"
            + "        return perform(MockMvcRequestBuilders.get(path + \"/\" + id));\n"
            + "    }\n"
            + "\n"
            + "    /** A search: POST path/search with these conditions. */\n"
            + "    protected MvcResult search(String path, Object body) throws Exception {\n"
            + "        return perform(MockMvcRequestBuilders.post(path + \"/search\").contentType(MediaType.APPLICATION_JSON).content(json(body)));\n"
            + "    }\n"
            + "\n"
            + "    /** An update of the row the body's key names: PUT path. */\n"
            + "    protected MvcResult put(String path, Object body) throws Exception {\n"
            + "        return perform(MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json(body)));\n"
            + "    }\n"
            + "\n"
            + "    /** The update was made: 2xx (refused as succeeded says). */\n"
            + "    protected void assertUpdated(MvcResult result) throws Exception {\n"
            + "        succeeded(result, \"the update\");\n"
            + "    }\n"
            + "\n";

    /** The reads of the tests of what no answer shows (Java), where no test of @Mask or @encrypt brings them. */
    private static final String JAVA_READS =
            "" + "    // ---- the reads of the tests of what no answer shows\n" + "\n" + JAVA_READ_MEMBERS;

    private static final String JAVA_PRIVACY = ""
            + "    // ---- the tests of @Mask and @encrypt\n"
            + "\n"
            + JAVA_READ_MEMBERS
            + "    /** Digits of exactly this length, unique in the run. */\n"
            + "    protected String digits(int length) {\n"
            + "        String unique = Long.toString(SEQUENCE.incrementAndGet());\n"
            + "        if (unique.length() >= length) return unique.substring(unique.length() - length);\n"
            + "        StringBuilder digits = new StringBuilder(length);\n"
            + "        while (digits.length() + unique.length() < length) digits.append('0');\n"
            + "        return digits.append(unique).toString();\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * What the field's mask makes of the value sent: its MaskType's apply, as the generated update\n"
            + "     * compares it. Where that is the value itself, no answer would show the mask: the test is aborted.\n"
            + "     */\n"
            + "    protected String masked(String sent, String masked) {\n"
            + "        if (masked.equals(sent)) skip(\"the mask writes \" + sent + \" as it is, so no answer shows it masked\");\n"
            + "        return masked;\n"
            + "    }\n"
            + "\n"
            + "    /** The read let in, and its answer shows the field masked. */\n"
            + "    protected void assertMasked(MvcResult result, String field, String masked) throws Exception {\n"
            + "        succeeded(result, \"the read\");\n"
            + "        Assertions.assertEquals(masked, String.valueOf(value(result, field)), () -> field + \" is not shown masked: \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The search let in, its answer holds the row of this key, and shows the field masked. */\n"
            + "    protected void assertFoundMasked(MvcResult result, String key, Object id, String field, String masked) throws Exception {\n"
            + "        assertFound(result, key, id);\n"
            + "        for (Map<?, ?> row : rowsOf(result)) {\n"
            + "            if (!String.valueOf(id).equals(String.valueOf(row.get(key)))) continue;\n"
            + "            Assertions.assertEquals(masked, String.valueOf(row.get(field)), () -> field + \" is not shown masked: \" + answer(result));\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The search let in, and its answer holds the row of this key. */\n"
            + "    protected void assertFound(MvcResult result, String key, Object id) throws Exception {\n"
            + "        succeeded(result, \"the search\");\n"
            + "        Assertions.assertTrue(keysIn(result, key).contains(String.valueOf(id)), () -> \"the search does not hold \" + key + \" \" + id + \": \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The search let in, and its answer does not hold the row of this key. */\n"
            + "    protected void assertNotFound(MvcResult result, String key, Object id) throws Exception {\n"
            + "        succeeded(result, \"the search\");\n"
            + "        Assertions.assertFalse(keysIn(result, key).contains(String.valueOf(id)), () -> \"the search holds \" + key + \" \" + id + \": \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The rows a search answered: those of its page, or of the list it is. */\n"
            + "    private List<Map<?, ?>> rowsOf(MvcResult result) {\n"
            + "        Object rows;\n"
            + "        try {\n"
            + "            rows = JsonPath.read(body(result), \"$.content\");\n"
            + "        } catch (RuntimeException notAPage) {\n"
            + "            rows = null;\n"
            + "        }\n"
            + "        if (!(rows instanceof List)) {\n"
            + "            try {\n"
            + "                rows = JsonPath.read(body(result), \"$\");\n"
            + "            } catch (RuntimeException notAList) {\n"
            + "                rows = null;\n"
            + "            }\n"
            + "        }\n"
            + "        List<Map<?, ?>> out = new ArrayList<>();\n"
            + "        if (rows instanceof List) {\n"
            + "            for (Object row : (List<?>) rows) {\n"
            + "                if (row instanceof Map) out.add((Map<?, ?>) row);\n"
            + "            }\n"
            + "        }\n"
            + "        return out;\n"
            + "    }\n"
            + "\n"
            + "    private List<String> keysIn(MvcResult result, String key) {\n"
            + "        List<String> keys = new ArrayList<>();\n"
            + "        for (Map<?, ?> row : rowsOf(result)) keys.add(String.valueOf(row.get(key)));\n"
            + "        return keys;\n"
            + "    }\n"
            + "\n";

    private static final String JAVA_STORED_JDBC = ""
            + "    /**\n"
            + "     * The value the database holds, read past the application: the column of the row of this key - what\n"
            + "     * the test's transaction has not written yet is written first.\n"
            + "     */\n"
            + "    protected String stored(String table, String column, String key, Object id) {\n"
            + FLUSH
            + "        List<String> found = jdbc.queryForList(\"select \" + column + \" from \" + table + \" where \" + key + \" = ?\", String.class, id);\n"
            + "        Assertions.assertEquals(1, found.size(), () -> table + \" holds no row of \" + key + \" \" + id);\n"
            + "        return found.get(0);\n"
            + "    }\n"
            + "\n"
            + "    /** The value stored is this one. */\n"
            + "    protected void assertStored(String stored, String expected) {\n"
            + "        Assertions.assertEquals(expected, stored, \"the value stored\");\n"
            + "    }\n"
            + "\n";

    private static final String JAVA_STORED_MONGO = ""
            + "    /** The value the database holds, read past the application: the field of the document of this key. */\n"
            + "    protected String stored(String collection, String field, String key, Object id) {\n"
            + "        org.bson.Document document = mongo.findById(id, org.bson.Document.class, collection);\n"
            + "        Assertions.assertNotNull(document, () -> collection + \" holds no document of \" + key + \" \" + id);\n"
            + "        Object value = document.get(field);\n"
            + "        return value == null ? null : value.toString();\n"
            + "    }\n"
            + "\n"
            + "    /** The value stored is this one. */\n"
            + "    protected void assertStored(String stored, String expected) {\n"
            + "        Assertions.assertEquals(expected, stored, \"the value stored\");\n"
            + "    }\n"
            + "\n";

    private static final String JAVA_DECRYPTED = ""
            + "    /** A value as the database holds it, decrypted as the application decrypts it: its key, or its TextEncryptor. */\n"
            + "    protected String decrypted(String stored) {\n"
            + "        return io.elasticore.springboot3.crypto.ColumnCipher.decrypt(\"\", stored);\n"
            + "    }\n"
            + "\n"
            + "    /** The column holds no plain value: not the value sent, nor text with it inside. */\n"
            + "    protected void assertEncrypted(String stored, String sent) {\n"
            + "        Assertions.assertNotNull(stored, \"nothing is stored\");\n"
            + "        Assertions.assertNotEquals(sent, stored, \"the column holds the plain value\");\n"
            + "        if (sent.length() >= 6) Assertions.assertFalse(stored.contains(sent), () -> \"the column holds the plain value: \" + stored);\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static String kotlinPrivacy(Settings s, Privacy p) {
        StringBuilder k = new StringBuilder(KOTLIN_PRIVACY);
        if (p.stored) {
            k.append(
                    s.mongo
                            ? KOTLIN_STORED_MONGO
                            : KOTLIN_STORED_JDBC.replace(FLUSH, s.mybatis ? "" : "        entityManager.flush()\n"));
        }
        if (p.decrypted) k.append(KOTLIN_DECRYPTED);
        return k.toString();
    }

    /** The row read, searched and updated (Kotlin): what the tests of @Mask and @encrypt and of what no answer shows call. */
    private static final String KOTLIN_READ_MEMBERS = ""
            + "    /** The row as the API reads it: GET path/{id}. */\n"
            + "    protected fun read(path: String, id: Any?): MvcResult = perform(MockMvcRequestBuilders.get(\"$path/$id\"))\n"
            + "\n"
            + "    /** A search: POST path/search with these conditions. */\n"
            + "    protected fun search(path: String, body: Any?): MvcResult =\n"
            + "        perform(MockMvcRequestBuilders.post(\"$path/search\").contentType(MediaType.APPLICATION_JSON).content(json(body)))\n"
            + "\n"
            + "    /** An update of the row the body's key names: PUT path. */\n"
            + "    protected fun put(path: String, body: Any?): MvcResult =\n"
            + "        perform(MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json(body)))\n"
            + "\n"
            + "    /** The update was made: 2xx (refused as succeeded says). */\n"
            + "    protected fun assertUpdated(result: MvcResult) = succeeded(result, \"the update\")\n"
            + "\n";

    /** The reads of the tests of what no answer shows (Kotlin), where no test of @Mask or @encrypt brings them. */
    private static final String KOTLIN_READS =
            "" + "    // ---- the reads of the tests of what no answer shows\n" + "\n" + KOTLIN_READ_MEMBERS;

    private static final String KOTLIN_PRIVACY = ""
            + "    // ---- the tests of @Mask and @encrypt\n"
            + "\n"
            + KOTLIN_READ_MEMBERS
            + "    /** Digits of exactly this length, unique in the run. */\n"
            + "    protected fun digits(length: Int): String {\n"
            + "        val unique = SEQUENCE.incrementAndGet().toString()\n"
            + "        if (unique.length >= length) return unique.substring(unique.length - length)\n"
            + "        return \"0\".repeat(length - unique.length) + unique\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * What the field's mask makes of the value sent: its MaskType's apply, as the generated update\n"
            + "     * compares it. Where that is the value itself, no answer would show the mask: the test is aborted.\n"
            + "     */\n"
            + "    protected fun masked(sent: String, masked: String): String {\n"
            + "        if (masked == sent) skip(\"the mask writes $sent as it is, so no answer shows it masked\")\n"
            + "        return masked\n"
            + "    }\n"
            + "\n"
            + "    /** The read let in, and its answer shows the field masked. */\n"
            + "    protected fun assertMasked(result: MvcResult, field: String, masked: String) {\n"
            + "        succeeded(result, \"the read\")\n"
            + "        Assertions.assertEquals(masked, value(result, field).toString()) { \"$field is not shown masked: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The search let in, its answer holds the row of this key, and shows the field masked. */\n"
            + "    protected fun assertFoundMasked(result: MvcResult, key: String, id: Any?, field: String, masked: String) {\n"
            + "        assertFound(result, key, id)\n"
            + "        for (row in rowsOf(result)) {\n"
            + "            if (row[key].toString() != id.toString()) continue\n"
            + "            Assertions.assertEquals(masked, row[field].toString()) { \"$field is not shown masked: \" + answer(result) }\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The search let in, and its answer holds the row of this key. */\n"
            + "    protected fun assertFound(result: MvcResult, key: String, id: Any?) {\n"
            + "        succeeded(result, \"the search\")\n"
            + "        Assertions.assertTrue(rowsOf(result).any { it[key].toString() == id.toString() }) { \"the search does not hold $key $id: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The search let in, and its answer does not hold the row of this key. */\n"
            + "    protected fun assertNotFound(result: MvcResult, key: String, id: Any?) {\n"
            + "        succeeded(result, \"the search\")\n"
            + "        Assertions.assertFalse(rowsOf(result).any { it[key].toString() == id.toString() }) { \"the search holds $key $id: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The rows a search answered: those of its page, or of the list it is. */\n"
            + "    private fun rowsOf(result: MvcResult): List<Map<*, *>> {\n"
            + "        var rows: Any? = try {\n"
            + "            JsonPath.read<Any?>(body(result), \"\\$.content\")\n"
            + "        } catch (notAPage: RuntimeException) {\n"
            + "            null\n"
            + "        }\n"
            + "        if (rows !is List<*>) {\n"
            + "            rows = try {\n"
            + "                JsonPath.read<Any?>(body(result), \"\\$\")\n"
            + "            } catch (notAList: RuntimeException) {\n"
            + "                null\n"
            + "            }\n"
            + "        }\n"
            + "        return (rows as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()\n"
            + "    }\n"
            + "\n";

    private static final String KOTLIN_STORED_JDBC = ""
            + "    /**\n"
            + "     * The value the database holds, read past the application: the column of the row of this key - what\n"
            + "     * the test's transaction has not written yet is written first.\n"
            + "     */\n"
            + "    protected fun stored(table: String, column: String, key: String, id: Any?): String? {\n"
            + FLUSH
            + "        val found = jdbc.queryForList(\"select $column from $table where $key = ?\", String::class.java, id)\n"
            + "        Assertions.assertEquals(1, found.size) { \"$table holds no row of $key $id\" }\n"
            + "        return found[0]\n"
            + "    }\n"
            + "\n"
            + "    /** The value stored is this one. */\n"
            + "    protected fun assertStored(stored: String?, expected: String) {\n"
            + "        Assertions.assertEquals(expected, stored, \"the value stored\")\n"
            + "    }\n"
            + "\n";

    private static final String KOTLIN_STORED_MONGO = ""
            + "    /** The value the database holds, read past the application: the field of the document of this key. */\n"
            + "    protected fun stored(collection: String, field: String, key: String, id: Any?): String? {\n"
            + "        val document = mongo.findById(id!!, org.bson.Document::class.java, collection)\n"
            + "        Assertions.assertNotNull(document) { \"$collection holds no document of $key $id\" }\n"
            + "        return document?.get(field)?.toString()\n"
            + "    }\n"
            + "\n"
            + "    /** The value stored is this one. */\n"
            + "    protected fun assertStored(stored: String?, expected: String) {\n"
            + "        Assertions.assertEquals(expected, stored, \"the value stored\")\n"
            + "    }\n"
            + "\n";

    private static final String KOTLIN_DECRYPTED = ""
            + "    /** A value as the database holds it, decrypted as the application decrypts it: its key, or its TextEncryptor. */\n"
            + "    protected fun decrypted(stored: String?): String? =\n"
            + "        io.elasticore.springboot3.crypto.ColumnCipher.decrypt(\"\", stored)\n"
            + "\n"
            + "    /** The column holds no plain value: not the value sent, nor text with it inside. */\n"
            + "    protected fun assertEncrypted(stored: String?, sent: String) {\n"
            + "        Assertions.assertNotNull(stored, \"nothing is stored\")\n"
            + "        Assertions.assertNotEquals(sent, stored, \"the column holds the plain value\")\n"
            + "        if (sent.length >= 6) Assertions.assertFalse(stored!!.contains(sent)) { \"the column holds the plain value: $stored\" }\n"
            + "    }\n"
            + "\n";

    /**
     * What the tests of the export call (Java): the export, with elasticore.export.max-rows set for one
     * request; the search's rows; the file read as CSV, and the checks of what it holds.
     */
    private static final String JAVA_EXPORT = ""
            + "    // ---- the tests of the export\n"
            + "\n"
            + "    /** The search's rows as a file: POST path/export with this body - search, sortCode, columns, headers. */\n"
            + "    protected MvcResult exportOf(String path, Object body) throws Exception {\n"
            + "        return perform(MockMvcRequestBuilders.post(path + \"/export\").contentType(MediaType.APPLICATION_JSON).content(json(body)));\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The export with elasticore.export.max-rows at this many rows, for this request only: the export\n"
            + "     * reads the setting from the application's Environment at each request.\n"
            + "     */\n"
            + "    protected MvcResult exportAtMost(String path, Object body, long maxRows) throws Exception {\n"
            + "        String name = \"contract-test-export-max-rows\";\n"
            + "        environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(\n"
            + "                name, Map.<String, Object>of(\"elasticore.export.max-rows\", maxRows)));\n"
            + "        try {\n"
            + "            return exportOf(path, body);\n"
            + "        } finally {\n"
            + "            environment.getPropertySources().remove(name);\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** What a search answered: the keys of its rows in its order, and how many rows it matches (-1: not said). */\n"
            + "    protected static final class Rows {\n"
            + "        public final List<String> keys;\n"
            + "        public final long total;\n"
            + "\n"
            + "        public Rows(List<String> keys, long total) {\n"
            + "            this.keys = keys;\n"
            + "            this.total = total;\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** A search - POST path/search with this body - let in (as succeeded says), and its rows. */\n"
            + "    protected Rows searched(String path, Object body, String key) throws Exception {\n"
            + "        MvcResult result = perform(MockMvcRequestBuilders.post(path + \"/search\").contentType(MediaType.APPLICATION_JSON).content(json(body)));\n"
            + "        succeeded(result, \"the search\");\n"
            + "        Object rows = jsonAt(result, \"$.content\");\n"
            + "        boolean page = rows instanceof List;\n"
            + "        if (!page) rows = jsonAt(result, \"$\");\n"
            + "        List<String> keys = new ArrayList<>();\n"
            + "        if (rows instanceof List) {\n"
            + "            for (Object row : (List<?>) rows) {\n"
            + "                if (row instanceof Map) keys.add(String.valueOf(((Map<?, ?>) row).get(key)));\n"
            + "            }\n"
            + "        }\n"
            + "        if (!page) return new Rows(keys, keys.size());\n"
            + "        Object total = jsonAt(result, \"$.totalElements\");\n"
            + "        if (total == null) total = jsonAt(result, \"$.page.totalElements\");\n"
            + "        return new Rows(keys, total instanceof Number ? ((Number) total).longValue() : -1L);\n"
            + "    }\n"
            + "\n"
            + "    /** The answer's value at this JSON path, or null. */\n"
            + "    private Object jsonAt(MvcResult result, String path) {\n"
            + "        try {\n"
            + "            return JsonPath.read(body(result), path);\n"
            + "        } catch (RuntimeException notThere) {\n"
            + "            return null;\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The export wrote a file - 2xx, CSV, an attachment - and the first cell of each of its rows below\n"
            + "     * the titles. Refused for more rows than the application exports, the test is aborted; refused\n"
            + "     * for what its body asks (export.no-such-column ...), it fails.\n"
            + "     */\n"
            + "    protected List<String> exportedKeys(MvcResult result) throws Exception {\n"
            + "        String code = ok(result) ? null : code(result);\n"
            + "        if (\"export.too-many-rows\".equals(code)) skip(\"the search matches more rows than the application exports: \" + answer(result));\n"
            + "        if (code != null && code.startsWith(\"export.\")) Assertions.fail(\"the export refused its body: \" + answer(result));\n"
            + "        succeeded(result, \"the export\");\n"
            + "        String type = result.getResponse().getContentType();\n"
            + "        Assertions.assertTrue(type != null && type.startsWith(\"text/csv\"), () -> \"the export is not a CSV file: \" + type);\n"
            + "        String disposition = result.getResponse().getHeader(\"Content-Disposition\");\n"
            + "        Assertions.assertTrue(disposition != null && disposition.startsWith(\"attachment\"), () -> \"the export is not an attachment: \" + disposition);\n"
            + "        List<List<String>> records = records(result);\n"
            + "        List<String> keys = new ArrayList<>();\n"
            + "        for (int i = 1; i < records.size(); i++) keys.add(unguarded(records.get(i).get(0)));\n"
            + "        return keys;\n"
            + "    }\n"
            + "\n"
            + "    /** The file holds these rows; how many rows it holds. */\n"
            + "    protected long exportedRows(MvcResult result, Object... ids) throws Exception {\n"
            + "        List<String> keys = exportedKeys(result);\n"
            + "        for (Object id : ids) {\n"
            + "            Assertions.assertTrue(keys.contains(String.valueOf(id)), () -> \"the export does not hold \" + id + \": \" + keys);\n"
            + "        }\n"
            + "        return keys.size();\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The file holds the rows the search answers with the same body: as many as it matches, these\n"
            + "     * among them, and first those of its page, in its order. Where they differ and a second search\n"
            + "     * answers otherwise than the first, rows were written meanwhile - nothing narrows the search to\n"
            + "     * the test's rows: the test is aborted, not failed.\n"
            + "     */\n"
            + "    protected void assertSameRows(String path, Object search, Object export, String key, Object... ids) throws Exception {\n"
            + "        Rows searched = searched(path, search, key);\n"
            + "        List<String> keys = exportedKeys(exportOf(path, export));\n"
            + "        boolean same = (searched.total < 0 || searched.total == keys.size())\n"
            + "                && searched.keys.size() <= keys.size()\n"
            + "                && searched.keys.equals(keys.subList(0, searched.keys.size()));\n"
            + "        if (!same) {\n"
            + "            Rows again = searched(path, search, key);\n"
            + "            if (again.total != searched.total || !again.keys.equals(searched.keys)) {\n"
            + "                skip(\"the rows changed while the test ran: the search answered \" + searched.keys + \", then \" + again.keys);\n"
            + "            }\n"
            + "        }\n"
            + "        for (Object id : ids) {\n"
            + "            Assertions.assertTrue(keys.contains(String.valueOf(id)), () -> \"the export does not hold \" + id + \": \" + keys);\n"
            + "        }\n"
            + "        if (searched.total >= 0) {\n"
            + "            Assertions.assertEquals(searched.total, keys.size(), () -> \"the export holds \" + keys.size() + \" rows, the search matches \" + searched.total);\n"
            + "        }\n"
            + "        Assertions.assertTrue(searched.keys.size() <= keys.size(), () -> \"the export holds fewer rows than the search's page: \" + keys + \", the search \" + searched.keys);\n"
            + "        Assertions.assertEquals(searched.keys, keys.subList(0, searched.keys.size()), \"the export is not in the search's order\");\n"
            + "    }\n"
            + "\n"
            + "    /** With elasticore.export.max-rows at this many rows: written, a file of exactly that many. */\n"
            + "    protected void assertWritten(String path, Object body, long rows) throws Exception {\n"
            + "        MvcResult result = exportAtMost(path, body, rows);\n"
            + "        long written = ok(result) ? exportedKeys(result).size() : -1L;\n"
            + "        if (written == rows) return;\n"
            + "        unchanged(path, body, rows);\n"
            + "        Assertions.fail(\"an export of \" + rows + \" rows, as many as elasticore.export.max-rows, \"\n"
            + "                + (written < 0 ? \"was refused: \" + answer(result) : \"wrote \" + written));\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * With elasticore.export.max-rows at this many rows, one fewer than the export holds: refused before\n"
            + "     * anything is written - 400 export.too-many-rows, a problem, no file nor a part of one.\n"
            + "     */\n"
            + "    protected void assertTooManyRows(String path, Object body, long maxRows) throws Exception {\n"
            + "        MvcResult result = exportAtMost(path, body, maxRows);\n"
            + "        if (result.getResponse().getStatus() != 400 || !\"export.too-many-rows\".equals(code(result))) {\n"
            + "            unchanged(path, body, maxRows + 1);\n"
            + "        }\n"
            + "        assertRefused(result, 400, \"export.too-many-rows\");\n"
            + "        Assertions.assertNull(result.getResponse().getHeader(\"Content-Disposition\"), () -> \"a file was started: \" + answer(result));\n"
            + "        String type = result.getResponse().getContentType();\n"
            + "        Assertions.assertFalse(type != null && type.startsWith(\"text/csv\"), () -> \"a CSV file was started: \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The export still holds this many rows; where it does not, rows were written meanwhile - nothing\n"
            + "     * narrows it to the test's rows - and the test is aborted, not failed.\n"
            + "     */\n"
            + "    private void unchanged(String path, Object body, long rows) throws Exception {\n"
            + "        long now = exportedKeys(exportOf(path, body)).size();\n"
            + "        if (now != rows) skip(\"the rows changed while the test ran: the export held \" + rows + \", then \" + now);\n"
            + "    }\n"
            + "\n"
            + "    /** The records of a CSV file (RFC 4180): its byte order mark left out, a quoted cell read whole. */\n"
            + "    private List<List<String>> records(MvcResult result) {\n"
            + "        String text = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);\n"
            + "        if (text.startsWith(\"\\uFEFF\")) text = text.substring(1);\n"
            + "        List<List<String>> records = new ArrayList<>();\n"
            + "        List<String> record = new ArrayList<>();\n"
            + "        StringBuilder cell = new StringBuilder();\n"
            + "        boolean quoted = false;\n"
            + "        for (int i = 0; i < text.length(); i++) {\n"
            + "            char ch = text.charAt(i);\n"
            + "            if (quoted) {\n"
            + "                if (ch != '\"') cell.append(ch);\n"
            + "                else if (i + 1 < text.length() && text.charAt(i + 1) == '\"') cell.append(text.charAt(++i));\n"
            + "                else quoted = false;\n"
            + "            } else if (ch == '\"') {\n"
            + "                quoted = true;\n"
            + "            } else if (ch == ',') {\n"
            + "                record.add(cell.toString());\n"
            + "                cell.setLength(0);\n"
            + "            } else if (ch == '\\r' || ch == '\\n') {\n"
            + "                if (ch == '\\r' && i + 1 < text.length() && text.charAt(i + 1) == '\\n') i++;\n"
            + "                record.add(cell.toString());\n"
            + "                cell.setLength(0);\n"
            + "                records.add(record);\n"
            + "                record = new ArrayList<>();\n"
            + "            } else {\n"
            + "                cell.append(ch);\n"
            + "            }\n"
            + "        }\n"
            + "        if (cell.length() > 0 || !record.isEmpty()) {\n"
            + "            record.add(cell.toString());\n"
            + "            records.add(record);\n"
            + "        }\n"
            + "        return records;\n"
            + "    }\n"
            + "\n"
            + "    /** A cell as the value it shows: without the ' the export puts before a text a spreadsheet would run. */\n"
            + "    private static String unguarded(String cell) {\n"
            + "        return cell.length() > 1 && cell.charAt(0) == '\\'' && \"=+-@\\t\\r\".indexOf(cell.charAt(1)) >= 0 ? cell.substring(1) : cell;\n"
            + "    }\n"
            + "\n";

    /** What the cases of @access sent to the export call (Java): the request, and the checks of the file as a caller sees it. */
    private static final String JAVA_EXPORT_ACCESS = ""
            + "    /** The export as a request to send as a caller (sentBy): POST path/export with this body. */\n"
            + "    protected MockHttpServletRequestBuilder exporting(String path, Object body) {\n"
            + "        return MockMvcRequestBuilders.post(path + \"/export\").contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "    }\n"
            + "\n"
            + "    /** The export let the caller in, and its file holds the row of this key. */\n"
            + "    protected void assertExported(MvcResult result, Object id) throws Exception {\n"
            + "        assertAllowed(result);\n"
            + "        List<String> keys = exportedKeys(result);\n"
            + "        Assertions.assertTrue(keys.contains(String.valueOf(id)), () -> \"the export does not hold \" + id + \": \" + keys);\n"
            + "    }\n"
            + "\n"
            + "    /** The export let the caller in, and its file does not hold the row of this key. */\n"
            + "    protected void assertNotExported(MvcResult result, Object id) throws Exception {\n"
            + "        assertAllowed(result);\n"
            + "        List<String> keys = exportedKeys(result);\n"
            + "        Assertions.assertFalse(keys.contains(String.valueOf(id)), () -> \"the export holds \" + id + \": \" + keys);\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static final String KOTLIN_EXPORT_ACCESS = ""
            + "    /** The export as a request to send as a caller (sentBy): POST path/export with this body. */\n"
            + "    protected fun exporting(path: String, body: Any?): MockHttpServletRequestBuilder =\n"
            + "        MockMvcRequestBuilders.post(\"$path/export\").contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "\n"
            + "    /** The export let the caller in, and its file holds the row of this key. */\n"
            + "    protected fun assertExported(result: MvcResult, id: Any?) {\n"
            + "        assertAllowed(result)\n"
            + "        val keys = exportedKeys(result)\n"
            + "        Assertions.assertTrue(keys.contains(id.toString())) { \"the export does not hold $id: $keys\" }\n"
            + "    }\n"
            + "\n"
            + "    /** The export let the caller in, and its file does not hold the row of this key. */\n"
            + "    protected fun assertNotExported(result: MvcResult, id: Any?) {\n"
            + "        assertAllowed(result)\n"
            + "        val keys = exportedKeys(result)\n"
            + "        Assertions.assertFalse(keys.contains(id.toString())) { \"the export holds $id: $keys\" }\n"
            + "    }\n"
            + "\n";

    /** What a test of a field masked in lists only calls in the file (Java): issue 392. */
    private static final String JAVA_EXPORT_MASKED = ""
            + "    /** The file holds the row of this key, its second column - the field asked for - masked. */\n"
            + "    protected void assertExportedMasked(MvcResult result, Object id, String masked) throws Exception {\n"
            + "        Assertions.assertTrue(exportedKeys(result).contains(String.valueOf(id)), () -> \"the export does not hold \" + id);\n"
            + "        List<List<String>> records = records(result);\n"
            + "        for (int i = 1; i < records.size(); i++) {\n"
            + "            List<String> row = records.get(i);\n"
            + "            if (!String.valueOf(id).equals(unguarded(row.get(0)))) continue;\n"
            + "            Assertions.assertEquals(masked, row.size() > 1 ? unguarded(row.get(1)) : null, () -> \"the export does not show it masked: \" + row);\n"
            + "        }\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static final String KOTLIN_EXPORT_MASKED = ""
            + "    /** The file holds the row of this key, its second column - the field asked for - masked. */\n"
            + "    protected fun assertExportedMasked(result: MvcResult, id: Any?, masked: String) {\n"
            + "        Assertions.assertTrue(exportedKeys(result).contains(id.toString())) { \"the export does not hold $id\" }\n"
            + "        for (row in records(result).drop(1)) {\n"
            + "            if (unguarded(row[0]) != id.toString()) continue\n"
            + "            Assertions.assertEquals(masked, if (row.size > 1) unguarded(row[1]) else null) { \"the export does not show it masked: $row\" }\n"
            + "        }\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static final String KOTLIN_EXPORT = ""
            + "    // ---- the tests of the export\n"
            + "\n"
            + "    /** The search's rows as a file: POST path/export with this body - search, sortCode, columns, headers. */\n"
            + "    protected fun exportOf(path: String, body: Any?): MvcResult =\n"
            + "        perform(MockMvcRequestBuilders.post(\"$path/export\").contentType(MediaType.APPLICATION_JSON).content(json(body)))\n"
            + "\n"
            + "    /**\n"
            + "     * The export with elasticore.export.max-rows at this many rows, for this request only: the export\n"
            + "     * reads the setting from the application's Environment at each request.\n"
            + "     */\n"
            + "    protected fun exportAtMost(path: String, body: Any?, maxRows: Long): MvcResult {\n"
            + "        val name = \"contract-test-export-max-rows\"\n"
            + "        environment.propertySources.addFirst(\n"
            + "            org.springframework.core.env.MapPropertySource(name, mapOf<String, Any>(\"elasticore.export.max-rows\" to maxRows)))\n"
            + "        try {\n"
            + "            return exportOf(path, body)\n"
            + "        } finally {\n"
            + "            environment.propertySources.remove(name)\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** What a search answered: the keys of its rows in its order, and how many rows it matches (-1: not said). */\n"
            + "    protected class Rows(val keys: List<String>, val total: Long)\n"
            + "\n"
            + "    /** A search - POST path/search with this body - let in (as succeeded says), and its rows. */\n"
            + "    protected fun searched(path: String, body: Any?, key: String): Rows {\n"
            + "        val result = perform(MockMvcRequestBuilders.post(\"$path/search\").contentType(MediaType.APPLICATION_JSON).content(json(body)))\n"
            + "        succeeded(result, \"the search\")\n"
            + "        val content = jsonAt(result, \"\\$.content\")\n"
            + "        val page = content is List<*>\n"
            + "        val rows = if (page) content else jsonAt(result, \"\\$\")\n"
            + "        val keys = (rows as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { it[key].toString() }\n"
            + "        if (!page) return Rows(keys, keys.size.toLong())\n"
            + "        val total = jsonAt(result, \"\\$.totalElements\") ?: jsonAt(result, \"\\$.page.totalElements\")\n"
            + "        return Rows(keys, (total as? Number)?.toLong() ?: -1L)\n"
            + "    }\n"
            + "\n"
            + "    /** The answer's value at this JSON path, or null. */\n"
            + "    private fun jsonAt(result: MvcResult, path: String): Any? =\n"
            + "        try {\n"
            + "            JsonPath.read<Any?>(body(result), path)\n"
            + "        } catch (notThere: RuntimeException) {\n"
            + "            null\n"
            + "        }\n"
            + "\n"
            + "    /**\n"
            + "     * The export wrote a file - 2xx, CSV, an attachment - and the first cell of each of its rows below\n"
            + "     * the titles. Refused for more rows than the application exports, the test is aborted; refused\n"
            + "     * for what its body asks (export.no-such-column ...), it fails.\n"
            + "     */\n"
            + "    protected fun exportedKeys(result: MvcResult): List<String> {\n"
            + "        val code = if (ok(result)) null else code(result)\n"
            + "        if (code == \"export.too-many-rows\") skip(\"the search matches more rows than the application exports: \" + answer(result))\n"
            + "        if (code != null && code.startsWith(\"export.\")) Assertions.fail<Unit>(\"the export refused its body: \" + answer(result))\n"
            + "        succeeded(result, \"the export\")\n"
            + "        val type = result.response.contentType\n"
            + "        Assertions.assertTrue(type != null && type.startsWith(\"text/csv\")) { \"the export is not a CSV file: $type\" }\n"
            + "        val disposition = result.response.getHeader(\"Content-Disposition\")\n"
            + "        Assertions.assertTrue(disposition != null && disposition.startsWith(\"attachment\")) { \"the export is not an attachment: $disposition\" }\n"
            + "        return records(result).drop(1).map { unguarded(it[0]) }\n"
            + "    }\n"
            + "\n"
            + "    /** The file holds these rows; how many rows it holds. */\n"
            + "    protected fun exportedRows(result: MvcResult, vararg ids: Any?): Long {\n"
            + "        val keys = exportedKeys(result)\n"
            + "        for (id in ids) Assertions.assertTrue(keys.contains(id.toString())) { \"the export does not hold $id: $keys\" }\n"
            + "        return keys.size.toLong()\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The file holds the rows the search answers with the same body: as many as it matches, these\n"
            + "     * among them, and first those of its page, in its order. Where they differ and a second search\n"
            + "     * answers otherwise than the first, rows were written meanwhile - nothing narrows the search to\n"
            + "     * the test's rows: the test is aborted, not failed.\n"
            + "     */\n"
            + "    protected fun assertSameRows(path: String, search: Any?, export: Any?, key: String, vararg ids: Any?) {\n"
            + "        val searched = searched(path, search, key)\n"
            + "        val keys = exportedKeys(exportOf(path, export))\n"
            + "        val same = (searched.total < 0 || searched.total == keys.size.toLong()) &&\n"
            + "            searched.keys.size <= keys.size &&\n"
            + "            searched.keys == keys.subList(0, searched.keys.size)\n"
            + "        if (!same) {\n"
            + "            val again = searched(path, search, key)\n"
            + "            if (again.total != searched.total || again.keys != searched.keys) {\n"
            + "                skip(\"the rows changed while the test ran: the search answered ${searched.keys}, then ${again.keys}\")\n"
            + "            }\n"
            + "        }\n"
            + "        for (id in ids) Assertions.assertTrue(keys.contains(id.toString())) { \"the export does not hold $id: $keys\" }\n"
            + "        if (searched.total >= 0) {\n"
            + "            Assertions.assertEquals(searched.total, keys.size.toLong()) { \"the export holds ${keys.size} rows, the search matches ${searched.total}\" }\n"
            + "        }\n"
            + "        Assertions.assertTrue(searched.keys.size <= keys.size) { \"the export holds fewer rows than the search's page: $keys, the search ${searched.keys}\" }\n"
            + "        Assertions.assertEquals(searched.keys, keys.subList(0, searched.keys.size), \"the export is not in the search's order\")\n"
            + "    }\n"
            + "\n"
            + "    /** With elasticore.export.max-rows at this many rows: written, a file of exactly that many. */\n"
            + "    protected fun assertWritten(path: String, body: Any?, rows: Long) {\n"
            + "        val result = exportAtMost(path, body, rows)\n"
            + "        val written = if (ok(result)) exportedKeys(result).size.toLong() else -1L\n"
            + "        if (written == rows) return\n"
            + "        unchanged(path, body, rows)\n"
            + "        Assertions.fail<Unit>(\"an export of $rows rows, as many as elasticore.export.max-rows, \" +\n"
            + "            (if (written < 0) \"was refused: \" + answer(result) else \"wrote $written\"))\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * With elasticore.export.max-rows at this many rows, one fewer than the export holds: refused before\n"
            + "     * anything is written - 400 export.too-many-rows, a problem, no file nor a part of one.\n"
            + "     */\n"
            + "    protected fun assertTooManyRows(path: String, body: Any?, maxRows: Long) {\n"
            + "        val result = exportAtMost(path, body, maxRows)\n"
            + "        if (result.response.status != 400 || code(result) != \"export.too-many-rows\") unchanged(path, body, maxRows + 1)\n"
            + "        assertRefused(result, 400, \"export.too-many-rows\")\n"
            + "        Assertions.assertNull(result.response.getHeader(\"Content-Disposition\")) { \"a file was started: \" + answer(result) }\n"
            + "        val type = result.response.contentType\n"
            + "        Assertions.assertFalse(type != null && type.startsWith(\"text/csv\")) { \"a CSV file was started: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The export still holds this many rows; where it does not, rows were written meanwhile - nothing\n"
            + "     * narrows it to the test's rows - and the test is aborted, not failed.\n"
            + "     */\n"
            + "    private fun unchanged(path: String, body: Any?, rows: Long) {\n"
            + "        val now = exportedKeys(exportOf(path, body)).size.toLong()\n"
            + "        if (now != rows) skip(\"the rows changed while the test ran: the export held $rows, then $now\")\n"
            + "    }\n"
            + "\n"
            + "    /** The records of a CSV file (RFC 4180): its byte order mark left out, a quoted cell read whole. */\n"
            + "    private fun records(result: MvcResult): List<List<String>> {\n"
            + "        var text = String(result.response.contentAsByteArray, StandardCharsets.UTF_8)\n"
            + "        if (text.startsWith(\"\\uFEFF\")) text = text.substring(1)\n"
            + "        val records = ArrayList<List<String>>()\n"
            + "        var record = ArrayList<String>()\n"
            + "        val cell = StringBuilder()\n"
            + "        var quoted = false\n"
            + "        var i = 0\n"
            + "        while (i < text.length) {\n"
            + "            val ch = text[i]\n"
            + "            if (quoted) {\n"
            + "                if (ch != '\"') {\n"
            + "                    cell.append(ch)\n"
            + "                } else if (i + 1 < text.length && text[i + 1] == '\"') {\n"
            + "                    cell.append(ch)\n"
            + "                    i++\n"
            + "                } else {\n"
            + "                    quoted = false\n"
            + "                }\n"
            + "            } else if (ch == '\"') {\n"
            + "                quoted = true\n"
            + "            } else if (ch == ',') {\n"
            + "                record.add(cell.toString())\n"
            + "                cell.setLength(0)\n"
            + "            } else if (ch == '\\r' || ch == '\\n') {\n"
            + "                if (ch == '\\r' && i + 1 < text.length && text[i + 1] == '\\n') i++\n"
            + "                record.add(cell.toString())\n"
            + "                cell.setLength(0)\n"
            + "                records.add(record)\n"
            + "                record = ArrayList()\n"
            + "            } else {\n"
            + "                cell.append(ch)\n"
            + "            }\n"
            + "            i++\n"
            + "        }\n"
            + "        if (cell.isNotEmpty() || record.isNotEmpty()) {\n"
            + "            record.add(cell.toString())\n"
            + "            records.add(record)\n"
            + "        }\n"
            + "        return records\n"
            + "    }\n"
            + "\n"
            + "    /** A cell as the value it shows: without the ' the export puts before a text a spreadsheet would run. */\n"
            + "    private fun unguarded(cell: String): String =\n"
            + "        if (cell.length > 1 && cell[0] == '\\'' && \"=+-@\\t\\r\".indexOf(cell[1]) >= 0) cell.substring(1) else cell\n"
            + "\n";

    /**
     * What the tests of what no answer shows call (Java): the check of an answer or a file, and its own readers of
     * them - one row or a page's rows by path, no deep scan; a file's header and the JSON of a value's cell -
     * named apart from those of the other blocks.
     */
    private static final String JAVA_ANSWERS = ""
            + "    // ---- the tests of what no answer shows\n"
            + "\n"
            + "    /**\n"
            + "     * The answer was let in (2xx; refused as succeeded says) and none of its rows holds these: no value at\n"
            + "     * the path - a name shown with null holds none - and no text of the value where one is given. A value\n"
            + "     * that is a map is a property to look inside: an embedded value. A file - whose titles may be labels -\n"
            + "     * holds a row and none of the values, and a name given a map is the title of a column the request asks\n"
            + "     * for by that name: each of its cells a JSON object holding none of those.\n"
            + "     */\n"
            + "    protected void assertShowsNone(MvcResult result, Map<String, Object> hidden) throws Exception {\n"
            + "        succeeded(result, \"the answer\");\n"
            + "        String said = answer(result);\n"
            + "        String text = body(result);\n"
            + "        if (text.startsWith(\"\\uFEFF\")) text = text.substring(1);\n"
            + "        String type = result.getResponse().getContentType();\n"
            + "        if (type != null && type.startsWith(\"text/csv\")) {\n"
            + "            List<List<String>> records = fileRecords(text);\n"
            + "            Assertions.assertTrue(records.size() > 1, () -> \"the file holds no row: \" + said);\n"
            + "            List<String> header = records.get(0);\n"
            + "            for (Map.Entry<String, Object> en : hidden.entrySet()) {\n"
            + "                if (!(en.getValue() instanceof Map)) continue;\n"
            + "                int at = header.indexOf(en.getKey());\n"
            + "                Assertions.assertTrue(at >= 0, () -> \"the file has no column \" + en.getKey() + \": \" + said);\n"
            + "                for (int i = 1; i < records.size(); i++) {\n"
            + "                    List<String> record = records.get(i);\n"
            + "                    String cell = at < record.size() ? record.get(at) : \"\";\n"
            + "                    if (cell.isEmpty()) continue;\n"
            + "                    Object value = jsonOf(cell);\n"
            + "                    Assertions.assertTrue(value instanceof Map, () -> \"the cell of \" + en.getKey() + \" is no JSON object: \" + cell);\n"
            + "                    assertNoneAt((Map<?, ?>) value, (Map<?, ?>) en.getValue(), en.getKey() + \".\", said);\n"
            + "                }\n"
            + "            }\n"
            + "        } else {\n"
            + "            for (Map<?, ?> row : answerRows(text)) assertNoneAt(row, hidden, \"\", said);\n"
            + "        }\n"
            + "        List<String> values = new ArrayList<>();\n"
            + "        valuesIn(hidden, values);\n"
            + "        for (String value : values) {\n"
            + "            Assertions.assertFalse(text.contains(value), () -> \"the answer holds the value \" + value + \": \" + said);\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The rows of an answer: the one row it is, the rows of its page, or of the list it is. */\n"
            + "    private List<Map<?, ?>> answerRows(String text) {\n"
            + "        Object answer = jsonOf(text);\n"
            + "        Object rows = answer instanceof Map && ((Map<?, ?>) answer).get(\"content\") instanceof List\n"
            + "                ? ((Map<?, ?>) answer).get(\"content\")\n"
            + "                : answer;\n"
            + "        List<Map<?, ?>> out = new ArrayList<>();\n"
            + "        if (rows instanceof Map) out.add((Map<?, ?>) rows);\n"
            + "        if (rows instanceof List) {\n"
            + "            for (Object row : (List<?>) rows) {\n"
            + "                if (row instanceof Map) out.add((Map<?, ?>) row);\n"
            + "            }\n"
            + "        }\n"
            + "        return out;\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The row holds no value under these names (null is none), and none inside a property they give a map for -\n"
            + "     * which it holds as an object, or not at all (null).\n"
            + "     */\n"
            + "    private void assertNoneAt(Map<?, ?> row, Map<?, ?> hidden, String path, String said) {\n"
            + "        for (Map.Entry<?, ?> en : hidden.entrySet()) {\n"
            + "            String name = String.valueOf(en.getKey());\n"
            + "            if (en.getValue() instanceof Map) {\n"
            + "                Object inside = row.get(name);\n"
            + "                if (inside instanceof Map) assertNoneAt((Map<?, ?>) inside, (Map<?, ?>) en.getValue(), path + name + \".\", said);\n"
            + "                else Assertions.assertNull(inside, () -> \"the answer shows \" + path + name + \" as no object, so its parts cannot be looked for: \" + said);\n"
            + "                continue;\n"
            + "            }\n"
            + "            Assertions.assertNull(row.get(name), () -> \"the answer shows \" + path + name + \": \" + said);\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The texts of the values given, inside a map too. */\n"
            + "    private void valuesIn(Map<?, ?> hidden, List<String> into) {\n"
            + "        for (Object value : hidden.values()) {\n"
            + "            if (value instanceof Map) valuesIn((Map<?, ?>) value, into);\n"
            + "            else if (value != null) into.add(String.valueOf(value));\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** A text as JSON - an answer, a cell of a file; null where it is none. */\n"
            + "    private Object jsonOf(String text) {\n"
            + "        if (text == null || text.isEmpty()) return null;\n"
            + "        try {\n"
            + "            return JsonPath.read(text, \"$\");\n"
            + "        } catch (RuntimeException notJson) {\n"
            + "            return null;\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The records of a CSV file's text (RFC 4180), a quoted cell read whole. */\n"
            + "    private List<List<String>> fileRecords(String text) {\n"
            + "        List<List<String>> records = new ArrayList<>();\n"
            + "        List<String> record = new ArrayList<>();\n"
            + "        StringBuilder cell = new StringBuilder();\n"
            + "        boolean quoted = false;\n"
            + "        for (int i = 0; i < text.length(); i++) {\n"
            + "            char ch = text.charAt(i);\n"
            + "            if (quoted) {\n"
            + "                if (ch != '\"') cell.append(ch);\n"
            + "                else if (i + 1 < text.length() && text.charAt(i + 1) == '\"') cell.append(text.charAt(++i));\n"
            + "                else quoted = false;\n"
            + "            } else if (ch == '\"') {\n"
            + "                quoted = true;\n"
            + "            } else if (ch == ',') {\n"
            + "                record.add(cell.toString());\n"
            + "                cell.setLength(0);\n"
            + "            } else if (ch == '\\r' || ch == '\\n') {\n"
            + "                if (ch == '\\r' && i + 1 < text.length() && text.charAt(i + 1) == '\\n') i++;\n"
            + "                record.add(cell.toString());\n"
            + "                cell.setLength(0);\n"
            + "                records.add(record);\n"
            + "                record = new ArrayList<>();\n"
            + "            } else {\n"
            + "                cell.append(ch);\n"
            + "            }\n"
            + "        }\n"
            + "        if (cell.length() > 0 || !record.isEmpty()) {\n"
            + "            record.add(cell.toString());\n"
            + "            records.add(record);\n"
            + "        }\n"
            + "        return records;\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static final String KOTLIN_ANSWERS = ""
            + "    // ---- the tests of what no answer shows\n"
            + "\n"
            + "    /**\n"
            + "     * The answer was let in (2xx; refused as succeeded says) and none of its rows holds these: no value at\n"
            + "     * the path - a name shown with null holds none - and no text of the value where one is given. A value\n"
            + "     * that is a map is a property to look inside: an embedded value. A file - whose titles may be labels -\n"
            + "     * holds a row and none of the values, and a name given a map is the title of a column the request asks\n"
            + "     * for by that name: each of its cells a JSON object holding none of those.\n"
            + "     */\n"
            + "    protected fun assertShowsNone(result: MvcResult, hidden: Map<String, Any?>) {\n"
            + "        succeeded(result, \"the answer\")\n"
            + "        val said = answer(result)\n"
            + "        val text = body(result).removePrefix(\"\\uFEFF\")\n"
            + "        val type = result.response.contentType\n"
            + "        if (type != null && type.startsWith(\"text/csv\")) {\n"
            + "            val records = fileRecords(text)\n"
            + "            Assertions.assertTrue(records.size > 1) { \"the file holds no row: $said\" }\n"
            + "            val header = records[0]\n"
            + "            for ((name, value) in hidden) {\n"
            + "                if (value !is Map<*, *>) continue\n"
            + "                val at = header.indexOf(name)\n"
            + "                Assertions.assertTrue(at >= 0) { \"the file has no column $name: $said\" }\n"
            + "                for (record in records.drop(1)) {\n"
            + "                    val cell = record.getOrNull(at).orEmpty()\n"
            + "                    if (cell.isEmpty()) continue\n"
            + "                    val json = jsonOf(cell)\n"
            + "                    Assertions.assertTrue(json is Map<*, *>) { \"the cell of $name is no JSON object: $cell\" }\n"
            + "                    assertNoneAt(json as Map<*, *>, value, \"$name.\", said)\n"
            + "                }\n"
            + "            }\n"
            + "        } else {\n"
            + "            for (row in answerRows(text)) assertNoneAt(row, hidden, \"\", said)\n"
            + "        }\n"
            + "        for (value in valuesIn(hidden)) {\n"
            + "            Assertions.assertFalse(text.contains(value)) { \"the answer holds the value $value: $said\" }\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The rows of an answer: the one row it is, the rows of its page, or of the list it is. */\n"
            + "    private fun answerRows(text: String): List<Map<*, *>> {\n"
            + "        val answer = jsonOf(text)\n"
            + "        val rows = if (answer is Map<*, *> && answer[\"content\"] is List<*>) answer[\"content\"] else answer\n"
            + "        return when (rows) {\n"
            + "            is Map<*, *> -> listOf(rows)\n"
            + "            is List<*> -> rows.filterIsInstance<Map<*, *>>()\n"
            + "            else -> emptyList()\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The row holds no value under these names (null is none), and none inside a property they give a map for -\n"
            + "     * which it holds as an object, or not at all (null).\n"
            + "     */\n"
            + "    private fun assertNoneAt(row: Map<*, *>, hidden: Map<*, *>, path: String, said: String) {\n"
            + "        for ((key, value) in hidden) {\n"
            + "            val name = key.toString()\n"
            + "            if (value is Map<*, *>) {\n"
            + "                val inside = row[name]\n"
            + "                if (inside is Map<*, *>) assertNoneAt(inside, value, \"$path$name.\", said)\n"
            + "                else Assertions.assertNull(inside) { \"the answer shows $path$name as no object, so its parts cannot be looked for: $said\" }\n"
            + "                continue\n"
            + "            }\n"
            + "            Assertions.assertNull(row[name]) { \"the answer shows $path$name: $said\" }\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The texts of the values given, inside a map too. */\n"
            + "    private fun valuesIn(hidden: Map<*, *>): List<String> =\n"
            + "        hidden.values.flatMap { if (it is Map<*, *>) valuesIn(it) else listOfNotNull(it?.toString()) }\n"
            + "\n"
            + "    /** A text as JSON - an answer, a cell of a file; null where it is none. */\n"
            + "    private fun jsonOf(text: String?): Any? {\n"
            + "        if (text.isNullOrEmpty()) return null\n"
            + "        return try {\n"
            + "            JsonPath.read<Any?>(text, \"\\$\")\n"
            + "        } catch (notJson: RuntimeException) {\n"
            + "            null\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The records of a CSV file's text (RFC 4180), a quoted cell read whole. */\n"
            + "    private fun fileRecords(text: String): List<List<String>> {\n"
            + "        val records = ArrayList<List<String>>()\n"
            + "        var record = ArrayList<String>()\n"
            + "        val cell = StringBuilder()\n"
            + "        var quoted = false\n"
            + "        var i = 0\n"
            + "        while (i < text.length) {\n"
            + "            val ch = text[i]\n"
            + "            if (quoted) {\n"
            + "                if (ch != '\"') {\n"
            + "                    cell.append(ch)\n"
            + "                } else if (i + 1 < text.length && text[i + 1] == '\"') {\n"
            + "                    cell.append(ch)\n"
            + "                    i++\n"
            + "                } else {\n"
            + "                    quoted = false\n"
            + "                }\n"
            + "            } else if (ch == '\"') {\n"
            + "                quoted = true\n"
            + "            } else if (ch == ',') {\n"
            + "                record.add(cell.toString())\n"
            + "                cell.setLength(0)\n"
            + "            } else if (ch == '\\r' || ch == '\\n') {\n"
            + "                if (ch == '\\r' && i + 1 < text.length && text[i + 1] == '\\n') i++\n"
            + "                record.add(cell.toString())\n"
            + "                cell.setLength(0)\n"
            + "                records.add(record)\n"
            + "                record = ArrayList()\n"
            + "            } else {\n"
            + "                cell.append(ch)\n"
            + "            }\n"
            + "            i++\n"
            + "        }\n"
            + "        if (cell.isNotEmpty() || record.isNotEmpty()) {\n"
            + "            record.add(cell.toString())\n"
            + "            records.add(record)\n"
            + "        }\n"
            + "        return records\n"
            + "    }\n"
            + "\n";

    /** The same in Kotlin. */
    private static final String KOTLIN_SYSTEM_ROWS = ""
            + "    /**\n"
            + "     * Work as the application itself (CurrentUser.runAsSystem): the rows of a test of @access, where\n"
            + "     * signIn() signs in no administrator to make them - every check passes, the owner sent is kept.\n"
            + "     */\n"
            + "    protected fun <T> asTheSystem(work: () -> T): T = CurrentUser.callAsSystem<T> { work() }\n"
            + "\n";

    /** The requests, the checks and the values every contract test uses (Java). */
    private static final String JAVA_HELPERS = ""
            + "    protected MvcResult post(String path, Object body) throws Exception {\n"
            + "        return perform(MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON).content(json(body)));\n"
            + "    }\n"
            + "\n"
            + "    /** A command of the row: POST path/{id}/command, with its parameters when it takes any. */\n"
            + "    protected MvcResult command(String path, Object id, String command, Object body) throws Exception {\n"
            + "        MockHttpServletRequestBuilder builder = MockMvcRequestBuilders.post(path + \"/\" + id + \"/\" + command);\n"
            + "        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(json(body));\n"
            + "        return perform(builder);\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * A row the test needs: made, or the test is aborted with the reason - a row the\n"
            + "     * application refuses to make (a rule of its own) is no regression of what is tested.\n"
            + "     */\n"
            + "    protected MvcResult create(String path, Object body) throws Exception {\n"
            + "        MvcResult made = post(path, body);\n"
            + "        succeeded(made, \"POST \" + path + \", a row the test needs,\");\n"
            + "        return made;\n"
            + "    }\n"
            + "\n"
            + "    /** A row made, and its key as the answer says it. */\n"
            + "    protected Object createdId(String path, Object body, String key) throws Exception {\n"
            + "        MvcResult made = create(path, body);\n"
            + "        Object id = value(made, key);\n"
            + "        Assertions.assertNotNull(id, () -> \"POST \" + path + \" answered no \" + key + \": \" + answer(made));\n"
            + "        return id;\n"
            + "    }\n"
            + "\n"
            + "    /** A step to the state the test starts from: given, or the test is aborted when a rule of the application's refuses it. */\n"
            + "    protected void given(MvcResult step) throws Exception {\n"
            + "        succeeded(step, \"a step to the state the test starts from\");\n"
            + "    }\n"
            + "\n"
            + "    /** The command was given: 2xx. */\n"
            + "    protected void assertMoved(MvcResult result) throws Exception {\n"
            + "        succeeded(result, \"the command\");\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * 2xx. Refused by a rule of the application's own - a check its code makes, a unique value\n"
            + "     * someone holds - the test is aborted with the reason; refused for what the model declares (a\n"
            + "     * field, an invariant, a state) or failed (5xx), it fails: that is what the tests are about.\n"
            + "     */\n"
            + "    private void succeeded(MvcResult result, String what) throws Exception {\n"
            + "        if (ok(result)) return;\n"
            + "        if (refused(result) && !declared(code(result))) {\n"
            + "            skip(what + \" was refused by a rule of the application: \" + answer(result));\n"
            + "        }\n"
            + "        Assertions.fail(what + \" failed: \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** Whether a refusal is one the model declares: a field's constraint (invalid), an invariant, a lifecycle. */\n"
            + "    protected static boolean declared(String code) {\n"
            + "        return \"invalid\".equals(code) || (code != null && (code.startsWith(\"invariant.\") || code.startsWith(\"state.\")));\n"
            + "    }\n"
            + "\n"
            + "    /** The row was made: 2xx (refused as succeeded says). */\n"
            + "    protected void assertCreated(MvcResult result) throws Exception {\n"
            + "        succeeded(result, \"the row\");\n"
            + "    }\n"
            + "\n"
            + "    /** Aborts the test with the reason - in the report, and in the output, which a build's XML report keeps. */\n"
            + "    protected void skip(String reason) {\n"
            + "        System.out.println(\"[contract test skipped] \" + reason);\n"
            + "        Assumptions.abort(reason);\n"
            + "    }\n"
            + "\n"
            + "    /** Refused with this status and the problem's code. */\n"
            + "    protected void assertRefused(MvcResult result, int status, String code) throws Exception {\n"
            + "        Assertions.assertEquals(status, result.getResponse().getStatus(), () -> \"expected \" + status + \" \" + code + \": \" + answer(result));\n"
            + "        Assertions.assertEquals(code, code(result), () -> answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** Refused (400) for this field, with this constraint's code: NotNull, Size, Min ... */\n"
            + "    protected void assertFieldError(MvcResult result, String field, String code) throws Exception {\n"
            + "        Assertions.assertEquals(400, result.getResponse().getStatus(), () -> \"expected 400 \" + field + \" \" + code + \": \" + answer(result));\n"
            + "        for (Map<String, Object> error : fieldErrors(result)) {\n"
            + "            if (field.equals(error.get(\"field\")) && code.equals(error.get(\"code\"))) return;\n"
            + "        }\n"
            + "        Assertions.fail(\"expected the field error \" + field + \" \" + code + \": \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The answer shows this value for the field. */\n"
            + "    protected void assertValue(MvcResult result, String field, Object expected) throws Exception {\n"
            + "        Assertions.assertEquals(String.valueOf(expected), String.valueOf(value(result, field)), () -> field + \": \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** The answer shows the field set: a @stamp written by the move. */\n"
            + "    protected void assertStamped(MvcResult result, String field) throws Exception {\n"
            + "        Assertions.assertNotNull(value(result, field), () -> field + \" is not set: \" + answer(result));\n"
            + "    }\n"
            + "\n"
            + "    /** A field of the answer, or null. */\n"
            + "    protected Object value(MvcResult result, String field) {\n"
            + "        try {\n"
            + "            return JsonPath.read(body(result), \"$['\" + field + \"']\");\n"
            + "        } catch (RuntimeException notThere) {\n"
            + "            return null;\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The problem's code, or null. */\n"
            + "    protected String code(MvcResult result) {\n"
            + "        Object code = value(result, \"code\");\n"
            + "        return code == null ? null : code.toString();\n"
            + "    }\n"
            + "\n"
            + "    private List<Map<String, Object>> fieldErrors(MvcResult result) {\n"
            + "        try {\n"
            + "            return JsonPath.read(body(result), \"$.fieldErrors\");\n"
            + "        } catch (RuntimeException none) {\n"
            + "            return new ArrayList<>();\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    protected String body(MvcResult result) {\n"
            + "        try {\n"
            + "            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);\n"
            + "        } catch (java.io.UnsupportedEncodingException unreadable) {\n"
            + "            return \"\";\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /** The status and the body, for a message. */\n"
            + "    protected String answer(MvcResult result) {\n"
            + "        return result.getResponse().getStatus() + \" \" + body(result);\n"
            + "    }\n"
            + "\n"
            + "    protected static boolean ok(MvcResult result) {\n"
            + "        int status = result.getResponse().getStatus();\n"
            + "        return status >= 200 && status < 300;\n"
            + "    }\n"
            + "\n"
            + "    protected static boolean refused(MvcResult result) {\n"
            + "        int status = result.getResponse().getStatus();\n"
            + "        return status >= 400 && status < 500;\n"
            + "    }\n"
            + "\n"
            + "    // ---- values\n"
            + "\n"
            + "    /** Text of exactly this length, unique in the run. */\n"
            + "    protected String text(int length) {\n"
            + "        String unique = Long.toString(SEQUENCE.incrementAndGet(), 36);\n"
            + "        if (unique.length() >= length) return unique.substring(unique.length() - length);\n"
            + "        StringBuilder text = new StringBuilder(length);\n"
            + "        while (text.length() + unique.length() < length) text.append('0');\n"
            + "        return text.append(unique).toString();\n"
            + "    }\n"
            + "\n"
            + "    /** An email address of exactly this length, unique in the run. */\n"
            + "    protected String email(int length) {\n"
            + "        if (length < 6) return text(length);\n"
            + "        String local = text(Math.min(64, length - 5));\n"
            + "        int rest = length - local.length() - 1;\n"
            + "        StringBuilder domain = new StringBuilder(\"io\");\n"
            + "        while (domain.length() < rest) {\n"
            + "            int room = rest - domain.length() - 1;\n"
            + "            int label = room > 63 ? (room - 64 >= 1 ? 63 : 62) : room;\n"
            + "            StringBuilder part = new StringBuilder();\n"
            + "            for (int i = 0; i < label; i++) part.append('x');\n"
            + "            domain.insert(0, part.append('.'));\n"
            + "        }\n"
            + "        return local + \"@\" + domain;\n"
            + "    }\n"
            + "\n"
            + "    protected BigDecimal num(String value) {\n"
            + "        return new BigDecimal(value);\n"
            + "    }\n"
            + "\n"
            + "    /** A number of its own for each row: from the first, in whole steps, within as many as the bounds hold. */\n"
            + "    protected BigDecimal serial(String first, long span) {\n"
            + "        return new BigDecimal(first).add(BigDecimal.valueOf(SEQUENCE.incrementAndGet() % span));\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * The pattern's value, of its own for each row: each position given an alphabet takes one of\n"
            + "     * its characters (each was checked against the pattern when the test was written).\n"
            + "     */\n"
            + "    protected String vary(String sample, String... alphabets) {\n"
            + "        long n = SEQUENCE.incrementAndGet();\n"
            + "        char[] text = sample.toCharArray();\n"
            + "        for (int i = alphabets.length - 1; i >= 0 && n > 0; i--) {\n"
            + "            String alphabet = alphabets[i];\n"
            + "            if (alphabet.isEmpty()) continue;\n"
            + "            text[i] = alphabet.charAt((int) (n % alphabet.length()));\n"
            + "            n /= alphabet.length();\n"
            + "        }\n"
            + "        return new String(text);\n"
            + "    }\n"
            + "\n"
            + "    /** A JSON object: name, value, name, value ... */\n"
            + "    protected Map<String, Object> obj(Object... namesAndValues) {\n"
            + "        Map<String, Object> object = new LinkedHashMap<>();\n"
            + "        for (int i = 0; i + 1 < namesAndValues.length; i += 2) object.put((String) namesAndValues[i], namesAndValues[i + 1]);\n"
            + "        return object;\n"
            + "    }\n"
            + "\n"
            + "    protected List<Object> list(Object... items) {\n"
            + "        return new ArrayList<>(Arrays.asList(items));\n"
            + "    }\n"
            + "\n"
            + "    /** The body with one field set - or sent as null. */\n"
            + "    protected Map<String, Object> withValue(Map<String, Object> body, String field, Object value) {\n"
            + "        body.put(field, value);\n"
            + "        return body;\n"
            + "    }\n"
            + "\n"
            + "    /** The value as JSON: maps, lists, text, numbers, booleans and null. */\n"
            + "    protected String json(Object value) {\n"
            + "        if (value == null) return \"null\";\n"
            + "        if (value instanceof BigDecimal) return ((BigDecimal) value).toPlainString();\n"
            + "        if (value instanceof Number || value instanceof Boolean) return value.toString();\n"
            + "        if (value instanceof Map) {\n"
            + "            StringBuilder object = new StringBuilder(\"{\");\n"
            + "            for (Map.Entry<?, ?> en : ((Map<?, ?>) value).entrySet()) {\n"
            + "                if (object.length() > 1) object.append(',');\n"
            + "                object.append(json(String.valueOf(en.getKey()))).append(':').append(json(en.getValue()));\n"
            + "            }\n"
            + "            return object.append('}').toString();\n"
            + "        }\n"
            + "        if (value instanceof Collection) {\n"
            + "            StringBuilder array = new StringBuilder(\"[\");\n"
            + "            for (Object item : (Collection<?>) value) {\n"
            + "                if (array.length() > 1) array.append(',');\n"
            + "                array.append(json(item));\n"
            + "            }\n"
            + "            return array.append(']').toString();\n"
            + "        }\n"
            + "        StringBuilder text = new StringBuilder(\"\\\"\");\n"
            + "        for (char ch : value.toString().toCharArray()) {\n"
            + "            if (ch == '\"' || ch == '\\\\') text.append('\\\\').append(ch);\n"
            + "            else if (ch < 0x20) text.append(String.format(\"\\\\u%04x\", (int) ch));\n"
            + "            else text.append(ch);\n"
            + "        }\n"
            + "        return text.append('\"').toString();\n"
            + "    }\n";

    private static String kotlinSupport(
            String pkg,
            String name,
            String domainName,
            Settings s,
            String mockMvc,
            boolean guarded,
            boolean system,
            Principal principal,
            boolean tx,
            String why,
            Access access,
            Privacy privacy,
            Export export,
            Answers answers) {
        Lang lang = new Lang(true);
        StringBuilder k = new StringBuilder();
        k.append(OWNED).append('\n').append("package ").append(pkg).append("\n\n");
        k.append("import com.jayway.jsonpath.JsonPath\n");
        if (guarded) k.append("import io.elasticore.springboot3.security.CurrentUser\n");
        k.append("import jakarta.servlet.http.Cookie\n");
        k.append("import org.junit.jupiter.api.Assertions\n").append("import org.junit.jupiter.api.Assumptions\n");
        if (s.mongo) k.append("import org.junit.jupiter.api.BeforeAll\n");
        k.append("import org.springframework.beans.factory.annotation.Autowired\n")
                .append("import ")
                .append(mockMvc)
                .append('\n')
                .append("import org.springframework.boot.test.context.SpringBootTest\n")
                .append("import org.springframework.http.MediaType\n")
                .append("import org.springframework.mock.web.MockHttpSession\n");
        if (s.mongo) {
            k.append("import org.springframework.test.context.DynamicPropertyRegistry\n")
                    .append("import org.springframework.test.context.DynamicPropertySource\n");
        }
        k.append("import org.springframework.test.web.servlet.MockMvc\n")
                .append("import org.springframework.test.web.servlet.MvcResult\n")
                .append("import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder\n")
                .append("import org.springframework.test.web.servlet.request.MockMvcRequestBuilders\n");
        if (tx) k.append("import org.springframework.transaction.annotation.Transactional\n");
        k.append("import java.math.BigDecimal\n")
                .append("import java.nio.charset.StandardCharsets\n")
                .append("import java.util.concurrent.ThreadLocalRandom\n")
                .append("import java.util.concurrent.atomic.AtomicLong\n\n");
        k.append(doc(domainName, s, guarded, system, principal, why, access, privacy, export, answers));
        k.append(springBootTest(s, lang));

        k.append("@AutoConfigureMockMvc\n");
        if (tx) k.append("@Transactional\n");
        k.append("abstract class ").append(name).append(" {\n\n");
        k.append("    @Autowired\n")
                .append("    protected lateinit var mvc: MockMvc\n\n")
                .append("    /** The session signIn() opened, sent with every request after it; null for none. */\n")
                .append("    protected var session: MockHttpSession? = null\n\n")
                .append(SESSION_COOKIES_DOC)
                .append("    protected var cookies: Array<Cookie> = emptyArray()\n\n")
                .append("    private var signedIn = false\n\n");
        if (privacy.stored) {
            if (s.mongo) {
                k.append("    /** What the tests of @Mask read past the application: the documents as stored. */\n")
                        .append("    @Autowired\n")
                        .append(
                                "    protected lateinit var mongo: org.springframework.data.mongodb.core.MongoTemplate\n\n");
            } else {
                k.append(
                                "    /** What the tests of @Mask and @encrypt read past the application: the columns as stored. */\n")
                        .append("    @Autowired\n")
                        .append("    protected lateinit var jdbc: org.springframework.jdbc.core.JdbcTemplate\n\n");
                if (!s.mybatis) {
                    k.append(
                                    "    /** Written to the database before a column is read: the test's transaction holds the rest. */\n")
                            .append("    @Autowired\n")
                            .append("    protected lateinit var entityManager: jakarta.persistence.EntityManager\n\n");
                }
            }
        }
        if (export.tests) {
            k.append(
                            "    /** Where the tests of the export set elasticore.export.max-rows for one request (exportAtMost). */\n")
                    .append("    @Autowired\n")
                    .append(
                            "    protected lateinit var environment: org.springframework.core.env.ConfigurableEnvironment\n\n");
        }
        k.append("    companion object {\n")
                .append(
                        "        /** A test's values are its own (logins, unique fields): each run starts somewhere new. */\n")
                .append("        private val SEQUENCE = AtomicLong(ThreadLocalRandom.current().nextLong(1L shl 30))\n");
        if (principal != null) {
            k.append("\n        private const val ")
                    .append(principal.constant)
                    .append(" = ")
                    .append(lang.string(principal.path))
                    .append('\n');
        }
        if (s.mongo) {
            k.append("\n")
                    .append("        /** The tests run on the MongoDB server " + MONGO_URI
                            + " names; without one they are skipped. */\n")
                    .append("        @JvmStatic\n")
                    .append("        @BeforeAll\n")
                    .append("        fun mongoServer() {\n")
                    .append("            Assumptions.assumeTrue(System.getenv(\"" + MONGO_URI + "\") != null,\n")
                    .append("                \"" + MONGO_URI + " names no MongoDB server (mongodb://host:port)\")\n")
                    .append("        }\n\n")
                    .append("        @JvmStatic\n")
                    .append("        @DynamicPropertySource\n")
                    .append("        fun mongo(registry: DynamicPropertyRegistry) {\n")
                    .append("            val server = System.getenv(\"" + MONGO_URI + "\") ?: return\n")
                    .append(
                            "            val uri = (if (server.endsWith(\"/\")) server else \"$server/\") + \"elasticore_contract\"\n")
                    .append("            registry.add(\"spring.data.mongodb.uri\") { uri }\n")
                    .append("            registry.add(\"spring.mongodb.uri\") { uri }\n")
                    .append("            registry.add(\"spring.data.mongodb.database\") { \"elasticore_contract\" }\n")
                    .append("            registry.add(\"spring.mongodb.database\") { \"elasticore_contract\" }\n")
                    .append("        }\n");
        }
        k.append("    }\n\n");
        k.append("    /**\n")
                .append("     * What every request gets added: nothing, as generated. Add the application's\n")
                .append("     * CSRF cookie and header here, say.\n")
                .append("     */\n")
                .append(
                        "    protected open fun request(builder: MockHttpServletRequestBuilder): MockHttpServletRequestBuilder = builder\n\n");
        if (principal != null && principal.external) {
            k.append(kotlinSignInRow(principal, lang));
        } else if (principal != null) {
            k.append("    /**\n")
                    .append("     * Signs in before a test's first request: as an administrator, through the\n")
                    .append("     * generated sign-in - ")
                    .append(article(principal.entity))
                    .append(principal.entity)
                    .append(" made for the test as the application itself\n")
                    .append("     * (CurrentUser.runAsSystem). The tests check what the model declares, not who\n")
                    .append("     * may ask; sign in your way here if the application does.\n")
                    .append("     */\n")
                    .append("    protected open fun signIn() {\n")
                    .append("        val principal = ")
                    .append(principal.body)
                    .append('\n');
            if (principal.role != null) {
                k.append("        principal[")
                        .append(lang.string(principal.role))
                        .append("] = ")
                        .append(lang.string(principal.roleValue))
                        .append('\n');
            }
            k.append("        val made = asSystem(MockMvcRequestBuilders.post(")
                    .append(principal.constant)
                    .append(")\n")
                    .append("            .contentType(MediaType.APPLICATION_JSON).content(json(principal)))\n")
                    .append(
                            "        Assertions.assertTrue(ok(made)) { \"the administrator to sign in as was not made: \" + answer(made) }\n")
                    .append("        val signedInAs = mvc.perform(request(MockMvcRequestBuilders.post(")
                    .append(principal.constant)
                    .append(" + \"/signin\")\n")
                    .append("            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                    .append("            .content(json(obj(")
                    .append(lang.string(principal.login))
                    .append(", principal[")
                    .append(lang.string(principal.login))
                    .append("], ")
                    .append(lang.string(principal.password))
                    .append(", principal[")
                    .append(lang.string(principal.password))
                    .append("]))))).andReturn()\n")
                    .append(
                            "        Assertions.assertTrue(ok(signedInAs)) { \"the generated sign-in refused the administrator: \" + answer(signedInAs) }\n")
                    .append("        session = signedInAs.request.getSession(false) as MockHttpSession?\n")
                    .append("        cookies = signedInAs.response.cookies\n")
                    .append("    }\n\n");
        } else {
            k.append("    /** Signs in before a test's first request: ")
                    .append(
                            guarded
                                    ? "nobody - the requests run as the application itself."
                                    : "nobody, as nothing asks who is calling.")
                    .append(" */\n")
                    .append("    protected open fun signIn() {\n")
                    .append("    }\n\n");
        }
        k.append(
                        "    /** Sends a request as every contract test does: JSON, signed in, with what request(...) adds. */\n")
                .append("    protected fun perform(builder: MockHttpServletRequestBuilder): MvcResult {\n")
                .append("        if (!signedIn) {\n")
                .append("            signedIn = true\n")
                .append("            signIn()\n")
                .append("        }\n")
                .append("        builder.accept(MediaType.APPLICATION_JSON)\n")
                .append("        session?.let { builder.session(it) }\n")
                .append("        if (cookies.isNotEmpty()) builder.cookie(*cookies)\n");
        if (system) k.append("        if (session == null && cookies.isEmpty()) return asSystem(builder)\n");
        k.append("        return mvc.perform(request(builder)).andReturn()\n").append("    }\n\n");
        if (guarded && !access.unowned.isEmpty()) {
            k.append("    /** The request as the application itself: every @access check passes. */\n")
                    .append("    protected fun asSystem(builder: MockHttpServletRequestBuilder): MvcResult =\n")
                    .append("        try {\n")
                    .append(
                            "            CurrentUser.callAsSystem<MvcResult> { mvc.perform(request(builder.accept(MediaType.APPLICATION_JSON))).andReturn() }\n")
                    .append("        } catch (failure: jakarta.servlet.ServletException) {\n")
                    .append("            thrownWithoutOwner(builder, failure)\n")
                    .append("            throw failure\n")
                    .append("        }\n\n");
        } else if (guarded) {
            k.append("    /** The request as the application itself: every @access check passes. */\n")
                    .append("    protected fun asSystem(builder: MockHttpServletRequestBuilder): MvcResult =\n")
                    .append(
                            "        CurrentUser.callAsSystem<MvcResult> { mvc.perform(request(builder.accept(MediaType.APPLICATION_JSON))).andReturn() }\n\n");
        }
        if (access.callers && principal != null)
            k.append(kotlinCallers(principal, lang, access.system, tx, answers.signIn));
        if (privacy.tests) k.append(kotlinPrivacy(s, privacy));
        else if (answers.reads) k.append(KOTLIN_READS);
        else if (privacy.puts) k.append(KOTLIN_PUT);
        if (answers.tests) k.append(KOTLIN_ANSWERS);
        if (export.tests) k.append(KOTLIN_EXPORT);
        if (export.tests && export.masked) k.append(KOTLIN_EXPORT_MASKED);
        if (export.tests && export.access) k.append(KOTLIN_EXPORT_ACCESS);
        k.append(access.unowned.isEmpty() ? KOTLIN_HELPERS : kotlinWithoutOwner(access.unowned, lang));
        k.append("}\n");
        return k.toString();
    }

    /** signIn() where the project makes its callers (Kotlin): as javaSignInRow. */
    private static String kotlinSignInRow(Principal p, Lang lang) {
        StringBuilder k = new StringBuilder();
        k.append("    /**\n")
                .append("     * Signs in before a test's first request: as an administrator, through the\n")
                .append("     * generated sign-in - ")
                .append(article(p.entity))
                .append(p.entity)
                .append(" newSignInRow(role) makes, yours. The tests check what the\n")
                .append("     * model declares, not who may ask; sign in your way here if the application does.\n")
                .append("     */\n")
                .append("    protected open fun signIn() {\n")
                .append("        val principal = signInRow(")
                .append(p.roleValue == null ? "null" : lang.string(p.roleValue))
                .append(")\n")
                .append("        val signedInAs = mvc.perform(request(MockMvcRequestBuilders.post(")
                .append(p.constant)
                .append(" + \"/signin\")\n")
                .append("            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                .append("            .content(json(obj(")
                .append(lang.string(p.login))
                .append(", principal[")
                .append(lang.string(p.login))
                .append("], ")
                .append(lang.string(p.password))
                .append(", principal[")
                .append(lang.string(p.password))
                .append("]))))).andReturn()\n")
                .append(
                        "        Assertions.assertTrue(ok(signedInAs)) { \"the generated sign-in refused the administrator newSignInRow made: \" + answer(signedInAs) }\n")
                .append("        session = signedInAs.request.getSession(false) as MockHttpSession?\n")
                .append("        cookies = signedInAs.response.cookies\n")
                .append("    }\n\n");
        k.append("    /**\n")
                .append("     * The row of a caller of this role - the role as a request sends it, null for none -\n")
                .append("     * made by newSignInRow, yours, as the application itself (CurrentUser.runAsSystem):\n")
                .append("     * its login and plain password to sign in with, and its key.\n")
                .append("     */\n")
                .append("    private fun signInRow(role: String?): Map<String, Any?> {\n")
                .append(
                        "        val row: Map<String, Any?> = CurrentUser.callAsSystem<Map<String, Any?>> { newSignInRow(role) }\n")
                .append("        for (field in listOf(")
                .append(lang.string(p.login))
                .append(", ")
                .append(lang.string(p.password))
                .append(", ")
                .append(lang.string(p.key))
                .append(")) {\n")
                .append(
                        "            Assertions.assertNotNull(row[field]) { \"newSignInRow($role) answered no $field: $row\" }\n")
                .append("        }\n")
                .append("        return row\n")
                .append("    }\n\n");
        return k.toString();
    }

    /** What the tests of @access send their requests with (Kotlin): as javaCallers. */
    private static String kotlinCallers(Principal p, Lang lang, boolean system, boolean tx, boolean signInAnswer) {
        StringBuilder k = new StringBuilder();
        k.append("    // ---- the callers of the @access tests\n\n")
                .append(
                        "    /** Whom a test of @access sends a request as: a principal signIn(role) made - its key, which the @owner of a row of theirs holds - and the session it opened, with the cookies its sign-in answered with. */\n")
                .append(
                        "    protected class Caller(val id: Any?, val session: MockHttpSession?, val cookies: Array<Cookie> = emptyArray())\n\n");
        if (p.external) {
            k.append("    /**\n")
                    .append("     * Signs in a principal of its own for a test of @access: ")
                    .append(article(p.entity))
                    .append(p.entity)
                    .append(" of this role\n")
                    .append("     * newSignInRow(role) makes, yours, signed in through the generated sign-in, as\n")
                    .append(
                            "     * signIn() signs in the administrator. Sign in your way here if the application does.\n")
                    .append("     */\n")
                    .append("    protected open fun signIn(role: String?): Caller {\n")
                    .append("        val principal = signInRow(role)\n")
                    .append("        val signedInAs = mvc.perform(request(MockMvcRequestBuilders.post(")
                    .append(p.constant)
                    .append(" + \"/signin\")\n")
                    .append("            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                    .append("            .content(json(obj(")
                    .append(lang.string(p.login))
                    .append(", principal[")
                    .append(lang.string(p.login))
                    .append("], ")
                    .append(lang.string(p.password))
                    .append(", principal[")
                    .append(lang.string(p.password))
                    .append("]))))).andReturn()\n")
                    .append(
                            "        Assertions.assertTrue(ok(signedInAs)) { \"the generated sign-in refused the principal newSignInRow made: \" + answer(signedInAs) }\n")
                    .append("        return Caller(principal[")
                    .append(lang.string(p.key))
                    .append(
                            "], signedInAs.request.getSession(false) as MockHttpSession?, signedInAs.response.cookies)\n")
                    .append("    }\n\n");
            if (signInAnswer) {
                k.append(SIGN_IN_ANSWER_DOC)
                        .append("    protected fun signInAnswer(role: String?): MvcResult {\n")
                        .append("        val principal = signInRow(role)\n")
                        .append("        return ")
                        .append(signInRequest(p, lang))
                        .append("\n")
                        .append("    }\n\n");
            }
            k.append(KOTLIN_CALLER_HELPERS).append(kotlinReadBack(tx));
            if (system) k.append(KOTLIN_SYSTEM_ROWS);
            return k.toString();
        }
        k.append("    /**\n")
                .append("     * Signs in a principal of its own for a test of @access: ")
                .append(article(p.entity))
                .append(p.entity)
                .append(" made as the\n")
                .append("     * application itself (CurrentUser.runAsSystem) with this role")
                .append(p.role == null ? " - it has none to set -" : ", as its " + p.role + " sends it,")
                .append("\n")
                .append("     * and signed in through the generated sign-in, as signIn() signs in the administrator.\n")
                .append("     * Sign in your way here if the application does.\n")
                .append("     */\n")
                .append("    protected open fun signIn(role: String?): Caller {\n")
                .append("        val principal = ")
                .append(p.body)
                .append('\n');
        if (p.role != null) {
            k.append("        if (role != null) principal[")
                    .append(lang.string(p.role))
                    .append("] = role\n");
        }
        k.append("        val made = asSystem(MockMvcRequestBuilders.post(")
                .append(p.constant)
                .append(")\n")
                .append("            .contentType(MediaType.APPLICATION_JSON).content(json(principal)))\n")
                .append(
                        "        Assertions.assertTrue(ok(made)) { \"the principal to sign in as was not made: \" + answer(made) }\n")
                .append("        val signedInAs = mvc.perform(request(MockMvcRequestBuilders.post(")
                .append(p.constant)
                .append(" + \"/signin\")\n")
                .append("            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)\n")
                .append("            .content(json(obj(")
                .append(lang.string(p.login))
                .append(", principal[")
                .append(lang.string(p.login))
                .append("], ")
                .append(lang.string(p.password))
                .append(", principal[")
                .append(lang.string(p.password))
                .append("]))))).andReturn()\n")
                .append(
                        "        Assertions.assertTrue(ok(signedInAs)) { \"the generated sign-in refused the principal: \" + answer(signedInAs) }\n")
                .append("        return Caller(value(made, ")
                .append(lang.string(p.key))
                .append("), signedInAs.request.getSession(false) as MockHttpSession?, signedInAs.response.cookies)\n")
                .append("    }\n\n");
        if (signInAnswer) {
            k.append(SIGN_IN_ANSWER_DOC)
                    .append("    protected fun signInAnswer(role: String?): MvcResult {\n")
                    .append("        val principal = ")
                    .append(p.body)
                    .append('\n');
            if (p.role != null) {
                k.append("        if (role != null) principal[")
                        .append(lang.string(p.role))
                        .append("] = role\n");
            }
            k.append("        val made = asSystem(MockMvcRequestBuilders.post(")
                    .append(p.constant)
                    .append(")\n")
                    .append("            .contentType(MediaType.APPLICATION_JSON).content(json(principal)))\n")
                    .append(
                            "        Assertions.assertTrue(ok(made)) { \"the principal to sign in as was not made: \" + answer(made) }\n")
                    .append("        return ")
                    .append(signInRequest(p, lang))
                    .append('\n')
                    .append("    }\n\n");
        }
        k.append(KOTLIN_CALLER_HELPERS).append(kotlinReadBack(tx));
        if (system) k.append(KOTLIN_SYSTEM_ROWS);
        return k.toString();
    }

    /** The requests and checks of the @access tests (Kotlin). */
    private static final String KOTLIN_CALLER_HELPERS = ""
            + "    /** The request as this caller - or as a visitor, for null: with what request(...) adds, and no other session. */\n"
            + "    protected fun sentBy(caller: Caller?, builder: MockHttpServletRequestBuilder): MvcResult {\n"
            + "        builder.accept(MediaType.APPLICATION_JSON)\n"
            + "        caller?.session?.let { builder.session(it) }\n"
            + "        if (caller != null && caller.cookies.isNotEmpty()) builder.cookie(*caller.cookies)\n"
            + "        return mvc.perform(request(builder)).andReturn()\n"
            + "    }\n"
            + "\n"
            + "    protected fun reading(path: String, id: Any?): MockHttpServletRequestBuilder = MockMvcRequestBuilders.get(\"$path/$id\")\n"
            + "\n"
            + "    protected fun searching(path: String, body: Any?): MockHttpServletRequestBuilder =\n"
            + "        MockMvcRequestBuilders.post(\"$path/search\").contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "\n"
            + "    protected fun creating(path: String, body: Any?): MockHttpServletRequestBuilder =\n"
            + "        MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "\n"
            + "    /** An update of the row the body names by its key: a let-in case sends the key alone, a refused one the model's row where the model makes the rows. */\n"
            + "    protected fun updating(path: String, body: Any?): MockHttpServletRequestBuilder =\n"
            + "        MockMvcRequestBuilders.put(path).contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "\n"
            + "    protected fun deleting(path: String, id: Any?): MockHttpServletRequestBuilder = MockMvcRequestBuilders.delete(\"$path/$id\")\n"
            + "\n"
            + "    /** PUT path/batch: a list of the rows to update, each named by its key. */\n"
            + "    protected fun batchUpdating(path: String, body: Any?): MockHttpServletRequestBuilder =\n"
            + "        MockMvcRequestBuilders.put(\"$path/batch\").contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "\n"
            + "    /** POST path/delete: a list of the keys of the rows to delete, each as an object. */\n"
            + "    protected fun batchDeleting(path: String, body: Any?): MockHttpServletRequestBuilder =\n"
            + "        MockMvcRequestBuilders.post(\"$path/delete\").contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "\n"
            + "    protected fun commanding(path: String, id: Any?, command: String, body: Any?): MockHttpServletRequestBuilder {\n"
            + "        val builder = MockMvcRequestBuilders.post(\"$path/$id/$command\")\n"
            + "        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "        return builder\n"
            + "    }\n"
            + "\n"
            + "    /** A row this caller makes, and its key: let in (assertAllowed says how it fails or is aborted). */\n"
            + "    protected fun createdIdBy(caller: Caller?, path: String, body: Any?, key: String): Any {\n"
            + "        val made = sentBy(caller, creating(path, body))\n"
            + "        assertAllowed(made)\n"
            + "        return value(made, key) ?: Assertions.fail<Any>(\"POST $path answered no $key: \" + answer(made))\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * Let in: 2xx. Refused as @access refuses - 401, 403, or 404 not-found for a row the caller\n"
            + "     * may not see - or failed (5xx), the test fails; refused by another rule of the\n"
            + "     * application's own (a reference to a row it needs, say), it is aborted with the reason, as\n"
            + "     * succeeded says.\n"
            + "     */\n"
            + "    protected fun assertAllowed(result: MvcResult) {\n"
            + "        val status = result.response.status\n"
            + "        val code = code(result)\n"
            + "        if (status == 401 || status == 403 || (status == 404 && (code == null || code == \"not-found\"))) {\n"
            + "            Assertions.fail<Unit>(\"let in by @access, and refused: \" + answer(result))\n"
            + "        }\n"
            + "        succeeded(result, \"the request\")\n"
            + "    }\n"
            + "\n"
            + "    /** Refused by @access: this status, and this problem code where the answer carries one. */\n"
            + "    protected fun assertDenied(result: MvcResult, status: Int, expected: String) {\n"
            + "        Assertions.assertEquals(status, result.response.status) { \"expected $status $expected: \" + answer(result) }\n"
            + "        val sent = code(result)\n"
            + "        if (sent != null) Assertions.assertEquals(expected, sent) { answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The search let the caller in, and its answer holds the row of this key. */\n"
            + "    protected fun assertFinds(result: MvcResult, key: String, id: Any?) {\n"
            + "        assertAllowed(result)\n"
            + "        Assertions.assertTrue(keysOf(result, key).contains(id.toString())) { \"the search does not hold $key $id: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The search let the caller in, and its answer does not hold the row of this key. */\n"
            + "    protected fun assertMisses(result: MvcResult, key: String, id: Any?) {\n"
            + "        assertAllowed(result)\n"
            + "        Assertions.assertFalse(keysOf(result, key).contains(id.toString())) { \"the search holds $key $id: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The keys of the rows a search answered: those of its page, or of the list it is. */\n"
            + "    protected fun keysOf(result: MvcResult, key: String): List<String> {\n"
            + "        var rows: Any? = try {\n"
            + "            JsonPath.read<Any?>(body(result), \"\\$.content\")\n"
            + "        } catch (notAPage: RuntimeException) {\n"
            + "            null\n"
            + "        }\n"
            + "        if (rows !is List<*>) {\n"
            + "            rows = try {\n"
            + "                JsonPath.read<Any?>(body(result), \"\\$\")\n"
            + "            } catch (notAList: RuntimeException) {\n"
            + "                null\n"
            + "            }\n"
            + "        }\n"
            + "        return (rows as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { it[key].toString() }\n"
            + "    }\n"
            + "\n";

    /** The requests, the checks and the values every contract test uses (Kotlin). */
    private static final String KOTLIN_HELPERS = ""
            + "    protected fun post(path: String, body: Any?): MvcResult =\n"
            + "        perform(MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON).content(json(body)))\n"
            + "\n"
            + "    /** A command of the row: POST path/{id}/command, with its parameters when it takes any. */\n"
            + "    protected fun command(path: String, id: Any?, command: String, body: Any?): MvcResult {\n"
            + "        val builder = MockMvcRequestBuilders.post(\"$path/$id/$command\")\n"
            + "        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(json(body))\n"
            + "        return perform(builder)\n"
            + "    }\n"
            + "\n"
            + "    /**\n"
            + "     * A row the test needs: made, or the test is aborted with the reason - a row the\n"
            + "     * application refuses to make (a rule of its own) is no regression of what is tested.\n"
            + "     */\n"
            + "    protected fun create(path: String, body: Any?): MvcResult {\n"
            + "        val made = post(path, body)\n"
            + "        succeeded(made, \"POST $path, a row the test needs,\")\n"
            + "        return made\n"
            + "    }\n"
            + "\n"
            + "    /** A row made, and its key as the answer says it. */\n"
            + "    protected fun createdId(path: String, body: Any?, key: String): Any {\n"
            + "        val made = create(path, body)\n"
            + "        return value(made, key) ?: Assertions.fail<Any>(\"POST $path answered no $key: \" + answer(made))\n"
            + "    }\n"
            + "\n"
            + "    /** A step to the state the test starts from: given, or the test is aborted when a rule of the application's refuses it. */\n"
            + "    protected fun given(step: MvcResult) = succeeded(step, \"a step to the state the test starts from\")\n"
            + "\n"
            + "    /** The command was given: 2xx. */\n"
            + "    protected fun assertMoved(result: MvcResult) = succeeded(result, \"the command\")\n"
            + "\n"
            + "    /**\n"
            + "     * 2xx. Refused by a rule of the application's own - a check its code makes, a unique value\n"
            + "     * someone holds - the test is aborted with the reason; refused for what the model declares (a\n"
            + "     * field, an invariant, a state) or failed (5xx), it fails: that is what the tests are about.\n"
            + "     */\n"
            + "    private fun succeeded(result: MvcResult, what: String) {\n"
            + "        if (ok(result)) return\n"
            + "        if (refused(result) && !declared(code(result))) {\n"
            + "            skip(\"$what was refused by a rule of the application: \" + answer(result))\n"
            + "        }\n"
            + "        Assertions.fail<Unit>(\"$what failed: \" + answer(result))\n"
            + "    }\n"
            + "\n"
            + "    /** Whether a refusal is one the model declares: a field's constraint (invalid), an invariant, a lifecycle. */\n"
            + "    protected fun declared(code: String?): Boolean =\n"
            + "        code == \"invalid\" || (code != null && (code.startsWith(\"invariant.\") || code.startsWith(\"state.\")))\n"
            + "\n"
            + "    /** The row was made: 2xx (refused as succeeded says). */\n"
            + "    protected fun assertCreated(result: MvcResult) = succeeded(result, \"the row\")\n"
            + "\n"
            + "    /** Aborts the test with the reason - in the report, and in the output, which a build's XML report keeps. */\n"
            + "    protected fun skip(reason: String) {\n"
            + "        println(\"[contract test skipped] \" + reason)\n"
            + "        Assumptions.abort<Unit>(reason)\n"
            + "    }\n"
            + "\n"
            + "    /** Refused with this status and the problem's code. */\n"
            + "    protected fun assertRefused(result: MvcResult, status: Int, expected: String) {\n"
            + "        Assertions.assertEquals(status, result.response.status) { \"expected $status $expected: \" + answer(result) }\n"
            + "        Assertions.assertEquals(expected, code(result)) { answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** Refused (400) for this field, with this constraint's code: NotNull, Size, Min ... */\n"
            + "    protected fun assertFieldError(result: MvcResult, field: String, code: String) {\n"
            + "        Assertions.assertEquals(400, result.response.status) { \"expected 400 $field $code: \" + answer(result) }\n"
            + "        for (error in fieldErrors(result)) {\n"
            + "            if (field == error[\"field\"] && code == error[\"code\"]) return\n"
            + "        }\n"
            + "        Assertions.fail<Unit>(\"expected the field error $field $code: \" + answer(result))\n"
            + "    }\n"
            + "\n"
            + "    /** The answer shows this value for the field. */\n"
            + "    protected fun assertValue(result: MvcResult, field: String, expected: Any?) {\n"
            + "        Assertions.assertEquals(expected.toString(), value(result, field).toString()) { \"$field: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** The answer shows the field set: a @stamp written by the move. */\n"
            + "    protected fun assertStamped(result: MvcResult, field: String) {\n"
            + "        Assertions.assertNotNull(value(result, field)) { \"$field is not set: \" + answer(result) }\n"
            + "    }\n"
            + "\n"
            + "    /** A field of the answer, or null. */\n"
            + "    protected fun value(result: MvcResult, field: String): Any? =\n"
            + "        try {\n"
            + "            JsonPath.read<Any?>(body(result), \"\\$['$field']\")\n"
            + "        } catch (notThere: RuntimeException) {\n"
            + "            null\n"
            + "        }\n"
            + "\n"
            + "    /** The problem's code, or null. */\n"
            + "    protected fun code(result: MvcResult): String? = value(result, \"code\")?.toString()\n"
            + "\n"
            + "    private fun fieldErrors(result: MvcResult): List<Map<String, Any?>> =\n"
            + "        try {\n"
            + "            JsonPath.read<List<Map<String, Any?>>>(body(result), \"\\$.fieldErrors\")\n"
            + "        } catch (none: RuntimeException) {\n"
            + "            emptyList()\n"
            + "        }\n"
            + "\n"
            + "    protected fun body(result: MvcResult): String = result.response.getContentAsString(StandardCharsets.UTF_8)\n"
            + "\n"
            + "    /** The status and the body, for a message. */\n"
            + "    protected fun answer(result: MvcResult): String = \"${result.response.status} \" + body(result)\n"
            + "\n"
            + "    protected fun ok(result: MvcResult): Boolean = result.response.status in 200..299\n"
            + "\n"
            + "    protected fun refused(result: MvcResult): Boolean = result.response.status in 400..499\n"
            + "\n"
            + "    // ---- values\n"
            + "\n"
            + "    /** Text of exactly this length, unique in the run. */\n"
            + "    protected fun text(length: Int): String {\n"
            + "        val unique = java.lang.Long.toString(SEQUENCE.incrementAndGet(), 36)\n"
            + "        if (unique.length >= length) return unique.substring(unique.length - length)\n"
            + "        return \"0\".repeat(length - unique.length) + unique\n"
            + "    }\n"
            + "\n"
            + "    /** An email address of exactly this length, unique in the run. */\n"
            + "    protected fun email(length: Int): String {\n"
            + "        if (length < 6) return text(length)\n"
            + "        val local = text(minOf(64, length - 5))\n"
            + "        val rest = length - local.length - 1\n"
            + "        val domain = StringBuilder(\"io\")\n"
            + "        while (domain.length < rest) {\n"
            + "            val room = rest - domain.length - 1\n"
            + "            val label = if (room > 63) (if (room - 64 >= 1) 63 else 62) else room\n"
            + "            domain.insert(0, \"x\".repeat(label) + \".\")\n"
            + "        }\n"
            + "        return \"$local@$domain\"\n"
            + "    }\n"
            + "\n"
            + "    protected fun num(value: String): BigDecimal = BigDecimal(value)\n"
            + "\n"
            + "    /** A number of its own for each row: from the first, in whole steps, within as many as the bounds hold. */\n"
            + "    protected fun serial(first: String, span: Long): BigDecimal =\n"
            + "        BigDecimal(first).add(BigDecimal.valueOf(SEQUENCE.incrementAndGet() % span))\n"
            + "\n"
            + "    /**\n"
            + "     * The pattern's value, of its own for each row: each position given an alphabet takes one of\n"
            + "     * its characters (each was checked against the pattern when the test was written).\n"
            + "     */\n"
            + "    protected fun vary(sample: String, vararg alphabets: String): String {\n"
            + "        var n = SEQUENCE.incrementAndGet()\n"
            + "        val text = sample.toCharArray()\n"
            + "        var i = alphabets.size - 1\n"
            + "        while (i >= 0 && n > 0) {\n"
            + "            val alphabet = alphabets[i]\n"
            + "            if (alphabet.isNotEmpty()) {\n"
            + "                text[i] = alphabet[(n % alphabet.length).toInt()]\n"
            + "                n /= alphabet.length\n"
            + "            }\n"
            + "            i--\n"
            + "        }\n"
            + "        return String(text)\n"
            + "    }\n"
            + "\n"
            + "    /** A JSON object: name, value, name, value ... */\n"
            + "    protected fun obj(vararg namesAndValues: Any?): MutableMap<String, Any?> {\n"
            + "        val obj = LinkedHashMap<String, Any?>()\n"
            + "        var i = 0\n"
            + "        while (i + 1 < namesAndValues.size) {\n"
            + "            obj[namesAndValues[i] as String] = namesAndValues[i + 1]\n"
            + "            i += 2\n"
            + "        }\n"
            + "        return obj\n"
            + "    }\n"
            + "\n"
            + "    protected fun list(vararg items: Any?): MutableList<Any?> = items.toMutableList()\n"
            + "\n"
            + "    /** The body with one field set - or sent as null. */\n"
            + "    protected fun withValue(body: MutableMap<String, Any?>, field: String, value: Any?): MutableMap<String, Any?> {\n"
            + "        body[field] = value\n"
            + "        return body\n"
            + "    }\n"
            + "\n"
            + "    /** The value as JSON: maps, lists, text, numbers, booleans and null. */\n"
            + "    protected fun json(value: Any?): String = when (value) {\n"
            + "        null -> \"null\"\n"
            + "        is BigDecimal -> value.toPlainString()\n"
            + "        is Number, is Boolean -> value.toString()\n"
            + "        is Map<*, *> -> value.entries.joinToString(\",\", \"{\", \"}\") { json(it.key.toString()) + \":\" + json(it.value) }\n"
            + "        is Collection<*> -> value.joinToString(\",\", \"[\", \"]\") { json(it) }\n"
            + "        else -> {\n"
            + "            val text = StringBuilder(\"\\\"\")\n"
            + "            for (ch in value.toString()) {\n"
            + "                when {\n"
            + "                    ch == '\"' || ch == '\\\\' -> text.append('\\\\').append(ch)\n"
            + "                    ch < ' ' -> text.append(String.format(\"\\\\u%04x\", ch.code))\n"
            + "                    else -> text.append(ch)\n"
            + "                }\n"
            + "            }\n"
            + "            text.append('\"').toString()\n"
            + "        }\n"
            + "    }\n";

    private void skip(String why) {
        if (!skipped.contains(why)) skipped.add(why);
    }

    /** The summary line: contract tests: 132 written, 4 skipped (Quote.lines: ...). */
    String summary() {
        StringBuilder sb = new StringBuilder("contract tests: ")
                .append(written)
                .append(" written, ")
                .append(skipped.size())
                .append(" skipped");
        if (!skipped.isEmpty())
            sb.append(" (").append(String.join("; ", skipped)).append(')');
        return sb.toString();
    }

    // ---- the two languages -------------------------------------------------------------

    /** What is written differently in Java and Kotlin: a statement, a value, a string. */
    static final class Lang {
        final boolean kotlin;

        Lang(boolean kotlin) {
            this.kotlin = kotlin;
        }

        String stmt(String code) {
            return kotlin ? code : code + ";";
        }

        String val(String name, String expression) {
            return kotlin ? "val " + name + " = " + expression : (typeOf(name) + " " + name + " = " + expression + ";");
        }

        /** A text: String sent = email(24); */
        String text(String name, String expression) {
            return kotlin ? "val " + name + " = " + expression : "String " + name + " = " + expression + ";";
        }

        /** A key: Object first = createdId(...); */
        String object(String name, String expression) {
            return typed("Object", name, expression);
        }

        /** A body: Map<String, Object> search = obj(...); */
        String map(String name, String expression) {
            return typed("Map<String, Object>", name, expression);
        }

        /** A value of a Java type, inferred in Kotlin: long rows = ...; */
        String typed(String javaType, String name, String expression) {
            return kotlin ? "val " + name + " = " + expression : javaType + " " + name + " = " + expression + ";";
        }

        /** A caller signIn(role) signed in: Caller owner = signIn("U"); */
        String caller(String name, String expression) {
            return kotlin ? "val " + name + " = " + expression : "Caller " + name + " = " + expression + ";";
        }

        private static String typeOf(String name) {
            return "id".equals(name) ? "Object" : "MvcResult";
        }

        String importLine(String fqcn) {
            return kotlin ? "import " + fqcn + "\n" : "import " + fqcn + ";\n";
        }

        /** A string literal: quotes and backslashes escaped, $ too in Kotlin, anything past ASCII as \\uXXXX. */
        String string(String text) {
            StringBuilder sb = new StringBuilder("\"");
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (ch == '"' || ch == '\\') sb.append('\\').append(ch);
                else if (ch == '$' && kotlin) sb.append("\\$");
                else if (ch == '\n') sb.append("\\n");
                else if (ch == '\t') sb.append("\\t");
                else if (ch < 0x20 || ch > 0x7e) sb.append(String.format("\\u%04x", (int) ch));
                else sb.append(ch);
            }
            return sb.append('"').toString();
        }
    }
}
