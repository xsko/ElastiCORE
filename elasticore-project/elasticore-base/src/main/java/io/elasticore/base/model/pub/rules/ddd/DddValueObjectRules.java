package io.elasticore.base.model.pub.rules.ddd;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.base.HiddenReference;
import io.elasticore.base.model.pub.rules.base.MapperBaseRules;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * A value object, in Java.
 *
 * It has no identity and no life of its own, so it does not change: it is
 * replaced. The setter that would let it change is not emitted and equality
 * is by value rather than by reference.
 *
 * Separate from the aggregate boundary because this is not the same kind of
 * statement. The boundary is a fact about the model and holds in any
 * language; how a class is made immutable is a fact about the tools - here,
 * Lombok, which is a Java annotation processor and does nothing elsewhere.
 * A language that shapes a value object differently supplies its own rule.
 *
 * A value object that extends another has the values it inherits too. Lombok
 * reads one class at a time, so the constructor that takes them all, and
 * their part in the equality, are written here.
 *
 * Ordered before the file shell, which renders the class annotations at 90.
 */
public class DddValueObjectRules implements CodeRules, io.elasticore.base.model.pub.rules.ImmutableValueObjects {

    private static final String HIDDEN_ROWS = "io.elasticore.springboot3.entity.HiddenRows";

    /**
     * What it says to the mapper, by running for it: a value object has no setters, so its DTO is made into one by the
     * constructor (MapperBaseRules.makeWhole). A reference in it is set by its key alone, after the value is made - by
     * a setter there is none of - so its DTO cannot send one. MyBatis stores none either (MyBatisSql.unsupportedParts):
     * without @dto it refuses the value's own as well, so that is no way out there.
     */
    @Rule(value = MapperBaseRules.MADE_WHOLE, target = "mapper", order = 5)
    void madeWhole(EntitySpec e) {
        if (!e.isEmbeddableType(e.getName())) return;
        boolean mybatis = MyBatisSql.applies(e);
        String relation = null;
        for (FieldSpec f : e.dtoFields()) {
            if (relation == null && f.dslValue("ref") != null) relation = MapperBaseRules.refRelation(e, f, false);
        }
        // One of a class above is in no DTO there.
        if (mybatis && e.isKnownDto(e.dtoClassName())) {
            for (FieldSpec f : e.allFields()) {
                if (relation == null && MyBatisSql.isReferenceFromAbove(e, f)) relation = f.name();
            }
        }
        if (relation == null) return;
        ModelCheck.fail(String.format(
                "[%s] %s.%s: %s refers to another entity, and a value object of ddd and hexagonal is made whole from"
                        + " its DTO, which cannot set a reference - put the reference on the entity that holds the"
                        + " value%s",
                e.domainClassName(),
                e.getName(),
                relation,
                e.dtoClassName(),
                mybatis ? "" : ", or leave @dto off " + e.getName() + ": the DTOs carry the value itself"));
    }

    @Rule(value = "ddd-value-object", target = "entity", order = 80, phase = Rule.Phase.TAIL)
    void valueObject(EntitySpec e) {
        if (!e.hasMeta("embeddable")) return;

        SourceCode c = ctx(e);
        // Everything below is Lombok, and Lombok is Java. Said here because
        // a bundle is only a list of names: this set can be selected next to
        // a Kotlin file shell, and the annotations would then be written
        // into a .kt file that no annotation processor ever reads.
        // ddd-value-object-kt is the counterpart to select instead.
        c.requireSyntax(Syntax.JAVA, "ddd-value-object");

        List<FieldSpec> inherited = inherited(e);
        c.removeClassAnnotation("lombok.Setter");
        c.ensureClassAnnotation(
                inherited.isEmpty()
                        ? AnnoCode.of("lombok.EqualsAndHashCode")
                        : AnnoCode.of("lombok.EqualsAndHashCode").val("callSuper", false));
        // Without a field of its own it would be the no-args one again.
        // With the key of a reference once more it would take that too (replacement).
        if (!e.ownFields().isEmpty() && !hasKeys(e)) c.ensureClassAnnotation(AnnoCode.of("lombok.AllArgsConstructor"));
        c.ensureClassAnnotation(AnnoCode.of("lombok.NoArgsConstructor"));

        for (FieldSpec f : e.ownFields()) {
            c.field(f).comment("Set once; a value object is replaced rather than changed.");
        }
        // The constructor and the with-methods below name their types.
        for (FieldSpec f : inherited) RuleText.registerFieldTypeImport(c, e, f, e.pkg("entity"));
    }

    /**
     * The replacement the class has been claiming all along.
     *
     * Withholding the setter says a value object does not change. It did not
     * say how to get a different one, and without an answer the honest way to
     * vary a single field was the all-args constructor - every other field
     * repeated at the call site, in positional order, which is how the wrong
     * two get swapped. So each field gets a with-method returning a new
     * instance, and "replaced rather than changed" becomes something the code
     * can actually do rather than only something the comment asserts.
     *
     * Ordered after the file shell at 90, which writes the field slot by
     * replacing its paragraph outright and would drop anything appended
     * before it ran - the same seam {@link DddCollectionRules} sits either
     * side of.
     */
    @Rule(value = "ddd-value-object-with", target = "entity", order = 95, phase = Rule.Phase.TAIL)
    void replacement(EntitySpec e) {
        if (!e.hasMeta("embeddable")) return;

        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.JAVA) return;

