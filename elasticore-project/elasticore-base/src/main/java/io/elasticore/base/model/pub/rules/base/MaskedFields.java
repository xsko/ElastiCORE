package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.TemplateList;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.verify.RuntimePackages;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A DTO field the response writes masked - the runtime's {@code @Mask}, named in env.yml as a {@code @dto:}
 * annotation - keeps its stored value on an update when the text sent is the stored value masked.
 *
 * <p>A client that reads a row and sends it back unchanged sends {@code 010-****-5678} for a phone it never saw.
 * Written as sent, that text replaced the number for good (issue 270). The update now compares the text with the
 * stored value masked by the runtime's own function - exactly what the response showed - and, when they are equal,
 * puts the stored value back on the DTO before the mapper writes it. Any other text is written as before; a create
 * has no stored value and writes what it is sent.
 *
 * <p>{@code @Mask(MaskType.X)} is compared with {@code MaskType.X.apply}, as it always was. An annotation with more
 * than the constant - the options of issue 355 ({@code head}, {@code tail}, {@code separator}, {@code keep},
 * {@code using}) or {@code scope} (issue 392) - is compared with {@code Masks.of(dto's class, "field")}, the
 * runtime's function of the DTO field's own annotation, so the generated code never repeats an option. The comparison
 * is made whatever the scope: a row of a list sent back carries masked text.
 *
 * <p>The stored value is the entity's, as read: an {@code @encrypt} field is decrypted by the persistence layer
 * (the JPA converter, the MyBatis type handler), so the comparison is with the plain value.
 *
 * <p>The mask is not a DSL word; the field is found by the annotation's class name -
 * {@code io.elasticore.springboot3.mask.Mask}, or the name {@code elasticore { runtimePackages }} renames it to when
 * the annotation is written with the project's package. The {@code MaskType} and {@code Masks} the code names are the
 * ones in the package of the annotation as written, so the generated comparison follows the annotation through the
 * rename.
 *
 * <p>An option the shape does not read ({@code head} on {@code PHONE}) or a negative number is a DSL warning, never
 * a failure of the build.
 *
 * <p>Every v3 update (PUT and PUT /batch, which calls it), over JPA, MyBatis and MongoDB, Java and Kotlin; the
 * 2.x-compatible service is not touched. A model without a masked field gets no line.
 */
public final class MaskedFields {

    /** The runtime's annotation. */
    public static final String MASK = "io.elasticore.springboot3.mask.Mask";

    private static final String MASKED_PARTS = "io.elasticore.springboot3.mask.MaskedParts";

    /** {@code @a.b.Mask(...)}: the class name and what is in the parentheses. */
    private static final Pattern ANNOTATION =
            Pattern.compile("^@?\\s*([A-Za-z_$][A-Za-z0-9_$.]*)\\s*(?:\\((.*)\\))?\\s*$", Pattern.DOTALL);

    /** {@code [a.b.]MaskType.CONSTANT}. */
    private static final Pattern MASK_TYPE =
            Pattern.compile("^(?:[A-Za-z_$][A-Za-z0-9_$]*\\.)*MaskType\\.([A-Za-z_$][A-Za-z0-9_$]*)$");

    /** {@code [a.b.]MaskScope.CONSTANT}. */
    private static final Pattern MASK_SCOPE =
            Pattern.compile("^(?:[A-Za-z_$][A-Za-z0-9_$]*\\.)*MaskScope\\.([A-Za-z_$][A-Za-z0-9_$]*)$");

    /** {@code a.b.X.class} or {@code a.b.X::class}. */
    private static final Pattern CLASS_LITERAL = Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$.]*(?:\\.class|::class)$");

    private static final Pattern INTEGER = Pattern.compile("^-?\\s*[0-9]+$");

    private static final Pattern NAME = Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*$");

    /** The options of the annotation, as the runtime declares them. */
    private static final List<String> OPTIONS =
            Arrays.asList("value", "head", "tail", "separator", "keep", "using", "scope", "part");

    private MaskedFields() {}

    /** A masked field: its name, and the function that masks it. */
    public static final class Masked {
        private final String field;
        private final String maskType;
        private final String masks;
        private final String shape;
        private final boolean inListOnly;
        private final String separator;
        private final String holder;

        Masked(String field, String maskType, String masks, String shape, boolean inListOnly, String separator) {
            this(field, maskType, masks, shape, inListOnly, separator, null);
        }

        private Masked(
                String field,
                String maskType,
                String masks,
                String shape,
                boolean inListOnly,
                String separator,
                String holder) {
            this.field = field;
            this.maskType = maskType;
            this.masks = masks;
            this.shape = shape;
            this.inListOnly = inListOnly;
            this.separator = separator;
            this.holder = holder;
        }

        /** The same mask on a part of the embedded value the DTO field of that name holds. */
        Masked in(String holderField) {
            return new Masked(field, maskType, masks, shape, inListOnly, separator, holderField);
        }

        /**
         * The function of the mask on a part of the value object a DTO field holds, for a mask with options:
         * {@code Masks.of(dto.getClass(), "home", "geo.memo")}.
         */
        String functionOfPart(String classExpression, String holderField, String path) {
            return String.format("%s.of(%s, \"%s\", \"%s\")", masks, classExpression, holderField, path);
        }

        public String field() {
            return field;
        }

        /** The DTO field holding the embedded value the masked part is in (issue 484), or null for a field of its own. */
        public String holder() {
            return holder;
        }

        /**
         * The qualified constant of {@code @Mask(MaskType.X)} - e.g. {@code io.elasticore.springboot3.mask.MaskType.PHONE}
         * - or null for an annotation with more than the constant.
         */
        public String maskType() {
            return maskType;
        }

        /** The MaskType constant the annotation shapes the value with (ALL when it names none); USING for a class. */
        public String shape() {
            return shape;
        }

        /** scope = MaskScope.LIST: masked only where many rows are written. */
        public boolean inListOnly() {
            return inListOnly;
        }

        /** PARTS: the separator as a string literal gives it, or null. */
        public String separator() {
            return separator;
        }

        /**
         * The expression of the function that masks the value: the MaskType constant, or the runtime's function of
         * the field's annotation on the class the expression names - {@code Masks.of(dto.getClass(), "phone")}.
         */
        public String function(String classExpression) {
            if (maskType != null) return maskType;
            return String.format("%s.of(%s, \"%s\")", masks, classExpression, field);
        }
    }

    /**
     * The fields of the entity's DTO that are written masked and stored as text in the entity under the same name.
     * A field the server sets (@readonly) is left out: the mapper never writes it from a DTO.
     */
    public static List<Masked> of(EntitySpec e) {
        List<Masked> out = new ArrayList<Masked>();
        List<String> names = maskClassNames();
        for (FieldSpec f : e.dtoFields()) {
            Masked found = maskOf(names, e, f);
            if (found == null) continue;
            FieldSpec stored = entityField(e, f.name());
            if (stored == null || !isText(stored) || !isText(f)) continue;
            if (WriteGuardRules.serverSet(f) || WriteGuardRules.serverSet(stored)) continue;
            out.add(found);
        }
        return out;
    }

    private static Masked maskOf(List<String> names, EntitySpec e, FieldSpec f) {
        for (String line : f.dtoNativeAnnotationLines()) {
            Masked found = masked(line, names, e, f);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * The same of a field that reads a value through a relation (@ref(customer.phone)) and has a mask of its own: the
     * mapper writes it back into the related row, so this is the rest of its condition - not the text the answer showed.
     * Empty for a field without a mask.
     */
    static String unlessShown(Syntax syntax, EntitySpec e, FieldSpec f, String stored, String sent) {
        Masked mask = isText(f) ? maskOf(maskClassNames(), e, f) : null;
        if (mask == null) return "";
        return syntax == Syntax.KOTLIN
                ? String.format(" && %s?.let { %s.apply(it) } != %s", stored, mask.function("from.javaClass"), sent)
                : String.format(
                        " && !(%s != null && %s.apply(%s).equals(%s))",
                        stored, mask.function("from.getClass()"), stored, sent);
    }

    /**
     * The statements that keep the stored value, each on a line of its own after the line they follow - empty for
     * an entity without a masked field, so its update is what it was.
     */
    public static String keepStatements(Syntax syntax, EntitySpec e, String indent) {
        List<String> masked = new ArrayList<String>();
        for (Masked m : of(e)) masked.add(keep(syntax, m, "dto"));
        masked.addAll(keepNested(syntax, e, "entity", "dto"));
        return said(masked, keepHeld(syntax, e, "entity", "dto", false), indent);
    }

    /**
     * An update never writes an @updatable(false) value field, as JPA's updatable=false column keeps it: the stored value
     * goes back on the DTO before the mapping. MongoDB has no column of its own that says so.
     */
    public static String notUpdatableStatements(Syntax syntax, EntitySpec e, String indent) {
        return notUpdatable(syntax, e, "dto", indent);
    }

    private static String notUpdatable(Syntax syntax, EntitySpec e, String dto, String indent) {
        StringBuilder sb = new StringBuilder();
        for (FieldSpec f : e.dtoFields()) {
            if (!"false".equals(String.valueOf(f.dslValue("updatable")).trim())) continue;
            FieldSpec stored = entityField(e, f.name());
            if (stored == null || f.isEntityRef() || f.isList() || stored.isEntityRef() || stored.isList()) continue;
            if (WriteGuardRules.serverSet(f) || WriteGuardRules.serverSet(stored)) continue;
            // Also where the row has none: what a request says of it is not written either.
            sb.append('\n')
                    .append(indent)
                    .append(syntax.statement(syntax.setter(dto, f.name(), syntax.getter("entity", f.name()))));
        }
        return sb.toString();
    }

    /**
     * What an update of several rows calls the DTO of one of them: dto, or - with something to keep - a copy, own.
     *
     * @param once whether the DTO is what keeps an @updatable(false) field (MongoDB), and no column
     */
    public static String eachDto(Syntax syntax, EntitySpec e, boolean once) {
        return eachStatements(syntax, e, "", once).isEmpty() ? "dto" : "own";
    }

    /**
     * The same for a row of an update that changes several by a search: each has a copy of the DTO, since what one row
     * keeps is no other's.
     */
    public static String eachStatements(Syntax syntax, EntitySpec e, String indent, boolean once) {
        List<String> masked = new ArrayList<String>();
        for (Masked m : of(e)) masked.add(keep(syntax, m, "own"));
        String kept = said(masked, keepHeld(syntax, e, "entity", "own", true), indent)
                + (once ? notUpdatable(syntax, e, "own", indent) : "");
        if (kept.isEmpty()) return kept;
        return "\n" + indent + syntax.localVar(e.dtoClassName(), "own", MASKED_PARTS + ".copyOf(dto)") + kept;
    }

    private static String said(List<String> masked, List<String> parts, String indent) {
        StringBuilder sb = new StringBuilder();
        if (!masked.isEmpty()) {
            sb.append('\n')
                    .append(indent)
                    .append("// A masked field sent back as the response showed it keeps the stored value.");
        }
        for (String m : masked) sb.append('\n').append(indent).append(m);
        if (!parts.isEmpty()) {
            sb.append('\n')
                    .append(indent)
                    .append("// A part of a value object sent back as shown keeps the stored part.");
        }
        for (String part : parts) sb.append('\n').append(indent).append(part);
        return sb.toString();
    }

    /**
     * A part of a value object no answer shows as it is: its path in the value (home.geo.memo: geo.memo), and the
     * annotation that masks it - or none, for one that is left out of the answers (@view without read), and for one of a
     * value the DTO holds as a DTO, whose views the request follows, that an update does not read.
     */
    static final class Part {
        final String path;
        final String line;
        final Masked mask;

        /** Whether an update keeps the stored one whatever was sent: no answer shows the part, or no request says it. */
        final boolean unsaid;

        Part(String path, String line, Masked mask, boolean unsaid) {
            this.path = path;
            this.line = line;
            this.mask = mask;
            this.unsaid = unsaid;
        }

        static Part unsaid(String path) {
            return new Part(path, null, null, true);
        }
    }

    /** The masked texts of the value object a DTO field holds. Empty for any other field. */
    static List<Part> partsOf(FieldSpec f) {
        List<Part> out = new ArrayList<Part>();
        for (Part part : allPartsOf(f)) {
            if (part.line != null) out.add(part);
        }
        return out;
    }

    private static List<Part> allPartsOf(FieldSpec f) {
        List<Part> out = new ArrayList<Part>();
        if (f.isList() || f.isBaseType() || !SpecFactory.valueObjectsInDto()) return out;
        parts(heldAs(f), "", maskClassNames(), out, 0, false);
        return out;
    }

    /**
     * What an update keeps of a value the DTO field holds. A value written whole keeps every part no answer shows as it
     * is. Layered JPA writes one into the row's own, part by part, so what a request leaves out stays there, and only
     * what it was shown masked is kept; the entries of a list are new ones in every store.
     */
    private static List<Part> keptPartsOf(FieldSpec f) {
        List<Part> all = new ArrayList<Part>();
        if (f.isBaseType()) return all;
        parts(heldAs(f), "", maskClassNames(), all, 0, false);
        // What is in a value kept whole is kept with it.
        List<Part> inside = new ArrayList<Part>();
        for (Part outer : all) {
            if (!outer.unsaid) continue;
            for (Part part : all) if (part.path.startsWith(outer.path + ".")) inside.add(part);
        }
        all.removeAll(inside);
        if (f.isList() || SpecFactory.valueObjectsInDto()) return all;
        List<Part> masked = new ArrayList<Part>();
        for (Part part : all) if (part.line != null) masked.add(part);
        return masked;
    }

    private static boolean heldAsDto(FieldSpec f) {
        return f.dtoTypeName() != null && !f.dtoTypeName().isEmpty();
    }

    /**
     * The class a DTO holds the value as, or the entries of a list of them: the DTO its @dtype names, the value's own in
     * the layered JPA code - null where it has none, for the field is left out - or the value itself.
     */
    private static String heldAs(FieldSpec f) {
        String type = heldAsDto(f) ? f.dtoTypeName() : f.coreItemType();
        if (type.startsWith("List<"))
            type = type.substring(5, type.length() - 1).trim();
        if (heldAsDto(f)
                || SpecFactory.valueObjectsInDto()
                || SpecFactory.embeddedDtos() != SpecFactory.EmbeddedDtos.BOTH_WAYS) return type;
        return JsonViews.loaded() == null || io.elasticore.base.model.core.BaseECoreModelContext.dtoOf(type) == null
                ? null
                : type + "DTO";
    }

    /** The annotation of a part, on the DTO field that holds the value: @Mask(value = MaskType.PHONE, part = "tel"). */
    static String annotationOf(Part part) {
        Matcher a = ANNOTATION.matcher(part.line.trim());
        if (!a.matches()) throw new IllegalArgumentException(part.line);
        String inside = a.group(2) == null ? "" : a.group(2).trim();
        if (!inside.isEmpty()) inside = (topLevelEquals(inside) < 0 ? "value = " : "") + inside + ", ";
        return String.format("@%s(%spart = %s)", a.group(1), inside, RuleText.quote(part.path));
    }

    /** {@code unsaid}: the value itself is one no request says, and so is every part in it. */
    private static void parts(String type, String path, List<String> names, List<Part> out, int depth, boolean unsaid) {
        EntitySpec value = valueObject(type);
        if (value == null || depth > 5) return;
        boolean heldAsDto = JsonViews.loaded().findModelComponent(type, Entity.class) == null;
        for (FieldSpec part : value.ownFields()) {
            Set<String> views = JsonViews.of(value.viewMode(), part.raw(), value.viewedFields());
            FieldAccess access = FieldAccess.of(part, views);
            // What the server sets of a value held as a DTO the mapper takes from none, and keeps itself
            // (keepUncarried).
            boolean byTheMapper = heldAsDto && WriteGuardRules.serverSet(part);
            if (byTheMapper) continue;
            // No answer has it, no request says it, or an update does not read it: what is sent has none of it.
            boolean read = !heldAsDto || views == null || views.contains(JsonViews.UPDATE);
            boolean kept = (unsaid || !access.shown || !access.set || !read) && (!heldAsDto || stores(value, part));
            // A list is kept or written whole.
            if (!access.shown || part.isList()) {
                if (kept) out.add(Part.unsaid(path + part.name()));
                continue;
            }
            Part shown = kept ? Part.unsaid(path + part.name()) : null;
            for (String line : part.dtoNativeAnnotationLines()) {
                if (!namesMask(line)) continue;
                if (isText(part)) {
                    shown = new Part(path + part.name(), line, masked(line, names, value, part), kept);
                } else {
                    ModelCheck.fail(String.format(
                            "%s.%s: %s masks a text, and a %s is none - a value object's field is shown as its own type."
                                    + " Declare the field as a string, or keep it out of the answers with @writeonly.",
                            value.getName(), part.name(), line.trim(), part.typeName()));
                }
                break;
            }
            if (shown != null) out.add(shown);
            // A value in a value is of its own class; in the DTO of one, of what that DTO holds.
            if (!part.isBaseType()) {
                parts(
                        heldAsDto ? heldAs(part) : part.coreItemType(),
                        path + part.name() + ".",
                        names,
                        out,
                        depth + 1,
                        kept);
            }
        }
    }

    /**
     * A value the mapper made from its DTO, or a list of them, with what no DTO brings taken from the stored one - null
     * where the DTO brings every part, or for a type that is no value object held as a DTO.
     */
    static String keepUncarried(Syntax syntax, String stored, String made, String type, String dtype) {
        if (dtype == null || dtype.isEmpty()) return null;
        boolean list = dtype.startsWith("List<");
        List<String> paths = new ArrayList<String>();
        uncarried(type, list ? dtype.substring(5, dtype.length() - 1).trim() : dtype, "", paths, 0);
        if (paths.isEmpty()) return null;
        if (list) {
            List<String> entries = new ArrayList<String>();
            for (String path : paths) entries.add(String.format("%s.unshown(%s)", MASKED_PARTS, RuleText.quote(path)));
            return String.format("%s.keepEach(%s, %s, %s)", MASKED_PARTS, stored, made, String.join(", ", entries));
        }
        String out = made;
        for (String path : paths)
            out = String.format("%s.keepUnshown(%s, %s, %s)", MASKED_PARTS, stored, out, RuleText.quote(path));
        return out;
    }

    private static void uncarried(String type, String dto, String path, List<String> out, int depth) {
        EntitySpec value = valueObject(type);
        EntitySpec held = value == null || type.equals(dto) || depth > 5 ? null : valueObject(dto);
        if (held == null) return;
        for (FieldSpec part : value.ownFields()) {
            if (part.isTransient() || part.hasDsl("formula")) continue;
            FieldSpec carried = null;
            for (FieldSpec d : held.ownFields()) if (d.name().equals(part.name())) carried = d;
            // One taken out of the DTO (code: --) stays among its fields, marked so.
            if (carried == null
                    || carried.hasDsl("disable")
                    || WriteGuardRules.serverSet(part)
                    || WriteGuardRules.serverSet(carried)) {
                out.add(path + part.name());
            } else if (!part.isBaseType() && !part.isList()) {
                // Held as a DTO in turn: by its @dtype, or in the layered JPA code by the value's own.
                uncarried(part.typeName(), heldAs(carried), path + part.name() + ".", out, depth + 1);
            }
        }
    }

    /** Whether the value class has a field of the DTO's too: without one, or with one of another type, none is kept. */
    private static boolean stores(EntitySpec value, FieldSpec part) {
        Field stored =
                value.viewedFields() == null ? null : value.viewedFields().get(part.name());
        return stored != null
                && stored.getTypeInfo()
                        .getCoreItemType()
                        .equals(part.raw().getTypeInfo().getCoreItemType());
    }

    /**
     * The fields of an @embeddable, or of the DTO of one, of any loaded domain. Null for any other type.
     */
    private static EntitySpec valueObject(String type) {
        ECoreModelContext context = JsonViews.loaded();
        if (context == null || type == null) return null;
        Entity entity = context.findModelComponent(type, Entity.class);
        DataTransfer dto = entity == null ? context.findModelComponent(type, DataTransfer.class) : null;
        if (dto != null)
            entity = context.findModelComponent(String.valueOf(TemplateList.namesOf(dto.getMetaInfo())), Entity.class);
        if (entity == null || !entity.getMetaInfo().hasMetaAnnotation("embeddable")) return null;
        ListMap<String, Field> fields = dto == null ? entity.getAllFieldListMap() : dto.getAllFieldListMap();
        EntitySpec spec = new EntitySpec(type);
        ECoreModel model = context.getDomain(
                        (dto == null ? entity : dto).getIdentity().getDomainId())
                .getModel();
        spec.viewed(
                dto == null ? JsonViews.mode(entity, model) : JsonViews.mode(dto, model),
                true,
                entity.getAllFieldListMap());
        if (fields != null) {
            for (Field f : fields.getList()) spec.addField(f);
        }
        return spec;
    }

    /**
     * The statements that keep the parts of the value objects, held as their DTO or as themselves, one a part - for
     * code whose variables are named so.
     */
    static List<String> keepParts(Syntax syntax, EntitySpec e, String entity, String dto) {
        List<String> out = keepNested(syntax, e, entity, dto);
        out.addAll(keepHeld(syntax, e, entity, dto, false));
        return out;
    }

    private static List<String> keepNested(Syntax syntax, EntitySpec e, String entity, String dto) {
        List<String> out = new ArrayList<String>();
        for (Masked m : nested(e)) out.add(keepPart(syntax, m, entity, dto));
        return out;
    }

    /**
     * Where the value a request sends is written whole, a part sent back as the answer showed it is put back in it
     * first. The runtime's MaskedParts reads the stored part and answers the value to write, a copy where a part
     * changes - the value object itself is never changed. {@code each}: of an update that changes several rows, where
     * the parts nested() keeps are kept this way too, on a copy of the value.
     */
    private static List<String> keepHeld(Syntax syntax, EntitySpec e, String entity, String dto, boolean each) {
        List<String> out = new ArrayList<String>();
        for (FieldSpec f : e.dtoFields()) {
            FieldSpec stored = entityField(e, f.name());
            if (stored == null
                    || e.leftOutOfDto(f.name())
                    || stored.isList() != f.isList()
                    || WriteGuardRules.serverSet(f)
                    || WriteGuardRules.serverSet(stored)) continue;
            List<String> entries = new ArrayList<String>();
            for (Part part : keptPartsOf(f)) {
                // Two facts, a statement each: sent back as an answer masked it, and left out by who may not say it. A
                // mask the generator cannot read is said already (masked): the part is written as sent.
                String mask = part.mask == null ? null : part.mask.maskType();
                if (part.mask != null && mask == null) {
                    mask = part.mask.functionOfPart(
                            dto + (syntax == Syntax.KOTLIN ? ".javaClass" : ".getClass()"), f.name(), part.path);
                }
                // The masked fields of a DTO of the value are nested()'s.
                boolean nested = !f.isList()
                        && !each
                        && part.path.indexOf('.') < 0
                        && (heldAsDto(f) || !SpecFactory.valueObjectsInDto());
                for (String by : new String[] {nested ? null : mask, part.unsaid ? "" : null}) {
                    if (by == null) continue;
                    if (f.isList()) {
                        entries.add(String.format(
                                "%s.%s(%s%s)",
                                MASKED_PARTS,
                                by.isEmpty() ? "unshown" : "masked",
                                RuleText.quote(part.path),
                                by.isEmpty() ? "" : ", " + by));
                        continue;
                    }
                    String kept = String.format(
                            "%s.%s(%s, %s, %s%s)",
                            MASKED_PARTS,
                            by.isEmpty() ? "keepUnshown" : "keep",
                            syntax.getter(entity, f.name()),
                            syntax.getter(dto, f.name()),
                            RuleText.quote(part.path),
                            by.isEmpty() ? "" : ", " + by);
                    out.add(syntax.statement(syntax.setter(dto, f.name(), kept)));
                }
            }
            // A list whose values an update and a create do not read alike is matched with the stored one for that.
            if (entries.isEmpty() && !(f.isList() && readsByView(heldAs(f)))) continue;
            out.add(syntax.statement(syntax.setter(
                    dto,
                    f.name(),
                    String.format(
                            "%s.keepEach(%s, %s%s)",
                            MASKED_PARTS,
                            syntax.getter(entity, f.name()),
                            syntax.getter(dto, f.name()),
                            entries.isEmpty() ? "" : ", " + String.join(", ", entries)))));
        }
        return out;
    }

    /** Whether a create and an update do not read the same of a value held as the DTO of that name. */
    private static boolean readsByView(String type) {
        EntitySpec value = valueObject(type);
        if (value == null) return false;
        for (FieldSpec part : value.ownFields()) {
            Set<String> views = JsonViews.of(value.viewMode(), part.raw(), value.viewedFields());
            if (views != null && views.contains(JsonViews.CREATE) != views.contains(JsonViews.UPDATE)) return true;
        }
        return false;
    }

    /**
     * The masked parts of the embedded values the DTO holds as their embeddable's DTO (issue 484): an update writes
     * such a value into the row's own (MapperBaseRules), so a part sent back as the response showed it keeps the
     * stored part, as a field of the DTO's own does.
     */
    static List<Masked> nested(EntitySpec e) {
        List<Masked> out = new ArrayList<Masked>();
        List<String> names = maskClassNames();
        for (FieldSpec d : e.dtoFields()) {
            if (d.isList()) continue;
            io.elasticore.base.model.entity.Entity value = embeddable(d.typeName());
            FieldSpec stored = entityField(e, d.name());
            if (value == null || stored == null || WriteGuardRules.serverSet(stored)) continue;
            if (!heldAsItsDto(d, value)) continue;
            EntitySpec parts = new EntitySpec(value.getIdentity().getName());
            io.elasticore.base.model.core.ListMap<String, io.elasticore.base.model.entity.Field> fields =
                    value.getAllFieldListMap();
            if (fields == null) continue;
            for (io.elasticore.base.model.entity.Field part : fields.getList()) parts.addField(part);
            for (FieldSpec part : parts.ownFields()) {
                if (!isText(part) || WriteGuardRules.serverSet(part)) continue;
                for (String line : part.dtoNativeAnnotationLines()) {
                    Masked found = masked(line, names, parts, part);
                    if (found == null) continue;
                    out.add(found.in(d.name()));
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Whether the DTO holds the value as a DTO, whose parts the response masks: one its @dtype names, or - in the
     * 3.0 layered JPA code - the embeddable's own (SpecFactory.embeddedAsDto). A DTO holding the value class (DDD,
     * hexagonal, MyBatis, MongoDB) masks none of its parts.
     */
    private static boolean heldAsItsDto(FieldSpec d, io.elasticore.base.model.entity.Entity value) {
        String declared = d.dtoTypeName();
        if (declared != null && !declared.isEmpty()) return !declared.startsWith("List<");
        if (io.elasticore.base.model.pub.rules.verify.SpecFactory.valueObjectsInDto()
                || io.elasticore.base.model.pub.rules.verify.SpecFactory.embeddedDtos()
                        != io.elasticore.base.model.pub.rules.verify.SpecFactory.EmbeddedDtos.BOTH_WAYS) return false;
        return io.elasticore.base.model.core.BaseECoreModelContext.dtoOf(
                        value.getIdentity().getName())
                != null;
    }

    /** The @embeddable of that name in any loaded domain, or null. */
    private static io.elasticore.base.model.entity.Entity embeddable(String typeName) {
        if (typeName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.entity.Entity entity =
                    ctx == null ? null : ctx.findModelComponent(typeName, io.elasticore.base.model.entity.Entity.class);
            return entity != null && entity.getMetaInfo().hasMetaAnnotation("embeddable") ? entity : null;
        } catch (RuntimeException notFound) {
            return null;
        }
    }

    /** One field's statement. */
    static String keep(Syntax syntax, Masked m, String dto) {
        String stored = syntax.getter("entity", m.field());
        String sent = syntax.getter(dto, m.field());
        if (syntax == Syntax.KOTLIN) {
            // Every generated property is nullable: the stored value is taken once, and only when there is one.
            return String.format(
                    "%s?.let { if (%s.apply(it) == %s) %s }",
                    stored, m.function(dto + ".javaClass"), sent, syntax.setter(dto, m.field(), "it"));
        }
        return String.format(
                "if (%s != null && %s.apply(%s).equals(%s)) %s",
                stored,
                m.function(dto + ".getClass()"),
                stored,
                sent,
                syntax.statement(syntax.setter(dto, m.field(), stored)));
    }

    /**
     * A masked part of an embedded value: when the row and the request both hold the value, and the part sent is the
     * stored part masked, the stored part goes back on the DTO's value.
     */
    static String keepPart(Syntax syntax, Masked m, String entity, String dto) {
        String held = syntax.getter(entity, m.holder());
        String sent = syntax.getter(dto, m.holder());
        if (syntax == Syntax.KOTLIN) {
            return String.format(
                    "%s?.%s?.let { stored -> %s?.let { sent -> if (%s.apply(stored) == sent.%s) sent.%s = stored } }",
                    held, m.field(), sent, m.function("sent.javaClass"), m.field(), m.field());
        }
        String stored = syntax.getter(held, m.field());
        return String.format(
                "if (%s != null && %s != null && %s != null && %s.apply(%s).equals(%s)) %s",
                held,
                stored,
                sent,
                m.function(sent + ".getClass()"),
                stored,
                syntax.getter(sent, m.field()),
                syntax.statement(syntax.setter(sent, m.field(), stored)));
    }

    /** Whether an annotation line the DSL hands to the DTO is the runtime's mask - the response writes the field masked. */
    public static boolean namesMask(String line) {
        if (line == null) return false;
        Matcher a = ANNOTATION.matcher(line.trim());
        return a.matches() && maskClassNames().contains(a.group(1));
    }

    /**
     * The arguments of an annotation line that names the class, by its name or its simple name - by their names, a
     * lone value under "value"; null for a line that names another class, or whose arguments cannot be split.
     */
    public static Map<String, String> argumentsOf(String line, String className) {
        Matcher a = ANNOTATION.matcher(line.trim());
        if (!a.matches()) return null;
        String name = a.group(1);
        if (!name.equals(className) && !name.equals(className.substring(className.lastIndexOf('.') + 1))) return null;
        return arguments(a.group(2) == null ? "" : a.group(2));
    }

    /** The runtime's class name, and the one the project's runtimePackages renames it to. */
    static List<String> maskClassNames() {
        List<String> names = new ArrayList<String>();
        names.add(MASK);
        RuntimePackages packages;
        try {
            packages = RuntimePackages.fromSystemProperties();
        } catch (IllegalArgumentException ex) {
            // The run itself refuses the mapping before it gets here.
            packages = null;
        }
        if (packages != null) {
            String renamed = packages.rewrite(MASK);
            if (!renamed.equals(MASK)) names.add(renamed);
        }
        return names;
    }

    /**
     * The mask an annotation line names, or null for any other annotation. A mask the generator cannot read - a
     * value that is not a MaskType constant, arguments it cannot split - is said: its field is written as sent.
     */
    static Masked masked(String line, List<String> maskNames, EntitySpec e, FieldSpec f) {
        Matcher a = ANNOTATION.matcher(line.trim());
        if (!a.matches()) return null;
        String name = a.group(1);
        if (!maskNames.contains(name)) return null;
        String pkg = name.substring(0, name.lastIndexOf('.'));
        Map<String, String> args = arguments(a.group(2) == null ? "" : a.group(2));
        String where = String.format("[%s] %s.%s: %s", e.getName(), e.getName(), f.name(), line.trim());
        if (args == null) {
            SourceCode.dslWarnOnce(where + " - its arguments are not read; an update writes the field as sent,"
                    + " masked text included");
            return null;
        }
        String value = args.get("value");
        String constant = null;
        if (value != null) {
            Matcher type = MASK_TYPE.matcher(value);
            if (!type.matches()) {
                SourceCode.dslWarnOnce(where + " names no MaskType constant - an update writes the"
                        + " field as sent, masked text included");
                return null;
            }
            constant = type.group(1);
        }
        if (args.size() == 1 && constant != null) {
            // @Mask(MaskType.X): today's comparison, unchanged.
            return new Masked(f.name(), pkg + ".MaskType." + constant, null, constant, false, null);
        }
        for (String option : args.keySet()) {
            if (!OPTIONS.contains(option)) {
                SourceCode.dslWarnOnce(
                        where + " - " + option + " is not an option of @Mask (" + String.join(", ", OPTIONS) + ")");
            }
        }
        boolean using = args.containsKey("using");
        if (using && !CLASS_LITERAL.matcher(args.get("using")).matches()) {
            SourceCode.dslWarnOnce(where + " - using names a class as X.class (Kotlin: X::class)");
        }
        String shape = using ? "USING" : constant == null ? "ALL" : constant;
        warnUnread(where, args, shape);
        for (String number : new String[] {"head", "tail", "keep"}) {
            String v = args.get(number);
            if (v != null && INTEGER.matcher(v).matches() && v.startsWith("-")) {
                SourceCode.dslWarnOnce(where + " - " + number + " = " + v + " is negative; the runtime reads it as 0");
            }
        }
        boolean list = false;
        String scope = args.get("scope");
        if (scope != null) {
            Matcher s = MASK_SCOPE.matcher(scope);
            if (s.matches() && ("LIST".equals(s.group(1)) || "ALWAYS".equals(s.group(1)))) {
                list = "LIST".equals(s.group(1));
            } else {
                SourceCode.dslWarnOnce(where + " - scope is MaskScope.ALWAYS or MaskScope.LIST");
            }
        }
        return new Masked(f.name(), null, pkg + ".Masks", shape, list, stringLiteral(args.get("separator")));
    }

    /** An option the shape does not read: said, since it changes nothing. */
    private static void warnUnread(String where, Map<String, String> args, String shape) {
        List<String> unread = new ArrayList<String>();
        for (String option : args.keySet()) {
            boolean read;
            switch (option) {
                case "head":
                case "tail":
                    read = "DIGITS".equals(shape);
                    break;
                case "separator":
                case "keep":
                    read = "PARTS".equals(shape);
                    break;
                case "value":
                    read = !"USING".equals(shape);
                    break;
                default:
                    read = true;
            }
            if (!read) unread.add(option);
        }
        if (unread.isEmpty()) return;
        String reader = "USING".equals(shape)
                ? "using names a class, which masks the value in place of the shape"
                : "MaskType." + shape + " does not read " + (unread.size() == 1 ? "it" : "them")
                        + " (head and tail are DIGITS', separator and keep PARTS')";
        SourceCode.dslWarnOnce(where + " - " + String.join(", ", unread) + " changes nothing: " + reader);
    }

    /**
     * The arguments of an annotation by their names - a lone value under "value" - or null where they cannot be
     * split: a bare value among named ones, a name that is not one.
     */
    static Map<String, String> arguments(String inside) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        List<String> pieces = split(inside);
        if (pieces == null) return null;
        if (pieces.size() == 1 && pieces.get(0).isEmpty()) return out;
        for (String piece : pieces) {
            int eq = topLevelEquals(piece);
            if (eq < 0) {
                if (pieces.size() != 1) return null;
                out.put("value", piece);
                continue;
            }
            String key = piece.substring(0, eq).trim();
            String value = piece.substring(eq + 1).trim();
            if (!NAME.matcher(key).matches() || value.isEmpty() || out.containsKey(key)) return null;
            out.put(key, value);
        }
        return out;
    }

    /** The text split at its commas outside brackets and literals, each piece trimmed; null when unbalanced. */
    private static List<String> split(String text) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        char quote = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') quote = c;
            else if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') {
                if (--depth < 0) return null;
            } else if (c == ',' && depth == 0) {
                out.add(text.substring(start, i).trim());
                start = i + 1;
            }
        }
        if (quote != 0 || depth != 0) return null;
        out.add(text.substring(start).trim());
        return out;
    }

    /** The place of the '=' that names an argument: outside literals and brackets, not part of '=='; -1 for none. */
    private static int topLevelEquals(String piece) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < piece.length(); i++) {
            char c = piece.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') quote = c;
            else if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
            else if (c == '=' && depth == 0) {
                boolean twice = (i + 1 < piece.length() && piece.charAt(i + 1) == '=')
                        || (i > 0 && "=!<>".indexOf(piece.charAt(i - 1)) >= 0);
                if (!twice) return i;
            }
        }
        return -1;
    }

    /** The text of a plain string literal ("x", with \" and \\ read), or null for anything else. */
    private static String stringLiteral(String value) {
        if (value == null || value.length() < 2 || value.charAt(0) != '"' || value.charAt(value.length() - 1) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < value.length() - 1; i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                if (i + 1 >= value.length() - 1) return null;
                char next = value.charAt(++i);
                if (next != '"' && next != '\\') return null;
                sb.append(next);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static FieldSpec entityField(EntitySpec e, String name) {
        for (FieldSpec s : e.allFields()) {
            if (s.name().equals(name)) return s;
        }
        return null;
    }

    private static boolean isText(FieldSpec f) {
        String type = f.typeName();
        return type != null && "String".equals(RuleText.simpleName(type.trim()));
    }
}
