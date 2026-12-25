package io.elasticore.base.model.pub.rules.verify;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Where the generated code keeps each field of an entity: read off the annotations or orm.xml over JPA, off the mapper
 * XML over MyBatis. By a reader of the tests' own, as Hibernate and MyBatis would take it - not the generator's
 * (JpaSchemaReader), whose mistakes it is to show. So it reads the code of the last release as well.
 *
 * A field is called by its path, home.inner.role; a relation and a list are left out.
 */
final class WrittenColumns {

    /** The rows of an entity: their table, the column of the key, those of its fields, and what tells them from others'. */
    static final class Rows {
        String table;
        String key;
        final Map<String, String> columns = new LinkedHashMap<String, String>();

        /** The discriminator and its value for this entity, where the table has rows of several; else null. */
        String discriminator;

        String discriminatorValue;

        /** Whether two fields are kept in one column: the entity cannot be stored so. */
        boolean ambiguous() {
            return columns.size() != new java.util.HashSet<String>(columns.values()).size();
        }

        @Override
        public String toString() {
            return table + " " + columns;
        }
    }

    private static final class Written {
        String kind;
        String type;
        String column;
        final Map<String, String> overrides = new LinkedHashMap<String, String>();
    }

    private static final class Type {
        String name;
        String parent;
        String table;
        boolean entity;
        boolean embeddable;
        boolean abstracted;
        String discriminator;
        String discriminatorValue;
        final Map<String, Written> fields = new LinkedHashMap<String, Written>();
    }

    private WrittenColumns() {}

