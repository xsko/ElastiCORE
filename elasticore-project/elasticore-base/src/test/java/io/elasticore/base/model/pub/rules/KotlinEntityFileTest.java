package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The entity artifact rendered in Kotlin, through the same field rules the
 * Java modes use.
 *
 * The point of the seam is that only the file shell is per-language, so
 * these check that the persistence annotations arrive unchanged and that
 * the declaration, imports and properties are Kotlin's.
 */
public class KotlinEntityFileTest {

    private static class TestLoader extends AbstractModelLoader {
        Field parse(String name, String line) {
            return super.parseFieldLine(name, line, null);
        }
    }

    private final TestLoader loader = new TestLoader();

    private EntitySpec bookmark() {
        return new EntitySpec("Bookmark")
                .domain("content", "Content")
                .pkg("entity", "io.elasticore.blueprint.domain.content.entity")
                .addField(loader.parse("bookmarkId", "long @id @sequence"))
                .addField(loader.parse("memo", "string(200)"));
    }

    private String render(EntitySpec e) {
        return RuleCatalog.standard()
                .engineFor("jpa-springboot-kt")
                .templateSet(SourceCode.TemplateSet.KOTLIN)
                .run(e, "entity")
                .render();
    }

    @Test
    public void packageAndImports_carryNoSemicolon() {
        String out = render(bookmark());

        assertTrue(out.contains("package io.elasticore.blueprint.domain.content.entity\n"), out);
        assertTrue(out.contains("import jakarta.persistence.Column\n"), out);
        assertFalse(out.contains("import jakarta.persistence.Column;"), out);
    }

    /** The supertype list follows the class name in Kotlin. */
    @Test
    public void classDeclaration_isKotlins() {
        assertTrue(render(bookmark()).contains("class Bookmark : java.io.Serializable {"),
                render(bookmark()));
    }

    /** A parent is constructed where an interface is only named. */
    @Test
    public void parent_isConstructedInTheSupertypeList() {
        String out = render(bookmark().parent("ContentBase"));
        assertTrue(out.contains("class Bookmark : ContentBase(), java.io.Serializable {"), out);
    }

    /**
     * Issue 478: with no @extend, the entity a @rollup(entity=X) names is the parent, constructed in the supertype
     * list as an @extend parent is - the model gives the entity X's fields, and its DTO and mapper read them.
     */
    @Test
    public void rollupTargetWithoutExtend_isTheParent() {
        EntitySpec e = new EntitySpec("CardPayment")
                .domain("shop", "Shop")
                .pkg("entity", "io.elasticore.blueprint.domain.shop.entity")
                .meta("rollup", null)
                .meta("rollupTarget", "Payment")
                .rollupParent("Payment")
                .meta("rollup.discriminator", "CARD")
                .addField(loader.parse("approvalNo", "string(15)"));

        String out = render(e);

        assertTrue(out.contains("class CardPayment : Payment(), java.io.Serializable {"), out);
        assertTrue(out.contains("@DiscriminatorValue(\"CARD\")"), out);
        assertFalse(out.contains("@Table"), out);
    }

    /**
     * Fields become properties: the type follows the name, and one the DSL
     * did not mark required is nullable and starts null.
     */
    @Test
    public void fields_becomeNullableProperties() {
        String out = render(bookmark());

        assertTrue(out.contains("var memo: String? = null"), out);
        assertFalse(out.contains("private String memo;"), out);
    }

    /** The persistence rules are shared, so their annotations arrive intact. */
    @Test
    public void persistenceAnnotations_comeFromTheSharedRules() {
        String out = render(bookmark());

        assertTrue(out.contains("@Id"), out);
        assertTrue(out.contains("@Column(name = \"memo\", length = 200)"), out);
        assertTrue(out.contains("@Entity"), out);
        assertTrue(out.contains("@Table(name = \"bookmark\")"), out);
        assertTrue(out.contains("@EntityListeners(AuditingEntityListener::class)"), out);
        assertFalse(out.contains("AuditingEntityListener.class"),
                "a class literal is written ::class in Kotlin: " + out);
    }

    /** Issue 476: the enums a single-table root's annotations name are imported in Kotlin as well. */
    @Test
    public void discriminatorRoot_importsTheEnumsItsAnnotationsName() {
        EntitySpec e = new EntitySpec("Payment")
                .domain("shop", "Shop")
                .pkg("entity", "io.elasticore.blueprint.domain.shop.entity")
                .addField(loader.parse("type", "string @discriminator(BASE)"))
                .addField(loader.parse("id", "string(30) @id"));

        String out = render(e);

        assertTrue(out.contains("@Inheritance(strategy = InheritanceType.SINGLE_TABLE)"), out);
        assertTrue(out.contains("discriminatorType = DiscriminatorType.STRING"), out);
        assertTrue(out.contains("import jakarta.persistence.InheritanceType\n"), out);
        assertTrue(out.contains("import jakarta.persistence.DiscriminatorType\n"), out);
    }

