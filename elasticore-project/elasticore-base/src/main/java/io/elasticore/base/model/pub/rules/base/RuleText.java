package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import java.util.ArrayList;
import java.util.List;

/**
 * The text shaping rule sets keep needing: turning a field name into a getter
 * name, a qualified type into the name a case label spells, a rendered block
 * back into the lines it was built from.
 *
 * Each of these had grown its own copy in three or four rule sets.
 */
public final class RuleText {

    /**
     * What a generated method calls a value it takes from a field: the field's name, or that with an underscore behind it
     * where the method has the name for something of its own (taken). The method's own names stay as they are, so the code
     * of a model without such a field is the same.
     */
    public static String local(EntitySpec e, String name, java.util.Collection<String> taken) {
        String out = name;
        while (taken.contains(out) || (!out.equals(name) && hasField(e, out))) out += "_";
        return out;
    }

    /** What a generated class calls a member of its own beside one for each field: the name, or that with an underscore. */
    public static String beside(EntitySpec e, String name) {
        String out = name;
        while (hasField(e, out)) out += "_";
        return out;
    }

    private static boolean hasField(EntitySpec e, String name) {
        for (FieldSpec f : e.ownFields()) if (f.name().equals(name)) return true;
        for (FieldSpec f : e.allFields()) if (f.name().equals(name)) return true;
        return false;
    }

    private RuleText() {
    }

