package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Items;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumConstant;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.model.pub.rules.ArtifactTarget;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.EnumSpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.QuerySpec;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.base.ServiceStateRules;
import io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules;
import io.elasticore.base.model.pub.rules.ddd.DddCommandRules;
import io.elasticore.base.model.pub.rules.ddd.DddFactoryRules;
import io.elasticore.base.model.pub.rules.ddd.DddStateRules;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinEnumRules;
import io.elasticore.base.model.repo.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;

/**
 * A name of the model that is a word of the language the code is written in - default, class, package in Java, object, in,
 * when in Kotlin - stops the build: a field, a constant, a method, a parameter or a class called that does not compile.
 * The other language's words are names like any other, and so are the words read by their place alone (record, value).
 */
final class LanguageWords {

    private static final Set<String> JAVA = new HashSet<String>(Arrays.asList(
            "abstract",
            "assert",
            "boolean",
            "break",
            "byte",
            "case",
            "catch",
            "char",
            "class",
            "const",
            "continue",
            "default",
            "do",
            "double",
            "else",
            "enum",
            "extends",
            "final",
            "finally",
            "float",
            "for",
            "goto",
            "if",
            "implements",
            "import",
            "instanceof",
            "int",
            "interface",
            "long",
            "native",
            "new",
            "package",
            "private",
            "protected",
            "public",
            "return",
            "short",
            "static",
            "strictfp",
            "super",
            "switch",
            "synchronized",
            "this",
            "throw",
            "throws",
            "transient",
            "try",
            "void",
            "volatile",
            "while",
            "true",
            "false",
            "null",
            "_"));

    private static final Set<String> KOTLIN = new HashSet<String>(Arrays.asList(
            "as",
            "break",
            "class",
            "continue",
            "do",
            "else",
            "false",
            "for",
            "fun",
            "if",
            "in",
            "interface",
            "is",
            "null",
            "object",
            "package",
            "return",
            "super",
            "this",
            "throw",
            "true",
            "try",
            "typealias",
            "typeof",
            "val",
            "var",
            "when",
            "while",
            "_"));

    /** What a class cannot be called beside them: words that open a declaration or a statement. */
    private static final Set<String> JAVA_CLASSES =
            new HashSet<String>(Arrays.asList("var", "yield", "record", "sealed", "permits"));

    private final String domain;
    private final boolean kotlin;

    private LanguageWords(String domain, boolean kotlin) {
        this.domain = domain;
        this.kotlin = kotlin;
    }