    /**
     * shipTo: Address @embedded(ship): each column of the embedded value is renamed by an AttributeOverride. Kotlin
     * writes an annotation inside another one as a constructor call - column = Column(...) - and passes the array
     * value of @AttributeOverrides as a vararg, without brackets. Written as Java writes them (column = @Column(...),
     * @AttributeOverrides([...])) the entity did not compile.
     */
    @Test
    public void embeddedWithPrefix_isWrittenAsKotlinWritesNestedAnnotations() {
        EntitySpec e = bookmark()
                .knownEntity("Address")
                .knownEmbeddable("Address", java.util.Arrays.asList("zipCode", "street"))
                .addField(loader.parse("shipTo", "Address @embedded(ship)"));

        String out = render(e);

        assertTrue(out.contains("@AttributeOverrides(\n"), out);
        assertTrue(
                out.contains(" AttributeOverride(name = \"zipCode\", column = Column(name = \"ship_zip_code\"))\n"),
                out);
        assertTrue(
                out.contains(", AttributeOverride(name = \"street\", column = Column(name = \"ship_street\"))\n"), out);
        assertFalse(out.contains("@AttributeOverrides(["), out);
        assertFalse(out.contains("])"), out);
        assertFalse(out.contains("@Column(name = \"ship_"), out);
        assertTrue(out.contains("import jakarta.persistence.AttributeOverride\n"), out);
    }

    /**
     * tags: List&lt;Color&gt; of an enum is an element collection whose table joins by map_seq. joinColumns is an
     * array: Kotlin writes it in brackets, the annotation in it as a constructor call. Java's form,
     * joinColumns = @JoinColumn(...), did not compile in Kotlin. The property stays a List; its field is written
     * List&lt;Color&gt;, which Hibernate maps, rather than List&lt;? extends Color&gt;, which it refused.
     */
    @Test
    public void enumList_joinColumnsIsAKotlinArray() {
        EntitySpec e = bookmark().knownEnum("Color", "2", true).addField(loader.parse("tags", "List<Color>"));

        String out = render(e);

        assertTrue(
                out.contains(
                        "@CollectionTable(name = \"bookmark_tags\", joinColumns = [JoinColumn(name = \"map_seq\")])"),
                out);
        assertFalse(out.contains("joinColumns = @JoinColumn"), out);
        assertTrue(out.contains("var tags: List<@JvmSuppressWildcards Color>? = null"), out);
    }

    /** Over MyBatis and MongoDB the entity keeps List&lt;Color&gt; as before: they map no element collection. */
    @Test
    public void enumList_outsideJpaIsAsBefore() {
        for (String mode : new String[] {"mybatis", "mongo"}) {
            EntitySpec e = bookmark()
                    .config("mode", mode)
                    .knownEnum("Color", "2", true)
                    .addField(loader.parse("tags", "List<Color>"));
            String out = render(e);
            assertTrue(out.contains("var tags: List<Color>? = null"), mode + ": " + out);
            assertTrue(out.contains("joinColumns = @JoinColumn(name = \"map_seq\")"), mode + ": " + out);
        }
    }

    /**
     * Lombok is a Java annotation processor and does nothing for Kotlin, which
     * has its own accessors - so the accessor rule is not in this bundle.
     */
    @Test
    public void lombokIsNotEmittedForKotlin() {
        String out = render(bookmark());

        assertFalse(out.contains("@Getter"), out);
        assertFalse(out.contains("@Setter"), out);
        assertFalse(out.contains("lombok"), out);
    }

    /**
     * A target with no Kotlin skeleton must not reach the Java one: a
     * template is only text, and the fallback would be emitted as-is.
     *
     * The target is a name no skeleton will ever have, so this keeps testing
     * the guard rather than whichever artifact has not been ported yet.
     */
    @Test
    public void missingKotlinSkeleton_refusesTheJavaFallback() {
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                RuleCatalog.standard()
                        .engineFor("jpa-springboot-kt")
                        .templateSet(SourceCode.TemplateSet.KOTLIN)
                        .run(bookmark(), "no-such-artifact")
                        .render());

        assertTrue(ex.getMessage().contains("no-such-artifact"), ex.getMessage());
    }

    /** Java is what it was: the same entity through the v3 mode is unchanged. */
    @Test
    public void javaModeStillWritesJava() {
        String out = RuleCatalog.standard()
                .engineFor("jpa-entity", "jpa-entity-annotations", "jpa-entity-file")
                .templateSet(SourceCode.TemplateSet.V3)
                .run(bookmark(), "entity")
                .render();

        assertTrue(out.contains("import jakarta.persistence.Column;"), out);
        assertTrue(out.contains("public class Bookmark implements java.io.Serializable {"), out);
        assertEquals(-1, out.indexOf("var memo"), out);
    }
}
