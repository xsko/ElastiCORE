package io.elasticore.base.model.pub.rules.lang.kotlin;

import io.elasticore.base.model.pub.rules.base.JpaEntityAnnotationRules;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Full-file entity rendering in Kotlin (kt/entity.tmpl).
 *
 * Only the class declaration and the file's own slots differ from the Java
 * clean mode: the persistence annotations, the column and relation rules,
 * the import collection - all of it is shared, because an annotation reads
 * the same in both languages and a rule that decides @Column(name = "x")
 * has nothing to say about which language writes it.
 *
 * What Kotlin needs of its own is the supertype list, which follows the
 * class name rather than preceding it, and calls the parent's constructor.
 *
 * Compose with the field rules: engineFor("jpa-entity", "jpa-entity-file-kt").
 */
public class KotlinEntityFileRules implements CodeRules {

    /**
     * A collection of entities is a MutableList.
     *
     * Kotlin's List is covariant, and against an open element type - every
     * entity is opened by the all-open plugin - the field compiles to
     * java.util.List&lt;? extends Category&gt;. Hibernate reads that wildcard as
     * a raw collection and refuses to build the persistence unit:
     * "Collection 'Category.subCategories' is declared with a raw type".
     * Nothing had booted a generated Kotlin entity with such a collection
     * until an HTTP test did. MutableList is invariant, so no wildcard is
     * written. Runs before the aggregate rules, which may narrow it further.
     */
    @Rule(value = "kt-entity-collections", order = 80)
    void invariantCollections(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.KOTLIN || !f.isList() || !f.isEntityRef()) return;
        c.field(f).type(listType(f));
    }

    public static String listType(FieldSpec f) {
        return String.format("MutableList<%s>", f.coreItemType());
    }

    @Rule(value = "kt-entity-file", order = 90, phase = Rule.Phase.TAIL)
    void fileVars(EntitySpec e) {
        SourceCode c = ctx(e);
        c.requireSyntax(Syntax.KOTLIN, "kt-entity-file");

        // The same question a Java artifact asks of its fields, with the same
        // answer: the type a field declares is the type the file imports.
        for (FieldSpec f : e.ownFields()) {
            RuleText.registerFieldTypeImport(c, e, f, e.pkg("entity"));
        }
        RuleText.registerParentImport(c, e.parentName(), e.pkg("entity"));

        c.var("packageName", e.pkg("entity"))
         .var("className", e.getName())
         .var("classAnnotationList", c.renderClassAnnotations())
         .var("classDeclaration", classDeclaration(e))
         .var("importList", RuleText.stripTrailing(
                 c.renderImports() + JpaEntityAnnotationRules.nativeLineImports(e, c.syntax())))
         .varLines("fieldList", RuleText.linesOf(RuleText.stripTrailing(c.renderFieldBlock())));
    }

    /** The members of a JPA entity are open (KotlinOpen): the last word on the body, after every rule that adds to it. */
    @Rule(value = "kt-entity-open", order = 1000, phase = Rule.Phase.TAIL)
    void openMembers(EntitySpec e) {
        if (!KotlinOpen.applies(e)) return;
        ctx(e).rewriteVarLines("fieldList", KotlinOpen.opensProperties(e) ? KotlinOpen::member : KotlinOpen::function);
    }

    /**
     * A JPA entity is open for Hibernate's proxies, whether or not the build has the all-open plugin. So is a value
     * object another one extends: a MyBatis project applies no plugin, and a MongoDB one opens its documents alone.
     * There an entity with no collection of its own is no document, and says it where one extends it.
     */
    private String classDeclaration(EntitySpec e) {
        return KotlinClass.declaration(
                e.getName(),
                e.hasMeta("abstract")
                        ? "abstract"
                        : e.isExtendedValue() || MongoDocs.extendedAndNoDocument(e) ? "open" : KotlinOpen.modifier(e),
                e.parentName(),
                "java.io.Serializable");
    }
}
