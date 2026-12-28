package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * An {@code @encrypt} field: kept encrypted in its column - AES-256-GCM, a random IV per write, {@code v1:...} - and
 * read as the value. The runtime does the work (io.elasticore.springboot3.crypto), the keys are Spring properties.
 *
 * <pre>
 * Customer:
 *   fields:
 *     phone: string(20) @encrypt @search(eq)
 * </pre>
 *
 * <p>JPA: the entity field carries {@code @Convert(converter = EncryptConverter.class)}, the line a project without
 * the generator names in env.yml. MyBatis: the mapper binds and reads the column through EncryptTypeHandler
 * (MyBatisSql.typeHandler). Either way the column is as long as the ciphertext of the declared length can be
 * ({@link #columnLength}), in the entity and in the DDL.
 *
 * <p>An equality search compares a blind index instead (SpecFactory.prepareEncrypt adds it: {@code phoneBidx},
 * column {@code phone_bidx}, indexed): the entity's {@code indexEncrypted()} writes it just before the row is written
 * (a JPA listener, the MyBatis root's Lifecycle, or the layered MyBatis service after beforeSave), and the search
 * compares it with {@code Bidx.of(value)} - {@code Bidx.ofDigits} for {@code @encrypt(digits)} - (MapperSpecRules,
 * MyBatisSearchRules). Any other search of an encrypted column is refused there and in SpecFactory.
 *
 * <p>An application's own cipher is a bean of Spring's TextEncryptor, which the runtime asks where no
 * elasticore.crypto.key is set; {@code @encrypt(policy=name)} names the bean, through one small subclass of the
 * converter or the handler for each policy ({@link #policySource}), and {@code length=400} states the column's length
 * for its texts.
 *
 * <p>v3 and Kotlin over JPA, v3 Java over MyBatis. MongoDB and the 2.x-compatible output stop the build, and the 2.x
 * generator on the loader's DSL warning.
 */
public class EncryptRules implements CodeRules {

    /** The DSL mark. */
    public static final String ENCRYPT = "encrypt";

    /** The mark of a blind index field, naming the field it indexes. */
    public static final String INDEX_OF = "bidxof";

    /** 16 bytes of HMAC-SHA256 in base64url. */
    public static final int INDEX_LENGTH = 22;

    public static final String CONVERTER = "io.elasticore.springboot3.crypto.EncryptConverter";
    public static final String HANDLER = "io.elasticore.springboot3.crypto.EncryptTypeHandler";
    public static final String CIPHER = "io.elasticore.springboot3.crypto.ColumnCipher";
    public static final String BIDX = "io.elasticore.springboot3.crypto.Bidx";
    public static final String LISTENER = "io.elasticore.springboot3.crypto.BlindIndexListener";
    public static final String LISTENER_NAME = "BlindIndexListener";

    /** {@code @encrypt(digits)}: the index of a number is taken of its digits (Bidx.ofDigits). */
    public static final String DIGITS = "digits";

    /** The mark of a blind index field whose field is @encrypt(digits). */
    public static final String INDEX_DIGITS = "bidxdigits";

    /** {@code @encrypt(policy=name)}: the TextEncryptor bean of the application that keeps the column. */
    public static final String POLICY = "policy";

    /** {@code @encrypt(length=400)}: the column's length, where the application's cipher writes texts of another size. */
    public static final String LENGTH = "length";

    private static final String[] SEARCH = {"search", "s", "srch", "filter", "searchable"};

    /** The same words as a field is written with them: an alias before the canonical @search the loader adds beside it. */
    private static final String[] SEARCH_WORDS = {"s", "srch", "filter", "searchable", "search"};

    /** A bean's name a class can be named after. */
    private static final Pattern BEAN = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]*");

    private static final Pattern NUMBER = Pattern.compile("[1-9][0-9]{0,8}");

    /** Whether an @encrypt field's index is taken of its digits. */
    public static boolean digits(Field f) {
        for (String word : words(f)) {
            if (DIGITS.equalsIgnoreCase(word)) return true;
        }
        return false;
    }

    /** The policy of an @encrypt field, the name of a TextEncryptor bean; null without one. */
    public static String policy(Field f) {
        return options(f).get(POLICY);
    }

    /** The words of @encrypt(...) written without '=': digits. */
    private static List<String> words(Field f) {
        Annotation a = f.getAnnotation(ENCRYPT);
        if (a == null) return Collections.emptyList();
        if (a.getProperties() != null) return a.getFlags();
        String value = a.getValue();
        return value == null || value.trim().isEmpty()
                ? Collections.<String>emptyList()
                : Collections.singletonList(value.trim());
    }

    /** The key=value options of @encrypt(...). */
    private static Map<String, String> options(Field f) {
        Annotation a = f.getAnnotation(ENCRYPT);
        return a == null || a.getParametersAsWritten() == null
                ? Collections.<String, String>emptyMap()
                : a.getParametersAsWritten();
    }

    /** Why what @encrypt(...) says is not taken, or null. */
    public static String optionRefused(Field f) {
        for (String word : words(f)) {
            if (!DIGITS.equalsIgnoreCase(word)) return unknownOption(word);
        }
        for (Map.Entry<String, String> option : options(f).entrySet()) {
            String key = option.getKey();
            String value = option.getValue();
            String said = "@encrypt(" + key + "=" + value + ") - ";
            if (POLICY.equals(key)) {
                if (!BEAN.matcher(value).matches()) {
                    return said
                            + "a policy is the name of a TextEncryptor bean, and a class is named after it: a letter,"
                            + " then letters, digits, '-', '_' or '.'";
                }
            } else if (LENGTH.equals(key)) {
                if (!NUMBER.matcher(value).matches()) {
                    return said + "the length of the column is a whole number, 1 or more";
                }
                if (longText(f)) return said + "a text field's column has no length; drop it";
            } else {
                return unknownOption(key + "=" + value);
            }
        }
        return null;
    }

    private static String unknownOption(String said) {
        return "@encrypt(" + said
                + ") - say @encrypt, or @encrypt(digits) for a number whose dashes, spaces and dots its"
                + " search ignores; policy=<bean> and length=<column> are its options";
    }

    /** The runtime call that takes the index a blind index field holds: Bidx.of, or Bidx.ofDigits. */
    public static String bidxCall(FieldSpec index) {
        return BIDX + (index.hasDsl(INDEX_DIGITS) ? ".ofDigits" : ".of");
    }

    /** The blind index field of an encrypted field. */
    public static String indexName(String field) {
        return field + "Bidx";
    }

    /** The condition an entity field is searched by - "" for a bare @search - or null when it is not searched. */
    public static String searchCondition(Field f) {
        boolean searched = false;
        for (String s : SEARCH) searched |= f.hasAnnotation(s);
        if (!searched) return null;
        String raw = f.getAnnotationValue(SEARCH);
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.startsWith("words")) return trimmed;
        int comma = trimmed.indexOf(',');
        return (comma < 0 ? trimmed : trimmed.substring(0, comma)).trim();
    }

    /**
     * The search the model says on a field, as it is written - {@code @s(eq)}, {@code @search} - or null when it says
     * none. What the loader adds to a field of an {@code @dto} entity (autosearch) is no search the model says.
     */
    public static String searchMark(Field f) {
        if (f.hasAnnotation(io.elasticore.base.model.entity.EntityAnnotation.AUTOSEARCH)) return null;
        for (String s : SEARCH_WORDS) {
            if (!f.hasAnnotation(s)) continue;
            String value = f.getAnnotationValue(s);
            return "@" + s + (value == null || value.trim().isEmpty() ? "" : "(" + value.trim() + ")");
        }
        return null;
    }

    /** Whether a condition is the equality an encrypted column is searched by: eq, = or none said. */
    public static boolean equality(String condition) {
        String c = condition == null ? "" : condition.trim().toLowerCase(java.util.Locale.ROOT);
        return c.isEmpty() || "eq".equals(c) || "=".equals(c) || "auto".equals(c);
    }

    /**
     * The column an encrypted field of the declared length needs: the version prefix ({@code v1:}) and the base64 of
     * a 12-byte IV, the value at four bytes a character (UTF-8 at worst) and the 16-byte tag -
     * {@code ceil((n * 4 + 28) / 3) * 4 + 3}. 255 characters when no length is declared: 1403. The length the field
     * states itself ({@code @encrypt(length=400)}) goes before it: a cipher of the application's writes its own size.
     */
    public static int columnLength(FieldSpec f) {
        return columnLength(f.raw(), f.maxLength());
    }

    /** As above, for a field of the model and its declared length (0 or less: none). */
    public static int columnLength(Field f, int declared) {
        String stated = options(f).get(LENGTH);
        // A length that is no number has stopped the build (optionRefused).
        if (stated != null && NUMBER.matcher(stated).matches()) return Integer.parseInt(stated);
        return columnLength(declared > 0 ? declared : 255);
    }

    /** As above, for a declared length. */
    public static int columnLength(int declared) {
        int bytes = declared * 4 + 28;
        return (bytes + 2) / 3 * 4 + 3;
    }

    /** Whether the field is kept as a long text, whose column holds any ciphertext without a length. */
    public static boolean longText(FieldSpec f) {
        return longText(f.raw());
    }

    private static boolean longText(Field f) {
        return f.hasAnnotation("text") || f.hasAnnotation("longtext") || f.hasAnnotation("lob");
    }

    /** The class a policy's converter or type handler is named after: kms-pii is KmsPii. */
    public static String policyClass(String policy) {
        StringBuilder name = new StringBuilder();
        boolean start = true;
        for (int i = 0; i < policy.length(); i++) {
            char ch = policy.charAt(i);
            boolean part = ch != '-' && ch != '_' && ch != '.';
            if (part) name.append(start ? Character.toUpperCase(ch) : ch);
            start = !part;
        }
        return name.append("Policy").toString();
    }

    /**
     * The converter an encrypted field names under JPA: the runtime's, or for a policy the domain's own subclass,
     * beside the entity that names it - on the persistence side with mapping: xml, whose domain names no JPA type.
     */
    public static String converter(EntitySpec e, FieldSpec f) {
        String policy = policy(f.raw());
        if (policy == null) return CONVERTER;
        boolean xml = "xml".equalsIgnoreCase(e.config("mapping"));
        return (xml ? persistence(e) : e.pkg("entity")) + "." + policyClass(policy) + "EncryptConverter";
    }

    /** The type handler an encrypted column is bound and read with under MyBatis: the runtime's, or its policy's. */
    public static String handler(EntitySpec e, FieldSpec f) {
        String policy = policy(f.raw());
        return policy == null ? HANDLER : persistence(e) + "." + policyClass(policy) + "EncryptTypeHandler";
    }

    private static String persistence(EntitySpec e) {
        String pkg = e.pkg("persistence");
        return pkg == null || pkg.isEmpty() ? e.pkg("repository") : pkg;
    }

    /**
     * The class of a policy ({@link #converter}, {@link #handler}): the runtime's with the policy said, as neither a
     * JPA converter nor a MyBatis type handler is told which column it converts.
     */
    public static String policySource(String className, String policy, boolean kotlin) {
        int dot = className.lastIndexOf('.');
        String name = className.substring(dot + 1);
        boolean converter = name.endsWith("EncryptConverter");
        String parent = converter ? CONVERTER : HANDLER;
        String base = parent.substring(parent.lastIndexOf('.') + 1);
        String mark = converter ? "jakarta.persistence.Converter" : "org.apache.ibatis.type.MappedTypes";
        String marked = converter ? "@Converter" : "@MappedTypes(" + name + (kotlin ? "::class)" : ".class)");
        String end = kotlin ? "" : ";";
        String why = converter
                ? ""
                : " *\n * Mapped to its own type, which no field has: a scan for type handlers\n"
                        + " * (mybatis.type-handlers-package) would otherwise bind every text with it.\n";
        String body = kotlin
                ? "class " + name + " : " + base + "() {\n\n    override fun policy(): String = \"" + policy + "\"\n}\n"
                : "public class " + name + " extends " + base + " {\n\n    @Override\n"
                        + "    protected String policy() {\n        return \"" + policy + "\";\n    }\n}\n";
        return "package " + className.substring(0, dot) + end + "\n\n"
                + "import " + parent + end + "\n"
                + "import " + mark + end + "\n\n"
                + "/**\n"
                + " * The columns of @encrypt(policy=" + policy + "): written and read by the TextEncryptor bean\n"
                + " * named \"" + policy + "\".\n"
                + why
                + " *\n * Generated by ElastiCORE. Do not edit outside the ElastiCORE guidelines.\n */\n"
                + marked + "\n"
                + body;
    }

    /** The entity's blind index fields, a parent's included, in the order they are declared. */
    public static List<FieldSpec> indexes(EntitySpec e) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : e.allFields()) {
            if (f.blindIndexOf() != null) out.add(f);
        }
        return out;
    }

    /** The blind index of an entity field among a spec's fields, or null when it has none. */
    public static FieldSpec indexOf(EntitySpec e, String field) {
        for (FieldSpec f : e.allFields()) {
            if (field.equals(f.blindIndexOf())) return f;
        }
        return null;
    }

    /** The entity field a search DTO's field searches, when it is encrypted; null otherwise. */
    public static FieldSpec encryptedTarget(EntitySpec e, FieldSpec f, String entityField) {
        if (f.hasDsl(ENCRYPT)) return f;
        for (FieldSpec x : e.allFields()) {
            if (x.name().equals(entityField) && x.hasDsl(ENCRYPT)) return x;
        }
        return null;
    }

    /** The column is kept encrypted: the converter on the JPA field (a MyBatis entity file takes it off). */
    @Rule(value = "jpa-encrypt", order = 31)
    void field(EntitySpec e, FieldSpec f) {
        if (!f.hasDsl(ENCRYPT)) return;
        SourceCode c = ctx(e);
        if (c.compatible()) {
            ModelCheck.fail(String.format(
                    "[%s] %s.%s: an @encrypt field is kept encrypted by the 3.0 code; the 2.x-compatible output would"
                            + " store it as sent - generate the 3.0 code (output v3)",
                    e.domainClassName(), e.getName(), f.name()));
            return;
        }
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) {
            ModelCheck.fail(String.format(
                    "[%s] %s.%s: @encrypt is not written for mode: mongodb yet - a document field would be stored as"
                            + " sent; keep it encrypted in the extension service, or use mode: jpa or mybatis",
                    e.domainClassName(), e.getName(), f.name()));
            return;
        }
        String literal = converter(e, f) + (c.syntax() == Syntax.KOTLIN ? "::class" : ".class");
        c.field(f)
                .ensure(AnnoCode.raw(
                        "jakarta.persistence.Convert", "@jakarta.persistence.Convert(converter = %s)", literal));
    }

    /**
     * JPA writes the blind indexes when it writes the row: the runtime's BlindIndexListener calls the entity's
     * indexEncrypted() on @PrePersist and @PreUpdate - after the service's beforeSave, the values the model derives
     * and anything the application set. A listener, as JPA allows one callback per event per class. Under the DDD rules
     * over MyBatis the root's Lifecycle calls it instead (MyBatisDddRules); the layered MyBatis service just before its
     * statement ({@link #service}).
     */
    @Rule(value = "jpa-encrypt-listener", order = 8)
    void listener(EntitySpec e) {
        if (indexes(e).isEmpty() || e.hasMeta("embeddable")) return;
        SourceCode c = ctx(e);
        if (c.compatible()) return;
        c.addEntityListener(LISTENER_NAME);
        if (!io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)) c.addImport(LISTENER);
    }

    /**
     * The layered MyBatis service writes the blind indexes after beforeSave, just before the insert or the update
     * (mybatis_service.tmpl's encryptBeforeWrite): no listener of MyBatis's would.
     */
    @Rule(value = "service-encrypt", target = "service", order = 27)
    void service(EntitySpec e) {
        if (indexes(e).isEmpty() || !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)) return;
        SourceCode c = ctx(e);
        if (c.compatible()) return;
        c.varLine("encryptBeforeWrite", "%s", c.syntax().statement("entity.indexEncrypted()"));
    }

    /** The entity's indexEncrypted(). */
    @Rule(value = "entity-encrypt", target = "entity", order = 99, phase = Rule.Phase.TAIL)
    void entity(EntitySpec e) {
        List<FieldSpec> indexes = indexes(e);
        if (indexes.isEmpty()) return;
        SourceCode c = ctx(e);
        if (c.compatible()) return;
        Syntax s = c.syntax();
        String signature = "public void indexEncrypted() {";
        boolean inherited = false;
        if (s == Syntax.KOTLIN) {
            // A Kotlin method is written again below only as an override: the parent's covers the parent's fields.
            List<FieldSpec> own = new ArrayList<FieldSpec>();
            for (FieldSpec f : e.ownFields()) {
                if (f.blindIndexOf() != null) own.add(f);
            }
            if (own.isEmpty()) return;
            inherited = own.size() < indexes.size();
            indexes = own;
            signature = (inherited ? "override " : e.hasMeta("abstract") ? "open " : "") + "fun indexEncrypted() {";
        }
        c.varLine("fieldList", "")
                .varLine("fieldList", "/**")
                .varLine("fieldList", " * Writes the blind index of each encrypted field searched by equality. Called")
                .varLine("fieldList", " * just before the row is written (BlindIndexListener under JPA).")
                .varLine("fieldList", " */");
        c.varLine("fieldList", signature);
        if (inherited) c.varLine("fieldList", "    super.indexEncrypted()");
        for (FieldSpec index : indexes) {
            String value =
                    String.format("%s(%s)", bidxCall(index), s.getter("this", s.escapeName(index.dslValue(INDEX_OF))));
            c.varLine("fieldList", "    %s", s.statement(s.setter("this", s.escapeName(index.name()), value)));
        }
        c.varLine("fieldList", "}");
    }
}