    /** Order -> Order, order -> Order. The form a getter or setter uses. */
    public static String capital(String s) {
        return (s == null || s.isEmpty()) ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Order -> order. The form a field or bean name uses. */
    public static String uncapital(String s) {
        return (s == null || s.isEmpty()) ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * A value as it appears inside emitted code, in double quotes.
     *
     * Rules used to spell the quotes inside the format string, which made a
     * line hard to read and easy to get wrong. Note this is not
     * StringUtils.quoteString: that one leaves an already-quoted value alone,
     * and the values passed here are names that never carry quotes of their
     * own.
     */
    public static String quote(String value) {
        return String.format("\"%s\"", value);
    }

    /** The text inside a string literal of the language: its quotes, backslashes and (Kotlin) dollars escaped. */
    public static String inLiteral(String text, boolean kotlin) {
        String out = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return kotlin ? out.replace("$", "\\$") : out;
    }

    /** java.time.LocalDate -> LocalDate. What a type is called without its package. */
    public static String simpleName(String typeName) {
        if (typeName == null) return null;
        int dot = typeName.lastIndexOf('.');
        return dot < 0 ? typeName : typeName.substring(dot + 1);
    }

    /**
     * The package a model type lives in, resolved through the global
     * context so a cross-domain (or cross-module) reference lands on its
     * declared namespace. Shared by every clean-mode file rule that needs to
     * decide whether a field's own type needs an import.
     */
    public static String componentPackage(String typeName) {
        if (typeName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            if (ctx == null) return null;
            io.elasticore.base.model.DataModelComponent c = ctx.findModelComponent(typeName);
            if (c == null) return null;
            String domainId = c.getIdentity().getDomainId();
            return ctx.getDomain(domainId).getModel()
                    .getNamespace(c.getIdentity().getComponentType().getName());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * A field's own declared type wants an import when it names a list, an
     * enum, or a model type of another package. A same-package reference -
     * the common case, two DTOs of one domain - needs none.
     *
     * The component registry is tried first so a cross-domain enum (or
     * entity, or DTO) resolves to the package it actually lives in, not
     * this entity's own domain; isKnownEnum + this domain's enum package is
     * only a fallback for when the registry lookup can't run at all.
     * Shared by every clean-mode file rule that renders a field block.
     */
    public static void registerFieldTypeImport(io.elasticore.base.model.pub.rules.SourceCode c,
                                        io.elasticore.base.model.pub.rules.EntitySpec e,
                                        io.elasticore.base.model.pub.rules.FieldSpec f,
                                        String ownPackage) {
        if (f.isList()) c.addImport("java.util.List");
        if (f.isBaseType()) return;

        String type = f.isList() ? f.coreItemType() : f.typeName();
        if (type == null || type.isEmpty()) return;

        String pkg = componentPackage(type);
        if (pkg == null && e.isKnownEnum(type)) {
            pkg = e.pkg("enumeration");
        }
        if (pkg != null && !pkg.equals(ownPackage)) {
            c.addImport("%s.%s", pkg, type);
        }
    }

    /**
     * A DTO field's import: the type the file declares it with (issue 483). A field
     * declared with its @dtype - RoleDTO, List&lt;RoleDTO&gt; - imports that type, from
     * the domain that declares it, and not the model type it stands for. The fields a
     * child inherits through @extend come with the entity's type and its @dtype, as does
     * an embedded value, and the file imported the entity while it declared the DTO.
     * Any other field, and one a rule took out of the file, imports as
     * registerFieldTypeImport says. Only the DTO and search DTO file rules ask this: an
     * entity, a MyBatis or a MongoDB file declares the model type.
     */
    public static void registerDtoFieldTypeImport(
            io.elasticore.base.model.pub.rules.SourceCode c,
            io.elasticore.base.model.pub.rules.EntitySpec e,
            io.elasticore.base.model.pub.rules.FieldSpec f,
            String ownPackage) {
        String declared = declaredDtoType(c, f);
        if (declared == null) {
            registerFieldTypeImport(c, e, f, ownPackage);
            return;
        }
        if (f.isList()) c.addImport("java.util.List");
        for (String fqcn : modelTypeImports(declared, java.util.Collections.singleton(ownPackage))) {
            c.addImport(fqcn);
        }
        // An enum of the domain the registry cannot find, as registerFieldTypeImport falls back to it.
        String enums = e.pkg("enumeration");
        if (enums == null || enums.equals(ownPackage)) return;
        java.util.regex.Matcher m = TYPE_WORD.matcher(declared);
        while (m.find()) {
            String word = m.group();
            if (componentPackage(word) == null && e.isKnownEnum(word)) c.addImport("%s.%s", enums, word);
        }
    }

    /** The @dtype the file declares the field with, or null when it declares another type or none. */
    private static String declaredDtoType(
            io.elasticore.base.model.pub.rules.SourceCode c, io.elasticore.base.model.pub.rules.FieldSpec f) {
        String dtoType = f.dtoTypeName();
        if (dtoType == null || dtoType.trim().isEmpty()) return null;
        io.elasticore.base.model.pub.rules.FieldCode code = c.field(f);
        if (code == null || code.isRemoved()) return null;
        return dtoType.equals(code.declaredType()) ? dtoType : null;
    }

    /**
     * A parent the class declaration names by its simple name - a DSL
     * @extend - wants the import a field of that type would get: a parent of
     * another domain lives in another package. A parent of the same package,
     * or one the registry does not know, needs none.
     */
    public static void registerParentImport(io.elasticore.base.model.pub.rules.SourceCode c,
                                            String parent,
                                            String ownPackage) {
        if (parent == null || parent.isEmpty()) return;
        String pkg = componentPackage(parent);
        if (pkg != null && !pkg.equals(ownPackage)) {
            c.addImport("%s.%s", pkg, parent);
        }
    }

    /**
     * A model named with its domain, as 2.x accepted (common:ContactDTO), by its simple name: a type
     * name is unique across domains (issue 331). Any other value is kept, trimmed; null stays null.
     */
    public static String simpleModelName(String declared) {
        if (declared == null) return null;
        String name = declared.trim();
        return name.indexOf(':') < 0
                ? name
                : DOMAIN_PREFIX.matcher(name).replaceAll("").trim();
    }

    /** A domain written before a model name: common:ContactDTO, Base&lt;common:Key&gt;. */
    private static final java.util.regex.Pattern DOMAIN_PREFIX =
            java.util.regex.Pattern.compile("(?<![\\w.$])[A-Za-z_][\\w-]*:(?=\\s*[A-Za-z_])");

    /**
     * The model types a written type names - ContactDTO, Page&lt;ContactDTO&gt;, Map&lt;String, Grade&gt; - that
     * live outside the given packages, by their full names: what a file naming them imports. A type
     * of another domain is named simply and imported from the domain that declares it (issue 331).
     */
    public static List<String> modelTypeImports(String typeText, java.util.Collection<String> ownPackages) {
        List<String> out = new ArrayList<String>();
        if (typeText == null) return out;
        java.util.regex.Matcher m = TYPE_WORD.matcher(typeText);
        while (m.find()) {
            String word = m.group();
            String pkg = componentPackage(word);
            if (pkg == null || pkg.isEmpty() || ownPackages.contains(pkg)) continue;
            String fqcn = pkg + "." + word;
            if (!out.contains(fqcn)) out.add(fqcn);
        }
        return out;
    }

    /** A simple type name inside a written type: not part of a dotted name, starting upper case. */
    private static final java.util.regex.Pattern TYPE_WORD =
            java.util.regex.Pattern.compile("(?<![\\w.$])[A-Z][\\w$]*(?![\\w.$])");

    /** Drops the blank tail a rendered block ends with. */
    public static String stripTrailing(String s) {
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == '\n' || s.charAt(end - 1) == ' ')) end--;
        return s.substring(0, end);
    }

    /**
     * A rendered block as the lines it was built from, so a slot can place
     * each of them. The newline that ends the block is not a line of its own.
     */
    public static List<String> linesOf(String block) {
        // Only the terminator of the last line goes: a trailing blank line is
        // content - the slot renders it indented, as 2.x paragraphs do.
        String text = block;
        if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);

        List<String> lines = new ArrayList<String>();
        for (String line : text.split("\n", -1)) lines.add(line);
        return lines;
    }

    /** What the generated methods that take a row's key call their own things, and the fields their classes have. */
    private static final java.util.Set<String> BESIDE_A_KEY = new java.util.HashSet<String>(
            java.util.Arrays.asList("entity", "command", "helper", "repository", "entityManager", "mongo", "service"));

    /** The parameters of a lambda, a catch and a local a Java method cannot declare again; Kotlin's may. */
    private static final java.util.Set<String> BESIDE_A_KEY_IN_JAVA =
            new java.util.HashSet<String>(java.util.Arrays.asList("e", "row", "refused", "found"));

    /**
     * What the generated methods call the key they take - the controller, the service, the ports, GraphQL alike: the
     * field's name, or that with an underscore behind it (local). The path, the argument and the JSON keep the field's.
     */
    public static String keyName(EntitySpec e, FieldSpec key) {
        io.elasticore.base.model.pub.rules.SourceCode c = io.elasticore.base.model.pub.rules.Ctx.ctx(e);
        if (c.compatible()) return key.name();
        java.util.Set<String> taken = new java.util.HashSet<String>(BESIDE_A_KEY);
        if (c.syntax() == io.elasticore.base.model.pub.rules.Syntax.JAVA) taken.addAll(BESIDE_A_KEY_IN_JAVA);
        taken.add(e.varName() + "Service");
        return local(e, key.name(), taken);
    }
}
