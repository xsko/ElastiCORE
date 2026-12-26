package io.elasticore.base.model.pub.rules.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.verify.ListTableForms.Form;
import jakarta.persistence.Converter;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Version;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.BootstrapServiceRegistryBuilder;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.persister.collection.AbstractCollectionPersister;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The lists of value objects and @abstract classes under Hibernate itself, on the generated DDL: every form there is
 * ({@link ListTableForms}) either stops the build, or each place has the rows written to it and no others, whatever the
 * places beside it do. Run on Hibernate 6 with Spring Boot 3 and on Hibernate 7 with Spring Boot 4: a sample of the forms
 * in every build, all of them where ELCORE_NIGHTLY is true (some minutes for each kind of list).
 */
public class ListTablesOnHibernateTest {

    private static final boolean SEVEN = Version.getVersionString().startsWith("7");

    /** Which class a message is of, by the number of its form. */
    private static final Pattern OF_A_FORM = Pattern.compile("\\[[Cc]rm] (?:[A-Z][a-z]+)(\\d+)\\W");

    private static final Pattern SAID = Pattern.compile("([\\w.]+) is in the table (\\w+)");

    @TempDir
    Path folder;

    private String log;

    @ParameterizedTest(name = "orm.xml: {0}")
    @ValueSource(booleans = {false, true})
    void eachPlaceHasItsOwnRowsInASampleOfTheForms(boolean xml) throws Exception {
        eachPlaceHasItsOwnRows("hexagonal", xml, ListTableForms.sample());
    }

    @EnabledIfEnvironmentVariable(named = "ELCORE_NIGHTLY", matches = "true")
    @ParameterizedTest(name = "{0}, {1}, orm.xml: {2}")
    @CsvSource({
        "codes, hexagonal, false",
        "codes, hexagonal, true",
        "texts, hexagonal, false",
        "texts, hexagonal, true",
        "values, hexagonal, false",
        "values, hexagonal, true",
        "references, hexagonal, false",
        "references, hexagonal, true",
        "references, layered, false"
    })
    void eachPlaceHasItsOwnRowsInEveryForm(String kind, String architecture, boolean xml) throws Exception {
        eachPlaceHasItsOwnRows(architecture, xml, ListTableForms.of(kind));
    }

    private void eachPlaceHasItsOwnRows(String architecture, boolean xml, List<Form> all) throws Exception {
        List<Form> forms = new ArrayList<>(all);
        Map<String, String> stopped = new TreeMap<>();
        while (generate(architecture, xml, forms) != 0) {
            Map<Integer, String> of = new HashMap<>();
            for (String failure : ModelCheck.failures()) {
                Matcher form = OF_A_FORM.matcher(failure);
                if (form.find()) of.putIfAbsent(Integer.parseInt(form.group(1)), failure);
            }
            assertThat(of).as(log).isNotEmpty();
            for (Form form : List.copyOf(forms)) {
                if (!of.containsKey(form.number())) continue;
                stopped.put(form.kind() + ": " + form.name(), of.get(form.number()));
                forms.remove(form);
            }
        }
        // From orm.xml Hibernate 7 reads one table alone of a value's lists: where two need a name, the build stops.
        assertThat(stopped.isEmpty()).as(stopped.toString()).isEqualTo(!(xml && SEVEN));
        assertThat(stopped.values()).allSatisfy(message -> assertThat(message)
                .contains("Write the mapping as annotations")
                .contains("hold the lists on"));
        assertThat(forms.size()).isGreaterThan(all.size() / 3);

        try (URLClassLoader classes = compile();
                SessionFactory factory = factory(classes, xml)) {
            new Rows(factory, classes).check(forms, said());
        }
    }

    // ---- two lists the model puts into one table --------------------------------------

    /** The sentence of two lists in one table, and in it the line it says to write: on which list, or on one of them. */
    private static final Pattern WRITE = Pattern.compile(
            "\\[[Cc]rm] (.*?) (?:are the same rows of|both write) table .*?(?:give one a|Give ([\\w.]+) .*?:) (@jpa:[\\w.]+\\()");