    /** A name as Spring's naming strategy gives it to the database: ROLE_CD and roleCd are role_cd. */
    static String snake(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    /** The rows of each entity of a project, by the entity's name; not of an abstract one. */
    static Map<String, Rows> of(File project, String mode) throws Exception {
        return "mybatis".equals(mode) ? mybatis(project) : jpa(project);
    }

    // ---- MyBatis ---------------------------------------------------------------------

    private static Map<String, Rows> mybatis(File project) throws Exception {
        Map<String, Rows> out = new LinkedHashMap<String, Rows>();
        for (Path f : files(project, ".xml")) {
            String text = text(f);
            if (!text.contains("<mapper ")) continue;
            Rows rows = new Rows();
            String entity = null;
            for (Element e : children(xml(text))) {
                if (e.getTagName().equals("sql") && e.getAttribute("id").equals("from")) {
                    rows.table = e.getTextContent().trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
                }
                if (!e.getTagName().equals("resultMap") || !e.getAttribute("id").equals("row")) continue;
                entity = e.getAttribute("type").replaceAll(".*\\.", "");
                results(e, "", rows);
            }
            if (entity != null && rows.table != null) out.put(entity, rows);
        }
        return out;
    }

    private static void results(Element of, String path, Rows rows) {
        for (Element e : children(of)) {
            String property = path + e.getAttribute("property");
            String column = e.getAttribute("column").toLowerCase(Locale.ROOT);
            if (e.getTagName().equals("association")) results(e, property + ".", rows);
            if (e.getTagName().equals("id") && path.isEmpty()) rows.key = column;
            if (e.getTagName().equals("result")) rows.columns.put(property, column);
        }
    }

    private static final Pattern INSERT = Pattern.compile("INSERT INTO \\w+ \\(([^)]*)\\)\\s*VALUES \\((.*)\\)");
    private static final Pattern SET = Pattern.compile("(?m)^\\s*(\\w+) = #\\{([\\w.]+)");
    private static final Pattern WHERE = Pattern.compile("\\bt\\.(\\w+) (?:=|LIKE) #\\{s\\.([\\w.]+)");
    private static final Pattern GIVEN = Pattern.compile("#\\{([\\w.]+)");

    /** The columns the statements of a mapper XML write a field to and look for it in: {"insert", "role", "role_cd"}. */
    static List<String[]> statements(File project, String entity) throws Exception {
        List<String[]> out = new ArrayList<String[]>();
        for (Path f : files(project, ".xml")) {
            String text = text(f);
            if (!text.contains("<mapper ") || !text.contains("." + entity + "\"")) continue;
            Matcher insert = INSERT.matcher(text);
            while (insert.find()) {
                String[] columns = insert.group(1).trim().split("\\s*,\\s*");
                List<String> values = new ArrayList<String>();
                Matcher value = GIVEN.matcher(insert.group(2));
                while (value.find()) values.add(value.group(1));
                // One written another way, the next number of a sequence, has no field.
                if (values.size() != columns.length) continue;
                for (int i = 0; i < columns.length; i++) {
                    out.add(new String[] {"insert", values.get(i), columns[i].toLowerCase(Locale.ROOT)});
                }
            }
            for (Pattern p : new Pattern[] {SET, WHERE}) {
                Matcher m = p.matcher(text);
                while (m.find()) {
                    out.add(new String[] {
                        p == SET ? "update" : "search", m.group(2), m.group(1).toLowerCase(Locale.ROOT)
                    });
                }
            }
        }
        return out;
    }

    // ---- JPA -------------------------------------------------------------------------

    private static Map<String, Rows> jpa(File project) throws Exception {
        Map<String, Type> types = types(project);
        Map<String, Rows> out = new LinkedHashMap<String, Rows>();
        for (Type t : types.values()) if (t.entity && !t.abstracted) out.put(t.name, rows(types, t));
        return out;
    }

    private static Rows rows(Map<String, Type> types, Type type) {
        Type root = type;
        for (Type t = type; t != null; t = types.get(t.parent)) if (t.entity) root = t;
        Rows rows = new Rows();
        rows.table = root.table != null ? snake(root.table) : snake(root.name);
        // The parents' first, as Hibernate reads them; an entity's own field wins over one of the name above it.
        List<Type> chain = new ArrayList<Type>();
        for (Type t = type; t != null; t = types.get(t.parent)) chain.add(0, t);
        for (Type t : chain) {
            for (Map.Entry<String, Written> f : t.fields.entrySet()) {
                Written w = f.getValue();
                if (w.kind.equals("id")) rows.key = column(f.getKey(), w);
                else add(types, f.getKey(), "", w, Collections.<String, String>emptyMap(), rows.columns);
            }
        }
        for (Type t : types.values()) {
            if (t == root || !t.entity) continue;
            for (Type up = types.get(t.parent); up != null; up = types.get(up.parent)) {
                if (up == root) rows.discriminator = root.discriminator == null ? "dtype" : snake(root.discriminator);
            }
        }
        if (rows.discriminator != null) {
            rows.discriminatorValue = type.discriminatorValue == null ? type.name : type.discriminatorValue;
        }
        return rows;
    }

    /** {@code outer}: what the fields that hold this one say of the columns of its parts, by the path from here. */
    private static void add(
            Map<String, Type> types,
            String name,
            String path,
            Written w,
            Map<String, String> outer,
            Map<String, String> into) {
        if (w.kind.equals("basic")) {
            into.put(path + name, outer.containsKey(name) ? snake(outer.get(name)) : column(name, w));
        }
        if (!w.kind.equals("embedded")) return;
        Map<String, String> overrides = new HashMap<String, String>(w.overrides);
        for (Map.Entry<String, String> o : outer.entrySet()) {
            if (o.getKey().startsWith(name + ".")) overrides.put(o.getKey().substring(name.length() + 1), o.getValue());
        }
        List<Type> chain = new ArrayList<Type>();
        for (Type t = types.get(w.type); t != null; t = types.get(t.parent)) chain.add(0, t);
        for (Type t : chain) {
            for (Map.Entry<String, Written> f : t.fields.entrySet()) {
                add(types, f.getKey(), path + name + ".", f.getValue(), overrides, into);
            }
        }
    }

    private static String column(String field, Written w) {
        return snake(w.column == null || w.column.isEmpty() ? field : w.column);
    }

    private static final Pattern MAPPED = Pattern.compile("(?m)^@(Entity|Embeddable|MappedSuperclass)\\b");

    private static Map<String, Type> types(File project) throws Exception {
        // One of its own: the generator sets up the shared one.
        JavaParser parser =
                new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17));
        Map<String, Type> types = new LinkedHashMap<String, Type>();
        for (Path f : files(project, ".java")) {
            String text = text(f);
            if (!f.toString().replace('\\', '/').contains("/domain/model/")
                    && !MAPPED.matcher(text).find()) continue;
            CompilationUnit unit = parser.parse(text)
                    .getResult()
                    .orElseThrow(() -> new AssertionError("the generated " + f + " is not Java"));
            for (ClassOrInterfaceDeclaration c : unit.findAll(ClassOrInterfaceDeclaration.class)) {
                if (!c.isInterface() && !c.isNestedType()) types.put(c.getNameAsString(), type(c));
            }
        }
        for (Path f : files(project, "orm.xml")) mapped(types, xml(text(f)));
        // A field of a value object's type needs no annotation where the class has one.
        for (Type t : types.values()) {
            for (Written w : t.fields.values()) {
                Type of = types.get(w.type);
                if (w.kind.equals("basic") && of != null && of.embeddable) w.kind = "embedded";
            }
        }
        return types;
    }

    private static Type type(ClassOrInterfaceDeclaration c) {
        Type t = new Type();
        t.name = c.getNameAsString();
        t.parent = c.getExtendedTypes().isEmpty()
                ? null
                : c.getExtendedTypes().get(0).getName().getIdentifier();
        t.entity = c.isAnnotationPresent("Entity");
        t.abstracted = c.isAbstract();
        t.embeddable = c.isAnnotationPresent("Embeddable");
        t.table = text(arg(annotation(c, "Table"), "name"));
        t.discriminator = text(arg(annotation(c, "DiscriminatorColumn"), "name"));
        t.discriminatorValue = text(arg(annotation(c, "DiscriminatorValue"), "value"));
        for (FieldDeclaration f : c.getFields()) {
            if (f.isStatic()) continue;
            for (VariableDeclarator v : f.getVariables()) {
                Written w = new Written();
                w.type = v.getType().asString().replaceAll(".*\\.", "");
                w.kind = kind(f, w.type);
                w.column = text(arg(annotation(f, "Column"), "name"));
                for (AnnotationExpr o : f.findAll(AnnotationExpr.class)) {
                    if (!o.getNameAsString().equals("AttributeOverride")) continue;
                    Expression column = arg(o, "column");
                    if (column instanceof AnnotationExpr)
                        w.overrides.put(text(arg(o, "name")), text(arg((AnnotationExpr) column, "name")));
                }
                t.fields.put(v.getNameAsString(), w);
            }
        }
        return t;
    }

    private static String kind(FieldDeclaration f, String type) {
        for (String other : new String[] {
            "Transient", "Formula", "OneToMany", "ManyToMany", "ManyToOne", "OneToOne", "ElementCollection", "Version"
        }) {
            if (f.isAnnotationPresent(other)) return "none";
        }
        if (f.isAnnotationPresent("Id")) return "id";
        if (f.isAnnotationPresent("Embedded")) return "embedded";
        return type.startsWith("List<") || type.startsWith("Set<") ? "none" : "basic";
    }

    /** mapping: xml - the classes say nothing. A field orm.xml does not name either has the column of its name. */
    private static void mapped(Map<String, Type> types, Element mappings) {
        for (Element c : children(mappings)) {
            String name = c.getAttribute("class").replaceAll(".*\\.", "");
            Type t = types.get(name);
            if (t == null) continue;
            t.entity = c.getTagName().equals("entity");
            t.embeddable = c.getTagName().equals("embeddable");
            for (Element x : children(c)) {
                if (x.getTagName().equals("table")) t.table = x.getAttribute("name");
                if (x.getTagName().equals("discriminator-column")) t.discriminator = x.getAttribute("name");
                if (x.getTagName().equals("discriminator-value"))
                    t.discriminatorValue = x.getTextContent().trim();
                if (!x.getTagName().equals("attributes")) continue;
                for (Element a : children(x)) {
                    Written w = new Written();
                    w.kind = a.getTagName();
                    if (!w.kind.equals("id") && !w.kind.equals("basic") && !w.kind.equals("embedded")) w.kind = "none";
                    Written field = t.fields.get(a.getAttribute("name"));
                    w.type = field == null ? null : field.type;
                    for (Element y : children(a)) {
                        if (y.getTagName().equals("column")) w.column = y.getAttribute("name");
                        if (y.getTagName().equals("attribute-override"))
                            w.overrides.put(
                                    y.getAttribute("name"), children(y).get(0).getAttribute("name"));
                    }
                    t.fields.put(a.getAttribute("name"), w);
                }
            }
        }
    }

    // ---- reading ---------------------------------------------------------------------

    private static AnnotationExpr annotation(NodeWithAnnotations<?> of, String name) {
        return of.getAnnotationByName(name).orElse(null);
    }

    private static Expression arg(AnnotationExpr annotation, String name) {
        if (annotation == null) return null;
        if (annotation.isSingleMemberAnnotationExpr() && name.equals("value"))
            return annotation.asSingleMemberAnnotationExpr().getMemberValue();
        for (MemberValuePair p : annotation.findAll(MemberValuePair.class)) {
            if (p.getNameAsString().equals(name) && p.getParentNode().orElse(null) == annotation) return p.getValue();
        }
        return null;
    }

    private static String text(Expression e) {
        return e != null && e.isStringLiteralExpr() ? e.asStringLiteralExpr().asString() : null;
    }

    private static String text(Path f) throws Exception {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }

    private static List<Path> files(File project, String end) throws Exception {
        try (Stream<Path> all = Files.walk(new File(project, "src/main").toPath())) {
            return all.filter(p -> p.toString().endsWith(end)).sorted().collect(Collectors.toList());
        }
    }

    private static Element xml(String text) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        // The DTD of a mapper is on the network.
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        return f.newDocumentBuilder()
                .parse(new ByteArrayInputStream(text.trim().getBytes(StandardCharsets.UTF_8)))
                .getDocumentElement();
    }

    private static List<Element> children(Element of) {
        List<Element> out = new ArrayList<Element>();
        NodeList all = of.getChildNodes();
        for (int i = 0; i < all.getLength(); i++) {
            Node n = all.item(i);
            if (n instanceof Element) out.add((Element) n);
        }
        return out;
    }
}