    /**
     * Stops the build for each name of the domain no code can have: the classes, their fields, the constants. What is
     * written of some entities alone - commands, queries, packages - is said where it is written.
     */
    static void checked(ECoreModel model, boolean kotlin) {
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            Entity e = entities.get(i);
            LanguageWords words = new LanguageWords(e.getIdentity().getDomainId(), kotlin);
            words.type(e.getIdentity().getName());
            words.fields(e.getIdentity().getName(), e.getItems(), true);
        }
        if (model.getDataTransferModels() != null) {
            ModelComponentItems<DataTransfer> dtos =
                    model.getDataTransferModels().getItems();
            for (int i = 0; i < dtos.size(); i++) {
                DataTransfer d = dtos.get(i);
                // One the model did not write has its entity's fields: said there.
                if (d.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)) continue;
                LanguageWords words = new LanguageWords(d.getIdentity().getDomainId(), kotlin);
                words.type(d.getIdentity().getName());
                words.fields(d.getIdentity().getName(), d.getItems(), false);
            }
        }
        if (model.getEnumModels() != null) {
            ModelComponentItems<EnumModel> enums = model.getEnumModels().getItems();
            for (int i = 0; i < enums.size(); i++) {
                EnumModel e = enums.get(i);
                LanguageWords words = new LanguageWords(e.getIdentity().getDomainId(), kotlin);
                String name = e.getIdentity().getName();
                words.type(name);
                words.fields(name, e.getItems(), false);
                if (e.getEnumConstantItems() == null) continue;
                for (EnumConstant constant : e.getEnumConstantItems().getItemList()) {
                    words.constant("enum " + name, constant.getIdentity().getName());
                }
            }
        }
        if (model.getPortModels() != null && model.getNamespace("port") != null) {
            ModelComponentItems<Port> ports = model.getPortModels().getItems();
            for (int i = 0; i < ports.size(); i++) {
                Port port = ports.get(i);
                // A proto port's code is protoc's, which has names of its own for such words.
                if (port.getMetaInfo() == null || port.getMetaInfo().hasMetaAnnotation("proto")) continue;
                LanguageWords words = new LanguageWords(port.getIdentity().getDomainId(), kotlin);
                words.type(port.getIdentity().getName());
                words.methods(port.getIdentity().getName(), port.getItems());
            }
        }
    }

    /**
     * The package of a file about to be written: Kotlin's words are written in backticks there, Java has none for them.
     * A namespace nothing is written to may be called anything. A proto file's is that of the classes protoc writes.
     */
    static void packageOf(ECoreModel model, ArtifactTarget file) {
        String name = file.packageName();
        if (name == null || name.isEmpty()) return;
        boolean words = "java".equals(file.scheme()) || "proto".equals(file.scheme());
        if (!words && !"kotlin".equals(file.scheme())) return;
        for (String part : name.split("\\.", -1)) {
            // shop-order, 2nd, or nothing between two dots.
            boolean noName = !SourceVersion.isIdentifier(part);
            if (!noName && !(words && JAVA.contains(part))) continue;
            String at = "package " + name;
            if (model != null) {
                for (java.util.Map.Entry<String, String> n :
                        model.getNamespaceMap().entrySet()) {
                    if (!name.equals(n.getValue())) continue;
                    at = "namespace." + n.getKey() + " (" + name + ")";
                    break;
                }
            }
            ModelCheck.fail(String.format(
                    noName
                            ? "[%s] %s: '%s' cannot be part of a package's name - write letters, digits and _ between the dots"
                            : "[%s] %s: %s is a word of Java, and no part of a package can be called that - give it another name",
                    model == null ? "" : model.getInternalDomainName(),
                    at,
                    part));
        }
    }

    /**
     * The methods written for an entity's moves, its commands and its factories.
     *
     * @param selected whether a rule set of the kind is among the run's: the one that writes the moves of a root with a
     *     behaviour class, its commands, what @factory names
     */
    static void methodsOf(EntitySpec e, boolean kotlin, java.util.function.Predicate<Class<?>> selected) {
        boolean moves = selected.test(DddStateRules.class);
        LanguageWords words = new LanguageWords(e.domainName(), kotlin);
        Set<String> said = new HashSet<String>();
        for (EntitySpec.StateMachine lifecycle : e.stateMachines()) {
            for (EntitySpec.Move move : lifecycle.moves()) {
                boolean written = (moves && DddBehaviorRules.splits(e))
                        ? DddStateRules.writesMove(e, move.command())
                        : ServiceStateRules.writesMove(e, move.command());
                if (!written || !said.add(move.command())) continue;
                words.name(e.getName() + " states." + lifecycle.field(), move.command(), "no command", "");
            }
        }
        // A command's parameters are the fields of its DTO, said with the DTOs.
        if (selected.test(DddCommandRules.class) && DddCommandRules.serves(e)) {
            for (EntitySpec.CommandSpec command : e.commands()) {
                if (said.add(command.name())) words.name(e.getName(), command.name(), "no command", "");
            }
        }
        if (!selected.test(DddFactoryRules.class)) return;
        for (String factory : DddFactoryRules.declaredFactories(e)) {
            words.name(e.getName() + " @factory(" + e.metaValue("factory") + ")", factory, "no method", "");
        }
    }

    /** The types each Java class of an entity with a repository may use itself, whatever the store. */
    private static final Set<String> USED = new HashSet<String>(Arrays.asList(
            "Collectors",
            "Consumer",
            "Function",
            "Integer",
            "List",
            "Object",
            "Objects",
            "Optional",
            "Override",
            "Page",
            "Pageable",
            "Schema",
            "Sort",
            "String",
            "Transactional"));

    private static final Set<String> USED_OVER_JPA =
            new HashSet<String>(Arrays.asList("Join", "Predicate", "Query", "Specification"));

    private static final Set<String> USED_OVER_MYBATIS =
            new HashSet<String>(Arrays.asList("Collections", "Map", "Mapper"));

    private static final Set<String> USED_OVER_MONGO =
            new HashSet<String>(Arrays.asList("Collections", "Map", "Query"));

    /** The types the Kotlin code uses beside an entity in every store, with a repository or without. */
    private static final Set<String> KOTLIN_ROWS = new HashSet<String>(Arrays.asList(
            "Annotation",
            "Any",
            "Array",
            "Boolean",
            "Byte",
            "ByteArray",
            "Char",
            "CharSequence",
            "Character",
            "Collection",
            "Comparable",
            "Double",
            "Enum",
            "Float",
            "Function",
            "Int",
            "IntArray",
            "Iterable",
            "Iterator",
            "JvmStatic",
            "List",
            "Long",
            "Map",
            "MappingContext",
            "MutableCollection",
            "MutableList",
            "MutableMap",
            "MutableSet",
            "Nothing",
            "Number",
            "PageableObject",
            "PermissionDeniedDataAccessException",
            "RuntimeException",
            "Schema",
            "Set",
            "Short",
            "SortableObject",
            "String",
            "Suppress",
            "Throwable",
            "TransformPermissionChecker",
            "Unit"));

    /** Those it uses over JPA beside them. */
    private static final Set<String> KOTLIN_ROWS_OVER_JPA = new HashSet<String>(Arrays.asList(
            "AuditingEntityListener",
            "DeleteSpec",
            "EntityManager",
            "FieldInfo",
            "GenerationType",
            "Join",
            "JoinSpec",
            "JvmField",
            "Op",
            "Specification",
            "UpdateSpec"));

    /** What the repository, the service and the controller of an entity use besides, in every store. */
    private static final Set<String> KOTLIN_USED = new HashSet<String>(Arrays.asList(
            "BeanValidation", "DuplicateKeyException", "JvmField", "Optional", "Page", "Pageable", "Sort"));

    /** Those over JPA. */
    private static final Set<String> KOTLIN_USED_OVER_JPA = new HashSet<String>(Arrays.asList(
            "EntityNotFoundException",
            "JpaRepository",
            "JpaSpecificationExecutor",
            "Param",
            "Predicate",
            "Query",
            "Transactional"));

    /** Those over MyBatis. */
    private static final Set<String> KOTLIN_USED_OVER_MYBATIS = new HashSet<String>(Arrays.asList(
            "BadRequestException",
            "EntityNotFoundException",
            "Mapper",
            "OptimisticLockingFailureException",
            "PageImpl",
            "Param",
            "StringBuilder",
            "Transactional"));

    /** Those over MongoDB. */
    private static final Set<String> KOTLIN_USED_OVER_MONGO = new HashSet<String>(Arrays.asList(
            "BadRequestException",
            "Criteria",
            "MongoRepository",
            "MongoTemplate",
            "NotFoundException",
            "PageImpl",
            "Query"));

    /** Those of the adapter ddd and hexagonal write, over JPA. */
    private static final Set<String> KOTLIN_ADAPTER_OVER_JPA =
            new HashSet<String>(Arrays.asList("FetchType", "Repository"));

    /** Those of the adapter over MyBatis and MongoDB. */
    private static final Set<String> KOTLIN_ADAPTER = new HashSet<String>(
            Arrays.asList("ApplicationEventPublisher", "Lifecycle", "Lookup", "Repository", "Rows"));

    /** What no enumeration beside the Kotlin code can be called, in every store. */
    private static final Set<String> KOTLIN_ENUMERATIONS = new HashSet<String>(Arrays.asList(
            "Any",
            "Boolean",
            "Double",
            "Float",
            "Int",
            "JvmStatic",
            "List",
            "Long",
            "Map",
            "PageableObject",
            "Set",
            "SortableObject",
            "String"));

    /** Those over JPA beside them. */
    private static final Set<String> KOTLIN_ENUMERATIONS_OVER_JPA = new HashSet<String>(Arrays.asList(
            "Array",
            "AuditingEntityListener",
            "Collection",
            "Comparable",
            "DeleteSpec",
            "Enum",
            "FieldInfo",
            "Function",
            "GenerationType",
            "Iterable",
            "Iterator",
            "Join",
            "JoinSpec",
            "JvmField",
            "MutableCollection",
            "MutableList",
            "MutableMap",
            "MutableSet",
            "Op",
            "Specification",
            "Suppress",
            "UpdateSpec"));

    /**
     * The names of a domain's entities and enumerations in Kotlin, whose code names its own types beside them: Kotlin
     * imports Any, List and String into every file, and a class of the model's package goes before them. Each name was
     * compiled in the generated code to find which.
     */
    static void typesOfKotlin(ECoreModel model, RulesConfig.Persistence store, boolean ddd) {
        boolean jpa = store == RulesConfig.Persistence.JPA;
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            String domain = entities.get(i).getIdentity().getDomainId();
            String name = entities.get(i).getIdentity().getName();
            // The class each domain has, whose field in a service is called as the repository of such an entity.
            boolean helper = name.equalsIgnoreCase(domain + "RepositoryHelper")
                    && (!ddd || store == RulesConfig.Persistence.MYBATIS);
            if (KOTLIN_ROWS.contains(name) || (jpa && KOTLIN_ROWS_OVER_JPA.contains(name)) || helper) {
                usedItself(domain, name);
            }
        }
        if (model.getEnumModels() == null) return;
        ModelComponentItems<EnumModel> enums = model.getEnumModels().getItems();
        for (int i = 0; i < enums.size(); i++) {
            String domain = enums.get(i).getIdentity().getDomainId();
            String name = enums.get(i).getIdentity().getName();
            if (!KOTLIN_ENUMERATIONS.contains(name)
                    && !(jpa && KOTLIN_ENUMERATIONS_OVER_JPA.contains(name))
                    && !(store != RulesConfig.Persistence.MONGO && "RuntimeException".equals(name))
                    && !(!ddd && name.equalsIgnoreCase(domain + "RepositoryHelper"))) {
                continue;
            }
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s: the generated code uses another type %s itself, and does not compile where it needs both - give"
                            + " the enumeration another name",
                    domain, name, name));
        }
    }

    private static void usedItself(String domain, String name) {
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s: the generated code uses another type %s itself, and does not compile where it needs both - give"
                        + " the entity another name; @table(<name>) keeps its table",
                domain, name, name));
    }

    /**
     * The name of an entity whose repository is about to be written: the code calls the repository by it with a small
     * first letter, and names the entity beside the types it uses itself. Any other name of the JDK is the entity's in
     * Java (SourceCode.withNamesOfJava).
     */
    static void repositoryOf(EntitySpec e, RulesConfig.Persistence store, boolean ddd, boolean kotlin) {
        String name = e.getName();
        String called = RuleText.uncapital(name);
        if ((kotlin ? KOTLIN : JAVA).contains(called)) {
            ModelCheck.fail(String.format(
                    "[%s] %s: the generated code calls its repository %s, which is a word of %s - give the entity another"
                            + " name; @table(<name>) keeps its table",
                    e.domainName(), name, called, kotlin ? "Kotlin" : "Java"));
            return;
        }
        boolean mongo = store == RulesConfig.Persistence.MONGO;
        boolean jpa = store == RulesConfig.Persistence.JPA;
        boolean used;
        if (kotlin) {
            Set<String> more = jpa ? KOTLIN_USED_OVER_JPA : mongo ? KOTLIN_USED_OVER_MONGO : KOTLIN_USED_OVER_MYBATIS;
            Set<String> adapter = jpa ? KOTLIN_ADAPTER_OVER_JPA : KOTLIN_ADAPTER;
            used = KOTLIN_USED.contains(name)
                    || more.contains(name)
                    || (ddd && adapter.contains(name))
                    || (mongo && (ddd ? "Transactional" : "Autowired").equals(name));
        } else {
            Set<String> more = jpa ? USED_OVER_JPA : mongo ? USED_OVER_MONGO : USED_OVER_MYBATIS;
            used = USED.contains(name) || more.contains(name) || (ddd && "Repository".equals(name));
        }
        if (used) usedItself(e.domainName(), name);
    }

    /** The queries of repository: as the entity's repository is written with them. */
    static void queriesOf(EntitySpec e, boolean kotlin) {
        LanguageWords words = new LanguageWords(e.domainName(), kotlin);
        for (QuerySpec query : e.queries()) {
            String owner = "repository " + e.getName();
            words.name(owner, query.name(), "no method", "");
            for (String param : query.params().keySet()) {
                words.name(owner + "." + query.name(), param, "no parameter of a method", "");
            }
        }
    }

    private void fields(String owner, ModelComponentItems<Field> fields, boolean stored) {
        for (int i = 0; fields != null && i < fields.size(); i++) {
            // "default: --" takes the field out of the DTO.
            if (fields.get(i).hasAnnotation("disable")) continue;
            String name = fields.get(i).getName();
            name(
                    owner,
                    name,
                    "no field of a class",
                    stored ? "; @column(" + name + ") keeps the name of its column" : "");
        }
    }

    private void fields(String owner, Items<Field> fields, String what) {
        if (fields == null) return;
        for (Field f : fields.getItemList()) name(owner, f.getName(), what, "");
    }

    private void methods(String owner, ModelComponentItems<Method> methods) {
        for (int i = 0; methods != null && i < methods.size(); i++) {
            Method m = methods.get(i);
            name(owner, m.getName(), "no method", "");
            fields(owner + "." + m.getName(), m.getParams(), "no parameter of a method");
        }
    }

    private void type(String name) {
        if (words().contains(name) || (!kotlin && JAVA_CLASSES.contains(name))) refused(name, name, "no class", "");
    }

    /** What is no code of a file: its comments and its text. */
    private static final Pattern NO_CODE = Pattern.compile("(?s)/\\*.*?\\*/|\"(?:[^\"\\\\]|\\\\.)*+\"");

    /** A type whose member is named: a constant and a field of the class go before it. */
    private static final Pattern QUALIFIER = Pattern.compile("\\b([A-Z]\\w*)\\.[A-Z]");

    /**
     * An enumeration of Java as its file is about to be written: a constant or a field that a member of the class itself
     * keeps from compiling. The types are read off the file, so one the rules add is among them.
     */
    static void enumeration(ECoreModel model, EnumSpec e, String file) {
        LanguageWords words = new LanguageWords(model.getInternalDomainName(), false);
        Set<String> types = new HashSet<String>();
        types.add(e.getName());
        // The class from its name on, without its constants: they end at the first semicolon.
        String code = NO_CODE.matcher(file).replaceAll("");
        code = code.substring(code.indexOf("enum ")).replaceFirst("(?s)\\{[^;]*;", "{");
        Matcher type = QUALIFIER.matcher(code);
        while (type.find()) types.add(type.group(1));
        Set<String> fields = new HashSet<String>();
        for (FieldSpec f : e.fields()) {
            String name = f.name();
            fields.add(name);
            boolean read = name.equals(e.jsonFieldName()) || name.equals(e.dbFieldName());
            if ("declaringClass".equals(name) || ("allEnumInfo".equals(name) && read)) {
                words.taken(e.getName(), name, "its class has a get" + f.capitalName() + "() of its own", "no field");
            } else if (types.contains(name)) {
                words.taken(e.getName(), name, "its class uses the type " + name, "no field");
            }
        }
        String owner = "enum " + e.getName();
        for (EnumSpec.Constant c : e.constants()) {
            String name = c.name();
            if (fields.contains(name)) {
                words.taken(owner, name, "it has a field " + name, "no constant");
            } else if (types.contains(name) && !name.equals(e.getName())) {
                words.taken(owner, name, "its class uses the type " + name, "no constant");
            }
        }
    }

    /** A class the enumeration of Kotlin has in it. */
    private static final Pattern NESTED = Pattern.compile("\\bclass (\\w+)");

    /** A type the class names where a type stands: of a value, in type arguments, as an annotation. */
    private static final Pattern TYPE = Pattern.compile("(?:[:<,]\\s*|@)([A-Z]\\w*)");

    /**
     * The same of Kotlin, where a constant, a property and a nested class are the members of one class. A constant called
     * as a type the class uses compiles with Kotlin 2 and not with 1.9, which a project on Spring Boot 3 can have both of:
     * it is said there, and stops nothing.
     */
    static void enumerationOfKotlin(ECoreModel model, EnumSpec e, String file) {
        LanguageWords words = new LanguageWords(model.getInternalDomainName(), true);
        String code = NO_CODE.matcher(file).replaceAll("");
        code = code.substring(code.indexOf("enum class "))
                .substring("enum class ".length())
                .replaceFirst("(?s)\\{[^;]*;", "{");
        Set<String> nested = new HashSet<String>();
        nested.add("Companion");
        Matcher type = NESTED.matcher(code);
        while (type.find()) nested.add(type.group(1));
        Set<String> qualifiers = new HashSet<String>();
        type = QUALIFIER.matcher(code);
        while (type.find()) qualifiers.add(type.group(1));
        Set<String> types = new HashSet<String>();
        types.add(e.getName());
        type = TYPE.matcher(code);
        while (type.find()) types.add(type.group(1));

        java.util.Map<String, String> properties = new java.util.HashMap<String, String>();
        for (FieldSpec f : e.fields()) {
            String property = KotlinEnumRules.propertyName(f.name());
            String other = properties.put(property, f.name());
            if (other != null) {
                String own = f.name().equals(property) ? other : f.name();
                words.taken(
                        e.getName(), property, "the field " + own + " is called that in the class", "no other field");
            } else if (nested.contains(property)) {
                words.taken(e.getName(), property, "its class has a " + property + " of its own", "no field");
            }
        }
        String owner = "enum " + e.getName();
        for (EnumSpec.Constant c : e.constants()) {
            String name = c.name();
            if (properties.containsKey(name)) {
                words.taken(
                        owner,
                        name,
                        "the field " + properties.get(name) + " is called that in the class",
                        "no constant");
            } else if (nested.contains(name)) {
                words.taken(owner, name, "its class has a " + name + " of its own", "no constant");
            } else if (qualifiers.contains(name)) {
                words.taken(owner, name, "its class uses the type " + name, "no constant");
            } else if (RulesConfig.springBootMajor() < 4 && (types.contains(name) || "entries".equals(name))) {
                boolean entries = "entries".equals(name);
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: %s, and does not compile with Kotlin %s for this constant - give it another name, or"
                                + " build with Kotlin %s",
                        words.domain,
                        owner,
                        name,
                        entries
                                ? "every enumeration of Kotlin 2 has a member entries of its own"
                                : "its class uses the type " + name,
                        entries ? "2" : "1.9",
                        entries ? "1.9" : "2"));
            }
        }
    }

    /**
     * A constant is a member of its class in Kotlin, and every enumeration has a name and an ordinal there; entries stands
     * in its way with the Kotlin of Spring Boot 4 alone.
     */
    private void constant(String owner, String name) {
        boolean own = "name".equals(name)
                || "ordinal".equals(name)
                || ("entries".equals(name) && RulesConfig.springBootMajor() >= 4);
        if (kotlin && own) {
            taken(owner, name, "every enumeration of Kotlin has a member " + name + " of its own", "no constant");
        } else {
            name(owner, name, "no constant of an enumeration", "");
        }
    }

    private void name(String owner, String name, String what, String hint) {
        if (words().contains(name)) refused(owner + "." + name, name, what, hint);
    }

    private void taken(String owner, String name, String by, String what) {
        ModelCheck.fail(String.format(
                "[%s] %s.%s: %s, and %s can be called that - give it another name", domain, owner, name, by, what));
    }

    private Set<String> words() {
        return kotlin ? KOTLIN : JAVA;
    }

    private void refused(String at, String name, String what, String hint) {
        ModelCheck.fail(String.format(
                "[%s] %s: %s is a word of %s, and %s can be called that - give it another name%s",
                domain, at, name, kotlin ? "Kotlin" : "Java", what, hint));
    }
}
