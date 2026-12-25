package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.DomainSpec;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The Q class, ported from the second artifact EntitySrcFilePublisher emits.
 *
 * One class per domain - or per package, where domains share it (DomainSpec.queryDomains) -
 * holding a nested type per entity that names the
 * entity's fields: each field offers the metadata a Specification is built
 * from, its own name as a constant, and - for a relation - a way to carry on
 * into the entity it points at.
 *
 * An @abstract entity has no table to query, so it contributes nothing.
 */
public class QBaseRules implements CodeRules {

    /** The slot the Q class's members are written into. */
    private static final String MEMBERS = "fieldList";

    /** The package of the Q class that names an entity of another domain, or null for no entity. */
    public static String foreignQueryPackage(String typeName, boolean compatible) {
        if (typeName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.entity.Entity entity = ctx == null ? null
                    : ctx.findModelComponent(typeName, io.elasticore.base.model.entity.Entity.class);
            if (entity == null) return null;
            io.elasticore.base.model.ECoreModel model =
                    ctx.getDomain(entity.getIdentity().getDomainId()).getModel();
            return compatible ? model.getNamespace("entity") : queryPackage(model);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Where a domain's Q class is: beside its entities, or on the persistence side where the domain keeps JPA out of its
     * model (mapping: xml). What writes the class and what names another domain's ask here.
     */
    public static String queryPackage(io.elasticore.base.model.ECoreModel model) {
        return "xml".equalsIgnoreCase(model.getConfig("mapping", ""))
                ? persistencePackage(model)
                : model.getNamespace("entity");
    }

    /** Where the persistence side of a domain goes: the persistence namespace, else the repository's. */
    public static String persistencePackage(io.elasticore.base.model.ECoreModel model) {
        String persistence = model.getNamespace("persistence");
        return persistence == null || persistence.isEmpty() ? model.getNamespace("repository") : persistence;
    }

    @Rule(value = "q-vars", target = "Q", order = 10)
    void vars(DomainSpec d) {
        SourceCode c = ctx(d);

        for (DomainSpec of : d.queryDomains()) {
            for (EntitySpec e : of.entities()) {
                if (!e.isMappedSuperclass()) entityMeta(c, of, e);
            }
        }

        if (!c.hasVarLines(MEMBERS)) {
            c.dontMake();
            return;
        }

        header(c, d);
    }

    /** The package and the imports, in either language. */
    public static void header(SourceCode c, DomainSpec d) {
        c.var("packageName", d.sharesQuery() ? d.queryPackage() : d.pkg("entity"));
        java.util.List<String> imports = d.sharesQuery() ? d.queryImports() : d.qImports();
        if (!imports.isEmpty()) c.varLines("importList", imports);
    }

    /**
     * What stands before the nested type a relation goes on into: nothing in the same Q, else the package of the other
     * domain's. Null for a type no Q names, and for an entity whose Q is a class of the same full name in another
     * module: from here that name is this class (RulesGenRunner says so).
     */
    public static String qualifier(DomainSpec d, EntitySpec e, String type, boolean compatible) {
        if (d.sharedQueryEntity(type) != null) return "";
        if (e.isKnownEntity(type)) {
            String prefix = d.qPackageOf(type);
            return prefix == null || prefix.isEmpty() ? "" : prefix + ".Q.";
        }
        String pkg = foreignQueryPackage(type, compatible);
        return pkg == null || pkg.equals(d.queryPackage()) ? null : pkg + ".Q.";
    }

    /** The nested type that names one entity's fields. */
    private void entityMeta(SourceCode c, DomainSpec d, EntitySpec e) {
        String name = e.getName();
        String holder = holder(c, e);

        c.varLine(MEMBERS, "public static $%s<%s> %s=new $%s<>();", name, name, name, name)
                .varLine(MEMBERS, "public static class $%s<T> {", name)
                .varLine(MEMBERS, "")
                .varLine(MEMBERS, "    private FieldInfo %s=null;", holder)
                .varLine(MEMBERS, "    public $%s() {}", name)
                .varLine(MEMBERS, "    public $%s(FieldInfo p) {this.%s=p;}", name, holder);

        for (String spec : new String[]{"JoinSpec", "UpdateSpec", "DeleteSpec"}) {
            c.varLine(MEMBERS, "    public static %s<%s> %s() {", spec, name, RuleText.uncapital(spec))
             .varLine(MEMBERS, "    \treturn new %s<>(%s.class);", spec, name)
             .varLine(MEMBERS, "    }");
        }

        // Inherited columns are named too: the class describes the table,
        // not the declaration.
        for (FieldSpec f : e.allFields()) {
            field(c, d, e, f);
        }

        c.varLine(MEMBERS, "}")
         .varLine(MEMBERS, "");
    }

    /** The member that holds the relation this one continues from: p, unless a field of the entity is called that. */
    private static String holder(SourceCode c, EntitySpec e) {
        return c.compatible() ? "p" : RuleText.beside(e, "p");
    }

    /** What one field contributes: its metadata, its name, and how it is queried. */
    private void field(SourceCode c, DomainSpec d, EntitySpec e, FieldSpec f) {
        String name = f.name();
        String capital = f.capitalName();

        // Only a generic declaration carries a base type worth naming.
        String baseType = "null";
        if (f.isGenericType()) {
            String declared = f.baseFieldTypeName();
            if (declared != null && !declared.isEmpty()) {
                baseType = String.format("%s.class", declared);
            }
        }

        c.varLine(MEMBERS, "")
                .varLine(
                        MEMBERS,
                        "    public final FieldInfo<T> get%s()"
                                + " {return new FieldInfo(%s.class,%s,%s.class, %s,%s);}",
                        capital,
                        e.getName(),
                        RuleText.quote(name),
                        f.coreItemType(),
                        baseType,
                        holder(c, e))
                .varLine(MEMBERS, "    public final String %s=%s;", name, RuleText.quote(name));

        String type = f.coreItemType();
        if (f.isBaseType() || e.isKnownEnum(type)) {
            c.varLine(MEMBERS, "    public Specification<T> %s(Op op,Object value)"
                            + " {return get%s().where(op,value);}", name, capital)
             .varLine(MEMBERS, "    public Specification<T> %s(Op op,Object value,boolean chkEmpty)"
                            + " {return get%s().where(op,value,chkEmpty);}", name, capital);
            return;
        }

        // Only a single relation can be carried on into. A collection has no
        // one row to continue from, and 2.x resolves the reference from the
        // declared type, which for a list never names an entity.
        //
        // A self-reference is a relation like any other, and is named too.
        if (!f.isList()) {
            // A relation continues into the other entity's own nested type.
            // One in another domain is reached through that domain's Q, since
            // an unqualified name would resolve to this one. The entity
            // resolves across every loaded domain, as 2.x resolves it.
            String qualifier = qualifier(d, e, type, c.compatible());
            if (qualifier != null) {
                c.varLine(MEMBERS, "    public final %s$%s<T> %s() {return new %s$%s(get%s());}",
                        qualifier, type, name, qualifier, type, capital);
            }
        }
    }
}