    /**
     * Two lists in one table.
     *
     * @param lists their paths, {@code Store.helpers}
     * @param lines what the DSL has of each
     * @param words what the brackets of the build's word are given: a condition of each, or the table of the one named
     * @param stored whether a row of each can be stored before the word is written
     */
    record Two(String name, List<String> lists, Map<String, String> lines, List<String> words, boolean stored) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static final String CREW =
            " @ManyToMany @jpa:JoinTable(name=\"crew\", joinColumns=@jakarta.persistence.JoinColumn(name=\"store_id\"),"
                    + " inverseJoinColumns=@jakarta.persistence.JoinColumn(name=\"clerk_id\"))";
    private static final String MARKS = " @jpa:ElementCollection @jpa:CollectionTable(name=\"marks\","
            + " joinColumns=@jakarta.persistence.JoinColumn(name=\"store_id\")) @jpa:Column(name=\"word\")";

    static Stream<Two> twoListsInOneTable() {
        List<String> ofAStore = List.of("Store.helpers", "Store.guests");
        List<String> ofTwo = List.of("Store.helpers", "Desk.guests");
        String named = "List<Clerk> @ManyToMany @jpa:JoinTable(name=\"crew\")";
        return Stream.of(
                two(
                        "the same clerks",
                        ofAStore,
                        "List<Clerk>" + CREW,
                        List.of("\"clerk_id = 1\"", "\"clerk_id <> 1\""),
                        true),
                two(
                        "the same words",
                        ofAStore,
                        "List<String>" + MARKS,
                        List.of("\"word = 'a'\"", "\"word <> 'a'\""),
                        true),
                two(
                        "the same codes",
                        ofAStore,
                        "List<Grade> @jpa:CollectionTable(name=\"marks\", joinColumns=@jakarta.persistence.JoinColumn(name=\"store_id\"))",
                        List.of("\"code = 'a1'\"", "\"code <> 'a1'\""),
                        true),
                two("a column each", ofAStore, named, List.of("name=\"apart\""), false),
                two("two entities", ofTwo, named, List.of("name=\"apart\""), false),
                two(
                        "words of two entities",
                        ofTwo,
                        "List<String> @jpa:ElementCollection @jpa:CollectionTable(name=\"marks\")",
                        List.of("name=\"apart\""),
                        false));
    }

