package io.elasticore.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Which rules ask for the fields a class declares itself ({@code ownFields()}, {@code getItems()} of an entity) and so
 * leave out what the entity takes over from a class it extends.
 *
 * <p>That is right where the declarations of one class file are written, or where the spec is a DTO's. Everywhere else -
 * what the API takes, the service checks, the table keeps, a document says - it was a defect each time: no PUT, no
 * lifecycle, a relation nobody stored. So each place is on this list with its reason. A test that fails here asks one
 * question of the call that is new: does an entity whose field an {@code @abstract} class declares have to do the same?
 * If so the call is {@code allFields()} or {@code rowFields()} - in a model {@code getAllFieldListMap()} - and
 * {@code DeclaredBesideInheritedTest} shows it with a case. If not, count it here.
 */
class OwnFieldsTest {

    private static final String CLASS_FILE = "the declarations of one class file";
    private static final String DTO = "the spec is a DTO's: the fields it has are all it has";
    private static final String VALUE = "a value object's class, or its parts with those it extends beside them";
    private static final String WHOLE = "a spec put together from every field the value or the row has";
    private static final String BOTH = "the own ones first, then allFields()";
    private static final String STAMP = "a @stamp without states: is said where it is written";
    private static final String MODEL =
            "the model walked class by class, an @abstract one too, or the parents walked with it";
    private static final String ENGINE = "a rule for a field runs for each field of the file";

    private static final Map<String, Integer> ASKED = new TreeMap<>();

    /** The file, how often it asks, and why it may. */
    private static void may(String file, int times, String why) {
        ASKED.merge(file, times, Integer::sum);
        if (why.isEmpty()) throw new IllegalArgumentException(file);
    }

    static {
        may("RuleEngine.java", 1, ENGINE);
        may("SourceCode.java", 1, ENGINE);

        may("base/EncryptRules.java", 1, CLASS_FILE + ": Kotlin's indexEncrypted() goes on to the parent's");
        may("base/EntityChecks.java", 1, CLASS_FILE + ": a reserved column is said where it is declared");
        may("base/HtmlRules.java", 1, CLASS_FILE + ": cleanHtml() goes on to the parent's");
        may("base/JpaEntityBaseRules.java", 1, CLASS_FILE + ": what a @transient field is annotated with");
        may("base/JpaIdentityRules.java", 2, CLASS_FILE + ": the key class of the entity that declares the key");
        may("ddd/DddCollectionRules.java", 3, CLASS_FILE + ": a list is private to the class that declares it");
        may("ddd/DddReferenceRules.java", 4, CLASS_FILE + ": how a relation is mapped, its setter and its key");
        may("lang/java/JpaEntityClassRules.java", 2, CLASS_FILE + ", of the 2.x-compatible output");
        may("lang/java/JpaEntityCompatFileRules.java", 1, CLASS_FILE + ", of the 2.x-compatible output");
        may("lang/java/JpaServiceCompatFileRules.java", 1, "2.x fetches the entity's own relations");
        may("lang/java/JpaEntityFileRules.java", 1, CLASS_FILE);
        may("lang/kotlin/KotlinEntityFileRules.java", 1, CLASS_FILE);
        may("lang/kotlin/KotlinIdentityFileRules.java", 1, CLASS_FILE);
        may("mongo/MongoDddRules.java", 1, CLASS_FILE);
        may("mongo/MongoEntityFileRules.java", 2, CLASS_FILE);
        may("mybatis/MyBatisEntityFileRules.java", 1, CLASS_FILE);
        may("mybatis/MyBatisSql.java", 3, "puts them together with those of the classes above, or tells them apart");

        may("base/MapperBaseRules.java", 1, BOTH);
        may("base/MapperSpecRules.java", 1, DTO);
        may("base/MembersByKey.java", 1, DTO);
        may("base/ProtoBaseRules.java", 1, "a message of a port: " + DTO);
        may("base/SearchDtoBaseRules.java", 4, DTO);
        may("base/SearchFlags.java", 2, DTO + ", and allFields() beside them");
        may("ddd/DddMapperRules.java", 5, DTO);
        may("mybatis/MyBatisMapperMemberRules.java", 4, DTO);
        may("lang/java/DtoCleanFileRules.java", 2, DTO);
        may("lang/java/DtoCleanFileRules.java", 1, CLASS_FILE + ": what Lombok's constructor of all takes");
        may("lang/java/DtoFileRules.java", 1, DTO);
        may("lang/java/SearchDtoCleanFileRules.java", 1, DTO);
        may("lang/kotlin/KotlinDtoFileRules.java", 2, DTO);
        may("lang/kotlin/KotlinSearchDtoFileRules.java", 1, DTO);
        may("lang/typescript/TypeScriptDtoFileRules.java", 6, DTO);
        may("verify/ContractTestSource.java", 12, DTO);

        may("base/MaskedFields.java", 5, VALUE);
        may("base/ReferenceInValue.java", 9, WHOLE);
        may("base/RuleText.java", 1, BOTH);
        may("base/ServiceStateRules.java", 1, STAMP);
        may("base/ValueLists.java", 1, "what a class file says of the rest is said on the class");
        may("base/ValueObjectBoundaryRules.java", 1, CLASS_FILE + ": Kotlin's open properties");
        may("base/ValueObjectBoundaryRules.java", 1, VALUE);
        may("base/ValueObjectBoundaryRules.java", 1, CLASS_FILE + ": the getters of its own parts");
        may("ddd/DddStateRules.java", 1, STAMP);
        may("ddd/DddValueObjectRules.java", 7, VALUE);
        may("ddd/lang/DddKotlinValueObjectRules.java", 1, VALUE);

        may(
                "verify/RulesGenRunner.java",
                4,
                "the ciphers of a class file, the client's value object, a DTO's catalogue entry, whether it has a key");
        may("verify/RulesGenRunner.java", 1, MODEL + ": a word no selected rule reads is said where it is written");
        may(
                "verify/RulesGenRunner.java",
                3,
                MODEL + ": whether the model has two policies or two events of one name, the fields it declares");
        may(
                "verify/RulesGenRunner.java",
                2,
                CLASS_FILE
                        + ": whether the class on disk is that one, and the method of Q that names one of its fields");
        may("verify/LayeredWords.java", 7, MODEL + ": the words a declaration is written with");
        may("verify/SpecFactory.java", 4, DTO);
        may("verify/SpecFactory.java", 1, "the repositories of other domains a class file's relations name");

        may("ValuePart.java", 2, MODEL + ": which class declares a part");
        may("LabelCatalog.java", 2, MODEL + ": a label has the key of the type that declares the field");
        may("naming/PhysicalNames.java", 1, MODEL);
        may("verify/CascadeToOne.java", 2, MODEL + ": a word nothing reads is said where it is written");
        may("verify/ClosedEntities.java", 3, "whether the class declares a stored property itself: " + CLASS_FILE);
        may("verify/CollectionTypes.java", 6, MODEL + ", and DTOs: a type is refused where it is written");
        may("verify/ContextMap.java", 3, MODEL + ", and DTOs");
        may("verify/DefaultChecks.java", 2, MODEL + ", and DTOs: a default is refused where it is written");
        may("verify/EncryptedMethods.java", 1, "the methods of a repository");
        may("verify/LanguageWords.java", 4, MODEL + ": a name is refused where it is declared");
        may("verify/ListTables.java", 3, MODEL);
        may(
                "verify/GuardMarks.java",
                3,
                MODEL + ": the marks are the field's, which each entity that takes it over has");
        may("verify/IdReferences.java", 5, MODEL);
        may("verify/IdReferences.java", 1, "what a DTO of the project's own names");
        may("verify/InheritedRelations.java", 2, "which ones the entity or the DTO has already");
        may("verify/NamedColumns.java", 1, MODEL);
        may("verify/BackReferences.java", 1, MODEL + ": a list is read by the field that points back");
        may("verify/SortablePaths.java", 1, MODEL);
        may("../ossie/OssieSemanticModelExporter.java", 2, MODEL);
        may("base/PortRequests.java", 1, "the methods of a port");
        may("base/SharedPortNames.java", 1, "the methods of a port");
        may("base/ServiceAccessRules.java", 1, "the fields of a key");
        may("verify/SpecFactory.java", 35, MODEL + "; the DTOs', enumerations' and ports' own lists");
    }