        List<FieldSpec> inherited = inherited(e);
        List<FieldSpec> all = values(e);
        if (hasKeys(e)) ownConstructor(c, e);
        boolean keeps = false;
        for (FieldSpec f : all) keeps |= !HiddenReference.keysOf(e, f).isEmpty();
        if (!inherited.isEmpty()) {
            wholeConstructor(c, e, inherited, all);
            equality(c, inherited);
        }

        String type = e.getName();
        for (FieldSpec target : all) {
            if (target.isList()) continue;
            StringBuilder args = new StringBuilder();
            for (FieldSpec f : all) {
                if (args.length() > 0) args.append(", ");
                if (f == target) args.append(f.name());
                else if (inherited.contains(f)) args.append(c.syntax().getter("this", f.name()));
                else args.append("this.").append(f.name());
            }

            String made = String.format("new %s(%s)", type, args);
            if (keeps)
                made = String.format("%s.replaced(this, %s, %s)", HIDDEN_ROWS, made, RuleText.quote(target.name()));

            c.varLine("fieldList", "")
                    .varLine(
                            "fieldList",
                            "/** The same value with a different %s. This one is left as it was. */",
                            target.name());
            // The value above answers its own kind; this one keeps what it adds.
            if (inherited.contains(target) && extendsValue(e)) c.varLine("fieldList", "@Override");
            c.varLine(
                            "fieldList",
                            "public %s with%s(%s %s) {",
                            type,
                            target.capitalName(),
                            target.typeName(),
                            target.name())
                    .varLine("fieldList", "    return %s;", made)
                    .varLine("fieldList", "}");
        }
    }

    /** The values in the order the constructor that takes them all has them: the object's own, then those it inherits. */
    public static List<FieldSpec> values(EntitySpec e) {
        return e.allFields();
    }

    /** The values the object takes over from the class it extends. */
    private static List<FieldSpec> inherited(EntitySpec e) {
        Set<String> own = new LinkedHashSet<String>();
        for (FieldSpec f : e.ownFields()) own.add(f.name());
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : values(e)) if (!own.contains(f.name())) out.add(f);
        return out;
    }

    /** Whether the class has the key of one of its own references once more (HiddenReference). */
    private static boolean hasKeys(EntitySpec e) {
        for (FieldSpec f : e.ownFields()) if (!HiddenReference.keysOf(e, f).isEmpty()) return true;
        return false;
    }

    /** The constructor Lombok makes elsewhere, without the keys of hidden rows, which are no values of the object. */
    private static void ownConstructor(SourceCode c, EntitySpec e) {
        StringBuilder params = new StringBuilder();
        for (FieldSpec f : e.ownFields()) {
            if (params.length() > 0) params.append(", ");
            params.append(f.typeName()).append(' ').append(f.name());
        }
        c.varLine("fieldList", "").varLine("fieldList", "public %s(%s) {", e.getName(), params);
        for (FieldSpec f : e.ownFields()) c.varLine("fieldList", "    this.%s = %s;", f.name(), f.name());
        c.varLine("fieldList", "}");
    }

    private static boolean extendsValue(EntitySpec e) {
        return e.parentName() != null && e.isEmbeddableType(e.parentName().trim());
    }

    private static void wholeConstructor(SourceCode c, EntitySpec e, List<FieldSpec> inherited, List<FieldSpec> all) {
        StringBuilder params = new StringBuilder();
        for (FieldSpec f : all) {
            if (params.length() > 0) params.append(", ");
            params.append(f.typeName()).append(' ').append(f.name());
        }
        c.varLine("fieldList", "")
                .varLine("fieldList", "/** With the values it inherits, after its own. */")
                .varLine("fieldList", "public %s(%s) {", e.getName(), params);
        if (extendsValue(e)) {
            c.varLine("fieldList", "    super(%s);", String.join(", ", superArguments(e, inherited)));
        } else {
            // An @abstract class takes them one by one, as every entity that extends it does.
            for (FieldSpec f : inherited) {
                c.varLine("fieldList", "    %s;", c.syntax().setter("this", f.name(), f.name()));
            }
        }
        for (FieldSpec f : e.ownFields()) c.varLine("fieldList", "    this.%s = %s;", f.name(), f.name());
        c.varLine("fieldList", "}");
    }

    /** What the value above takes, in its constructor's order; null for one this object declares again. */
    private static List<String> superArguments(EntitySpec e, List<FieldSpec> inherited) {
        Set<String> given = new LinkedHashSet<String>();
        for (FieldSpec f : inherited) given.add(f.name());
        Set<String> above = new LinkedHashSet<String>();
        for (ValuePart p : e.allValueParts(e.parentName().trim())) {
            above.add(p.through.isEmpty() ? p.field.getName() : p.through.get(0).getName());
        }
        List<String> out = new ArrayList<String>();
        for (String name : above) out.add(given.contains(name) ? name : "null");
        return out;
    }

    /** Lombok compares the fields of this class; what is inherited takes part through this method. */
    private static void equality(SourceCode c, List<FieldSpec> inherited) {
        List<String> values = new ArrayList<String>();
        for (FieldSpec f : inherited) values.add(c.syntax().getter("this", f.name()));
        c.varLine("fieldList", "")
                .varLine("fieldList", "/** The values it inherits: two of these are the same where every value is. */")
                .varLine("fieldList", "@EqualsAndHashCode.Include")
                .varLine("fieldList", "private Object[] inheritedValues() {")
                .varLine("fieldList", "    return new Object[] {%s};", String.join(", ", values))
                .varLine("fieldList", "}");
    }
}