    private static Two two(String name, List<String> lists, String line, List<String> words, boolean stored) {
        Map<String, String> lines = new TreeMap<>();
        for (String list : lists) lines.put(list, line);
        return new Two(name, lists, lines, words, stored);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("twoListsInOneTable")
    void whatTheBuildSaysToWriteOfTwoListsInOneTable(Two two) throws Exception {
        for (boolean xml : new boolean[] {false, true}) {
            assertThat(generate("hexagonal", xml, model(two.lines()))).as(log).isZero();
            Matcher said = WRITE.matcher(log);
            assertThat(said.find()).as(log).isTrue();
            assertThat(said.group(1)).contains(two.lists());
            String on = said.group(2);
            String word = said.group(3);
            try (URLClassLoader classes = compile();
                    SessionFactory factory = factory(classes, xml)) {
                Rows rows = new Rows(factory, classes);
                rows.clerks();
                for (String list : two.lists()) {
                    Map<String, Integer> alone = Map.of(list, two.lists().indexOf(list));
                    if (two.stored()) rows.store(alone);
                    else
                        assertThatThrownBy(() -> rows.store(alone))
                                .hasStackTraceContaining("NULL not allowed for column");
                }
            }

            Map<String, String> lines = new TreeMap<>(two.lines());
            if (on == null) {
                for (int i = 0; i < 2; i++) {
                    String written = " " + word + two.words().get(i) + ")";
                    lines.computeIfPresent(two.lists().get(i), (list, line) -> line + written);
                }
            } else {
                String written = word + two.words().get(0) + ")";
                lines.computeIfPresent(on, (list, line) -> line.replaceAll("@jpa:\\w+Table\\(.*\\)", written));
            }
            assertThat(generate("hexagonal", xml, model(lines))).as(log).isZero();
            assertThat(WRITE.matcher(log).find()).as(log).isFalse();
            try (URLClassLoader classes = compile();
                    SessionFactory factory = factory(classes, xml)) {
                Rows rows = new Rows(factory, classes);
                rows.clerks();
                rows.eachItsOwn(two.lists());
            }
        }
    }

    /** The sentence the build stops with where two lists get one table by themselves, and in it the line to write. */
    private static final Pattern NAME =
            Pattern.compile("Give ([\\w.]+) a table of its own: (@jpa:\\w+\\(name=)\"\\.\\.\\.\"\\)");

    @ParameterizedTest
    @ValueSource(strings = {"codes", "texts", "values", "references"})
    void whatTheBuildSaysToWriteWhereItStops(String kind) throws Exception {
        List<String> lists = List.of("Store.homeItems", "StoreHome.items");
        for (boolean xml : new boolean[] {false, true}) {
            Map<String, String> lines = new TreeMap<>();
            for (String list : lists) lines.put(list, ListTableForms.LISTS.get(kind));
            assertThat(generate("hexagonal", xml, model(lines))).as(log).isNotZero();
            Matcher said = NAME.matcher(ModelCheck.failures().toString());
            assertThat(said.find()).as(log).isTrue();
            assertThat(said.group(1)).isEqualTo(lists.get(1));
            String written = " " + said.group(2) + "\"apart\")";
            lines.computeIfPresent(said.group(1), (list, line) -> line + written);
            assertThat(generate("hexagonal", xml, model(lines))).as(log).isZero();
            assertThat(log).doesNotContain("the same rows");
            try (URLClassLoader classes = compile();
                    SessionFactory factory = factory(classes, xml)) {
                Rows rows = new Rows(factory, classes);
                assertThat(rows.tableOf(said.group(1))).isEqualTo("apart");
                rows.clerks();
                rows.eachItsOwn(lists);
            }
        }
    }

    // ---- a reference in a value object, by the key of the row it names -----------------------------------

    @ParameterizedTest
    @CsvSource({"layered, false", "ddd, false", "hexagonal, false", "hexagonal, true"})
    void aRowWithoutTheValueIsReadWhateverKeyTheValueNames(String architecture, boolean xml) throws Exception {
        StringBuilder model = new StringBuilder("entity:\n" + KeyKindsTest.KEYED_BY);
        for (String form : List.of("", " @fetch(LAZY)")) {
            for (int i = 0; i < KeyKindsTest.KEYS.length; i++) {
                String[] key = KeyKindsTest.KEYS[i];
                String n = i + (form.isEmpty() ? "Read" : "Lazy");
                model.append("  Card" + n + ":\n    meta: entity @root @jpa:SQLRestriction(\"gone = 0\")" + key[2]
                        + "\n    fields:\n      " + key[1] + "\n      gone: int @column(gone)\n");
                model.append("  Place" + n + ":\n    meta: entity @embeddable\n    fields:\n      street: string(20)\n"
                        + "      inside: Card" + n + "! @ManyToOne" + form + "\n");
                model.append("  Loan" + n + ":\n    meta: entity @root\n    fields:\n      loanId: long @id @sequence\n"
                        + "      place: Place" + n + " @embedded\n      home: Place" + n + " @embedded(home)\n");
            }
        }
        model.append(KeyKindsTest.LEVELS.substring(KeyKindsTest.LEVELS.indexOf("enumeration:")));
        assertThat(generate(architecture, xml, model.toString())).as(log).isZero();
        try (URLClassLoader classes = compile();
                SessionFactory factory = factory(classes, xml)) {
            Rows rows = new Rows(factory, classes);
            for (int i = 0; i < KeyKindsTest.KEYS.length; i++) {
                for (String form : List.of("Read", "Lazy")) {
                    Object loan = rows.made("Loan" + i + form);
                    rows.in(session -> session.persist(loan));
                    Object id = rows.get(loan, "loanId");
                    rows.in(session -> assertThat(session.find(loan.getClass(), id))
                            .as(KeyKindsTest.KEYS[i(loan)][0] + form)
                            .isNotNull());
                }
            }
        }
    }

    private static int i(Object loan) {
        return Integer.parseInt(loan.getClass().getSimpleName().replaceAll("\\D", ""));
    }

    /** The entities of the lists, {@code Store.helpers} a list of Store. */
    private static String model(Map<String, String> lines) {
        Map<String, String> entities = new TreeMap<>();
        lines.forEach((list, line) -> {
            String entity = list.substring(0, list.indexOf('.'));
            entities.putIfAbsent(
                    entity,
                    "  " + entity + ":\n    meta: entity @root\n    fields:\n      "
                            + entity.substring(0, 1).toLowerCase(Locale.ROOT) + entity.substring(1)
                            + "Id: long @id @sequence\n");
            entities.computeIfPresent(
                    entity, (e, text) -> text + "      " + list.substring(list.indexOf('.') + 1) + ": " + line + "\n");
        });
        return ListTableForms.HEAD + String.join("", entities.values());
    }

    /** What the build says of the tables: entity.path -> table. */
    private Map<String, String> said() {
        Map<String, String> said = new TreeMap<>();
        for (String line : log.split("\n")) {
            Matcher entity = Pattern.compile("\\[[Cc]rm] (\\w+):").matcher(line);
            if (!entity.find()) continue;
            Matcher table = SAID.matcher(line);
            while (table.find()) said.put(entity.group(1) + "." + table.group(1), table.group(2));
        }
        return said;
    }

    // ---- the project ------------------------------------------------------------

    private Path project;

    private int generate(String architecture, boolean xml, List<Form> forms) throws IOException {
        StringBuilder model = new StringBuilder(ListTableForms.HEAD);
        for (Form form : forms) model.append(form.classes());
        return generate(architecture, xml, model.toString());
    }

    private int generate(String architecture, boolean xml, String model) throws IOException {
        project = Files.createTempDirectory(folder, "forms");
        Path domain = project.resolve("src/main/resources/blueprint/crm");
        Files.createDirectories(domain.resolve("model"));
        Files.writeString(
                domain.resolve("env.yml"),
                "elasticore:\n  enable: true\n  config:\n    domainName: crm\n    framework: springboot\n    mode: jpa\n"
                        + "    j2ee: jakarta\n" + (xml ? "    mapping: xml\n" : "")
                        + "  namespace:\n    base: io.acme.crm\n");
        Files.writeString(domain.resolve("model/model.yml"), model);

        Properties saved = new Properties();
        saved.putAll(System.getProperties());
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            System.setProperty("elasticore.base.path", project.toString());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty("elasticore.rules.v3", "true");
            System.setProperty("elasticore.springBoot", SEVEN ? "4" : "3");
            System.setProperty("elasticore.ddl.databases", "h2");
            SourceCode.resetWarnings();
            ModelCheck.reset();
            System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
            return CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setProperties(saved);
            log = bytes.toString(StandardCharsets.UTF_8).replaceAll("\u001b\\[\\d+m", "");
        }
    }