    private static final Pattern COMMENT = Pattern.compile("(?m)^\\s*(\\*|//|/\\*).*$");
    private static final Pattern BREAK = Pattern.compile("\\s+\\.");
    private static final Pattern CALL = Pattern.compile("\\.ownFields\\(\\)|(?<!Models\\(\\))\\.getItems\\(\\)");
    private static final Pattern OTHER_NAME = Pattern.compile("(\\w+(\\(\\))?)\\.fields\\(\\)");

    private static final Path PUB = Paths.get("src", "main", "java", "io", "elasticore", "base", "model", "pub");

    @Test
    void eachPlaceThatAsksForTheOwnFieldsHasItsReason() throws IOException {
        Map<String, Integer> found = new TreeMap<>();
        for (Path source : sources()) {
            int times = 0;
            Matcher m = CALL.matcher(code(source));
            while (m.find()) times++;
            if (times > 0) found.put(name(source), times);
        }
        assertEquals(lines(ASKED), lines(found), "see the class comment: own fields, or all the entity has?");
    }

    /** EntitySpec.fields() is there for a project's own rule sets; an enumeration's spec has a method of that name. */
    @Test
    void theGeneratorSaysWhichFieldsItMeans() throws IOException {
        Map<String, Integer> found = new TreeMap<>();
        for (Path source : sources()) {
            int times = 0;
            Matcher m = OTHER_NAME.matcher(code(source));
            while (m.find()) times++;
            if (times > 0) found.put(name(source), times);
        }
        Map<String, Integer> enumerations = new TreeMap<>();
        enumerations.put("EnumValues.java", 8);
        enumerations.put("FieldFacts.java", 9);
        enumerations.put("base/EnumBaseRules.java", 4);
        enumerations.put("base/FieldDoc.java", 2);
        enumerations.put("lang/kotlin/KotlinEnumRules.java", 4);
        enumerations.put("verify/ContractTestSource.java", 2);
        enumerations.put("verify/LanguageWords.java", 2);
        enumerations.put("verify/RulesGenRunner.java", 1);
        assertEquals(lines(enumerations), lines(found), "say ownFields(), rowFields() or allFields()");
    }

    private static List<Path> sources() throws IOException {
        try (Stream<Path> rules = Files.walk(PUB.resolve("rules"));
                Stream<Path> ossie = Files.walk(PUB.resolve("ossie"))) {
            return Stream.concat(rules, ossie)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    private static String name(Path source) {
        return PUB.resolve("rules").relativize(source).toString().replace('\\', '/');
    }

    /** The code without its comments, a call on the line of what it is called on. */
    private static String code(Path source) throws IOException {
        String text = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
        return BREAK.matcher(COMMENT.matcher(text).replaceAll("")).replaceAll(".");
    }

    private static String lines(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .map(e -> e.getKey() + " " + e.getValue())
                .collect(Collectors.joining("\n"));
    }
}