    /** The entities' classes and the converters of their enumerations, as the project's build compiles them. */
    private URLClassLoader compile() throws IOException {
        List<String> arguments = new ArrayList<>(List.of("-nowarn", "-encoding", "UTF-8", "-parameters"));
        String path = System.getProperty("java.class.path");
        Path classes = Files.createTempDirectory(folder, "classes");
        arguments.addAll(List.of("-classpath", path, "-processorpath", path, "-d", classes.toString()));
        try (Stream<Path> all = Files.walk(project.resolve("src/main/java"))) {
            all.filter(file -> file.toString().endsWith("Converter.java")
                            || (file.getParent().endsWith("domain/model") && !file.endsWith("Q.java")))
                    .forEach(file -> arguments.add(file.toString()));
        }
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int code = compiler.run(null, null, errors, arguments.toArray(new String[0]));
        assertThat(code).as(errors.toString(StandardCharsets.UTF_8)).isZero();
        return new URLClassLoader(
                new URL[] {classes.toUri().toURL()}, getClass().getClassLoader());
    }

    // ---- Hibernate ----------------------------------------------------------------

    private SessionFactory factory(URLClassLoader classes, boolean xml) throws Exception {
        String url = "jdbc:h2:mem:lists" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        try (Connection c = DriverManager.getConnection(url);
                Statement st = c.createStatement()) {
            String ddl = Files.readString(project.resolve("src/main/resources/db/schema-h2.sql"));
            for (String statement : ddl.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!statement.isBlank()) st.execute(statement);
            }
        }
        StandardServiceRegistryBuilder settings = new StandardServiceRegistryBuilder(
                        new BootstrapServiceRegistryBuilder()
                                .applyClassLoader(classes)
                                .build())
                .applySetting("hibernate.connection.url", url)
                .applySetting("hibernate.hbm2ddl.auto", "validate")
                .applySetting("jakarta.persistence.validation.mode", "none")
                // Hibernate's own default beside Bean Validation, which every application has.
                .applySetting("hibernate.check_nullability", "false")
                .applySetting(
                        "hibernate.physical_naming_strategy",
                        SEVEN
                                ? "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl"
                                : "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                .applySetting(
                        "hibernate.implicit_naming_strategy",
                        SEVEN
                                ? "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"
                                : "org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy");
        MetadataSources sources = new MetadataSources(settings.build());
        if (xml) {
            try (InputStream mapping = Files.newInputStream(project.resolve("src/main/resources/META-INF/orm.xml"))) {
                sources.addInputStream(mapping);
            }
        }
        // As Spring Boot scans them: with orm.xml the converters alone have an annotation.
        Path root = Path.of(classes.getURLs()[0].toURI());
        try (Stream<Path> all = Files.walk(root)) {
            for (Path file : all.filter(f -> f.toString().endsWith(".class")).toList()) {
                String name = root.relativize(file).toString().replaceAll("[/\\\\]", ".");
                Class<?> type = classes.loadClass(name.substring(0, name.length() - ".class".length()));
                if (type.isAnnotationPresent(Entity.class)
                        || type.isAnnotationPresent(Embeddable.class)
                        || type.isAnnotationPresent(MappedSuperclass.class)
                        || type.isAnnotationPresent(Converter.class)) sources.addAnnotatedClass(type);
            }
        }
        return sources.buildMetadata().buildSessionFactory();
    }

    /** The rows of every form: what is written to one place, and what the others have then. */
    private final class Rows {
        private static final String MODEL = "io.acme.crm.domain.model.";

        private final SessionFactory factory;
        private final ClassLoader classes;
        private final Map<String, String> tables = new TreeMap<>();
        private final List<Object> clerks = new ArrayList<>();
        private final List<String> wrong = new ArrayList<>();

        /** What each list has to have: {@code Store12#1 home.items} -> its rows. */
        private final Map<String, String> rows = new LinkedHashMap<>();

        private final Map<String, Object> keys = new HashMap<>();
        private int written;

        Rows(SessionFactory factory, ClassLoader classes) {
            this.factory = factory;
            this.classes = classes;
            ((SessionFactoryImplementor) factory)
                    .getMappingMetamodel()
                    .forEachCollectionDescriptor(list -> tables.put(
                            list.getRole().substring(MODEL.length()),
                            ((AbstractCollectionPersister) list).getTableName()));
        }

        void clerks() {
            for (int i = 0; i < 3; i++) {
                Object clerk = made("Clerk");
                set(clerk, "name", "clerk " + i);
                clerks.add(clerk);
            }
            in(session -> clerks.forEach(session::persist));
        }

        /** A row of each entity with one item in each of its lists: the first clerk, code or word, or the second. */
        Map<String, Object> store(Map<String, Integer> items) {
            Map<String, Object> stored = new TreeMap<>();
            items.forEach((list, item) -> {
                String entity = list.substring(0, list.indexOf('.'));
                Object row = stored.computeIfAbsent(entity, this::made);
                set(row, list.substring(list.indexOf('.') + 1), new ArrayList<>(List.of(item(list, item))));
            });
            in(session -> stored.values().forEach(session::persist));
            return stored;
        }

        private Object item(String list, int item) {
            Field field = field(type(list.substring(0, list.indexOf('.'))), list.substring(list.indexOf('.') + 1));
            String type = field.getGenericType().getTypeName();
            if (type.contains("Clerk")) return clerks.get(item);
            if (type.contains("Grade")) return type("Grade").getEnumConstants()[item];
            String word = item == 0 ? "a" : "b";
            if (!type.contains("Pin")) return word;
            Object pin = made("Pin");
            set(pin, "word", word);
            return pin;
        }

        /** Each list has what was put into it, and keeps it when the other is emptied and filled again. */
        void eachItsOwn(List<String> lists) {
            Map<String, Object> stored = store(Map.of(lists.get(0), 0, lists.get(1), 1));
            reads(stored, lists, List.of(0), List.of(1));
            for (String list : lists) {
                boolean first = list.equals(lists.get(0));
                change(stored, list, List.of());
                reads(stored, lists, first ? List.of() : List.of(0), first ? List.of(1) : List.of());
                change(stored, list, List.of(item(list, first ? 0 : 1)));
                reads(stored, lists, List.of(0), List.of(1));
            }
        }

        private void change(Map<String, Object> stored, String list, List<Object> content) {
            in(session ->
                    set(at(session, stored, list), list.substring(list.indexOf('.') + 1), new ArrayList<>(content)));
        }

        private void reads(Map<String, Object> stored, List<String> lists, List<Integer> first, List<Integer> second) {
            in(session -> {
                for (String list : lists) {
                    List<Object> expected = new ArrayList<>();
                    for (int item : list.equals(lists.get(0)) ? first : second) expected.add(item(list, item));
                    Object is = get(at(session, stored, list), list.substring(list.indexOf('.') + 1));
                    assertThat(shown((Collection<?>) is)).as(list).isEqualTo(shown(expected));
                }
            });
        }

        private Object at(Session session, Map<String, Object> stored, String list) {
            String entity = list.substring(0, list.indexOf('.'));
            return session.find(type(entity), factory.getPersistenceUnitUtil().getIdentifier(stored.get(entity)));
        }

        void check(List<Form> forms, Map<String, String> said) throws Exception {
            clerks();
            for (Form form : forms) {
                int before = wrong.size();
                try {
                    check(form);
                } catch (Exception e) {
                    wrong.add(form.name() + ": " + e);
                }
                if (wrong.size() > before) wrong.add("    " + form.classes());
            }
            // The build's own sentence is what Hibernate does.
            said.forEach((list, table) -> {
                if (!table.equals(tableOf(list))) wrong.add(list + " is in " + tableOf(list) + ", not in " + table);
            });
            assertThat(wrong).isEmpty();
        }

        private String tableOf(String list) {
            String entity = list.substring(0, list.indexOf('.'));
            // A list of the entity above is in that one's table.
            for (Class<?> c = type(entity); c != Object.class; c = c.getSuperclass()) {
                String table = tables.get(c.getSimpleName() + list.substring(list.indexOf('.')));
                if (table != null) return table;
            }
            return null;
        }

        private void check(Form form) throws Exception {
            rows.clear();
            keys.clear();
            for (Map.Entry<String, List<String>> entity : form.lists().entrySet()) {
                List<String> own = new ArrayList<>();
                for (String list : entity.getValue()) own.add(tableOf(entity.getKey() + "." + list));
                if (own.contains(null) || own.stream().distinct().count() < own.size()) {
                    wrong.add(form.name() + ": " + entity + " are in " + own);
                }
                for (int n = 1; n < 3; n++) {
                    Object row = made(entity.getKey());
                    set(row, "name", "row");
                    if (form.key() == ListTableForms.Key.GIVEN) set(row, "storeId", 100L + written);
                    if (form.key() == ListTableForms.Key.TWO_FIELDS) {
                        set(row, "area", "a");
                        set(row, "no", (long) n);
                    }
                    for (String list : entity.getValue())
                        put(entity.getKey() + "#" + n, row, list, content(form.kind()));
                    in(session -> session.persist(row));
                    keys.put(
                            entity.getKey() + "#" + n,
                            factory.getPersistenceUnitUtil().getIdentifier(row));
                }
            }
            read(form, "written");
            for (Map.Entry<String, List<String>> entity : form.lists().entrySet()) {
                String at = entity.getKey() + "#1";
                for (String list : entity.getValue()) {
                    for (List<Object> content : List.of(content(form.kind()), List.of())) {
                        in(session -> put(at, session.find(type(entity.getKey()), keys.get(at)), list, content));
                        read(form, entity.getKey() + "." + list + " has " + content.size());
                    }
                }
            }
            for (String entity : form.lists().keySet()) {
                in(session -> session.remove(session.find(type(entity), keys.get(entity + "#1"))));
                rows.keySet().removeIf(list -> list.startsWith(entity + "#1 "));
                read(form, "without a row of " + entity);
            }
        }

        private void read(Form form, String when) {
            in(session -> rows.forEach((list, has) -> {
                String row = list.substring(0, list.indexOf(' '));
                Object at = session.find(type(row.substring(0, row.indexOf('#'))), keys.get(row));
                for (String step : list.substring(list.indexOf(' ') + 1).split("\\."))
                    at = at == null ? null : get(at, step);
                String is = shown((Collection<?>) at);
                if (!is.equals(has)) wrong.add(form.name() + ", " + when + ": " + list + " is " + is + " for " + has);
            }));
        }

        /** Other rows each time. */
        private List<Object> content(String kind) {
            int[][] some = {{0}, {1, 2}, {0, 2}, {1}, {0, 1}, {2}};
            List<Object> content = new ArrayList<>();
            int n = written++;
            for (int i : some[n % some.length]) {
                switch (kind) {
                    case "references" -> content.add(clerks.get(i));
                    case "codes" -> content.add(type("Grade").getEnumConstants()[i]);
                    case "texts" -> content.add(n + "-" + i);
                    default -> {
                        Object pin = made("Pin");
                        set(pin, "word", n + "-" + i);
                        content.add(pin);
                    }
                }
            }
            return content;
        }

        private String shown(Collection<?> list) {
            List<String> out = new ArrayList<>();
            if (list != null) {
                for (Object item : list) {
                    String type = item.getClass().getName();
                    out.add(String.valueOf(
                            type.startsWith(MODEL + "Clerk")
                                    ? factory.getPersistenceUnitUtil().getIdentifier(item)
                                    : type.equals(MODEL + "Pin") ? get(item, "word") : item));
                }
            }
            return out.stream().sorted().toList().toString();
        }

        /** Writes the list, in the values that are there or in new ones. */
        private void put(String row, Object entity, String list, List<Object> content) {
            Object at = entity;
            String[] steps = list.split("\\.");
            for (int i = 0; i < steps.length - 1; i++) {
                Object value = get(at, steps[i]);
                if (value == null) {
                    value = made(field(at.getClass(), steps[i]).getType().getSimpleName());
                    set(at, steps[i], value);
                }
                at = value;
            }
            set(at, steps[steps.length - 1], new ArrayList<>(content));
            rows.put(row + " " + list, shown(content));
        }

        private void in(Consumer<Session> work) {
            factory.inTransaction(work::accept);
        }

        private Class<?> type(String name) {
            try {
                return classes.loadClass(MODEL + name);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }

        private Object made(String type) {
            try {
                Constructor<?> constructor = type(type).getDeclaredConstructor();
                constructor.setAccessible(true);
                return constructor.newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        private Field field(Class<?> type, String name) {
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (!field.getName().equals(name)) continue;
                    field.setAccessible(true);
                    return field;
                }
            }
            throw new IllegalStateException(type + " has no field " + name);
        }

        private Object get(Object of, String field) {
            try {
                return field(of.getClass(), field).get(of);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        private void set(Object of, String field, Object value) {
            try {
                field(of.getClass(), field).set(of, value);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
