package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.PortSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Base rules for a transaction port, ported from PortSrcPublisher: an
 * interface whose implementation ElastiCORE supplies at runtime.
 *
 * What the port reaches is declared on the interface - an HTTP service with
 * its url and timeouts, or a database with its datasource and sql source -
 * and an HTTP operation additionally declares the endpoint it calls.
 *
 * A proto port is a different artifact and is not produced here.
 */
public class PortBaseRules implements CodeRules {

    private static final String DEFAULT_CONTENT_TYPE = "application/json";

    /** An entity written as a port's type is what was written, with every field it has: said, where some are kept back. */
    private static void anEntityItself(PortSpec p, PortSpec.Operation op, String does, String type) {
        String of = type == null ? "" : type.trim();
        if (of.startsWith("List<")) of = of.substring(5, of.length() - 1).trim();
        List<String> kept = ReferenceInValue.keptBack(of);
        if (kept.isEmpty()) return;
        SourceCode.dslWarnOnce(String.format(
                "[elcore3] %s.%s %s %s, the entity itself, with %s - which the answers of %s leave out, mask or guard. Write"
                        + " %sDTO, or a DTO of the port's own, where the other system is not to have them.",
                p.id(), op.name(), does, of, String.join(", ", kept), of, of));
    }

    /**
     * The parts of a multipart body are named after the fields: that is what the other system has always been sent, so a
     * field that has another name in the JSON is said.
     */
    private static void namesOfParts(PortSpec p, PortSpec.Operation op) {
        String contentType = op.contentType() == null ? "" : op.contentType().toLowerCase(Locale.ROOT);
        if (!contentType.contains("multipart/form-data")) return;
        String body = null;
        for (String[] param : op.params()) {
            // A part of its own (@contentType) is the JSON of the object, by the names of the JSON.
            if (param[0].startsWith("@MultipartContentType")) return;
            if (!PortSpec.Operation.isSimple(param))
                body = PortSpec.Operation.typeOf(param).trim();
        }
        for (FieldSpec f : ReferenceInValue.fieldsOf(body)) {
            String json = f.dslValueAny("jsonproperty", "json");
            if (json == null
                    || json.isEmpty()
                    || json.equals(f.name())
                    || !FieldAccess.of(f, JsonViews.of(f.entity(), f)).set) continue;
            SourceCode.dslWarnOnce(String.format(
                    "[elcore3] %s.%s sends %s as multipart/form-data, where the part is called %s: @json(%s) names it in JSON"
                            + " and in a form. If the other system wants the part %s, name the field so.",
                    p.id(), op.name(), body, f.name(), json, json));
        }
    }

    @Rule(value = "port-vars", target = "port", order = 10)
    void vars(PortSpec p) {
        if ("proto".equalsIgnoreCase(p.protocol())) {
            ctx(p).dontMake();
            return;
        }

        // A port with nothing to call is not a port. 2.x reaches the same
        // conclusion by assembling the body first and returning when it is
        // empty (PortSrcPublisher.publish).
        if (p.operations().isEmpty()) {
            ctx(p).dontMake();
            return;
        }

        SourceCode c = ctx(p);
        if (!c.compatible() && "http".equals(p.protocol())) {
            for (PortSpec.Operation op : p.operations()) {
                for (String[] param : op.params()) anEntityItself(p, op, "sends", PortSpec.Operation.typeOf(param));
                anEntityItself(p, op, "reads its answer into", op.returnType());
                namesOfParts(p, op);
            }
        }
        if (p.springHttp()) {
            // A Spring HTTP service client (httpPort: spring, Spring Boot 4).
            c.template("portSpring")
             .var("packageName", p.pkg("port"))
             .var("entityPackageName", p.pkg("entity"))
             .var("dtoPackageName", p.pkg("dto"))
             .var("className", p.getName())
             .var("description", p.description() == null || p.description().isEmpty() ? p.getName() : p.description())
             .var("groupName", SpringHttpPorts.group(p))
             .var("configClassName", SpringHttpPorts.configClassName(p.domainClassName()));
            SpringHttpPorts.operations(c, p);
            if (p.pkg("enumeration") != null) c.var("enumPackageName", p.pkg("enumeration"));
            // A type of another domain - a DTO, an enum - is imported from there (issue 331).
            List<String> other = otherDomainImports(p);
            if (!other.isEmpty()) {
                String end = c.syntax() == Syntax.KOTLIN ? "" : ";";
                c.var("importList", String.join(end + "\nimport ", other));
            }
            return;
        }
        c.var("packageName", p.pkg("port"))
                .var("entityPackageName", p.pkg("entity"))
                .var("dtoPackageName", p.pkg("dto"))
                .var("j2eePkgName", "jakarta")
                .var("className", p.getName())
                .var("description", p.description() == null ? "" : p.description())
                .var("classAnnotationList", serviceAnnotation(p) + (c.compatible() ? "" : sentReferences(c, p)));
        operations(c, p);
        // A method that takes the page or the order it asks for names Spring Data's type.
        // The 2.x skeleton imports neither; its output stays as it was.
        if (!c.compatible()) {
            String end = c.syntax() == Syntax.KOTLIN ? "" : ";";
            StringBuilder imports = new StringBuilder(pagingImports(p, end));
            // A type of another domain - a DTO, an enum - is imported from there (issue 331).
            for (String fqcn : otherDomainImports(p)) {
                if (imports.length() > 0) imports.append(end).append("\nimport ");
                imports.append(fqcn);
            }
            if (imports.length() > 0) c.var("importList", imports.toString());
        }

        if (p.pkg("enumeration") != null) c.var("enumPackageName", p.pkg("enumeration"));
    }

    /**
     * The model types of another domain the port's methods name - a parameter's, a return's - by their
     * full names. The port's own domain is imported by its packages already.
     */
    public static List<String> otherDomainImports(PortSpec p) {
        List<String> own = ownPackages(p);
        List<String> out = new ArrayList<String>();
        for (PortSpec.Operation op : p.operations()) {
            List<String> types = new ArrayList<String>();
            types.add(op.returnType());
            for (String[] param : op.params()) types.add(PortSpec.Operation.typeOf(param));
            for (String type : types) {
                for (String fqcn : RuleText.modelTypeImports(type, own)) {
                    if (!out.contains(fqcn)) out.add(fqcn);
                }
            }
        }
        return out;
    }

    /** Pageable and Sort, as the methods' parameters name them without a package: the import line's text. */
    static String pagingImports(PortSpec p, String end) {
        List<String> types = new ArrayList<String>();
        for (PortSpec.Operation op : p.operations()) {
            for (String[] param : op.params()) {
                String type = PortSpec.Operation.typeOf(param).trim();
                if (("Pageable".equals(type) || "Sort".equals(type)) && !types.contains(type)) types.add(type);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String type : types) {
            if (sb.length() > 0) sb.append(end).append("\nimport ");
            sb.append("org.springframework.data.domain.").append(type);
        }
        return sb.toString();
    }

    /**
     * What the port connects to. An HTTP port names its url and whatever
     * timeouts were declared; a database port names its sql source, and its
     * datasource when one was chosen.
     *
     * These two are written out rather than declared through AnnoCode, as the
     * endpoint below is: 2.x separates their attributes inconsistently - a
     * plain ", " after the first, then " ," before each of the rest - and a
     * builder has one separator. Reproducing that irregularity is the point
     * of the compatibility mode, so the text stays literal here.
     *
     * The url may hold a Spring placeholder, which the runtime resolves:
     * Kotlin reads "${...}" in a string as a template of its own, so there
     * the $ is escaped to reach the runtime as written: a $ before "{", "_",
     * an ASCII letter or a backtick-quoted name, and not one right after a
     * backslash, which the model escaped itself. ASCII only: before another
     * letter Kotlin may read no template, and escaping there would change a
     * url that compiles, so that $ is left as 3.0 wrote it. Java's is as it
     * was.
     *
     * The runtime registers an HTTP port by this annotation, so the 3.0 code
     * writes it for a port without a url as well - its address is {id}.url
     * in the configuration - with an empty url beside whatever else the model
     * gave. 2.x writes none for such a port, and the 2.x-compatible output
     * with it.
     */
    private String serviceAnnotation(PortSpec p) {
        if ("dbms".equalsIgnoreCase(p.protocol())) {
            if (p.datasource() != null) {
                return String.format("@DbmsService(id=%s ,datasource=%s ,sqlSource=%s)",
                        RuleText.quote(p.id()), RuleText.quote(p.datasource()), RuleText.quote(p.sqlSource()));
            }
            return String.format("@DbmsService(id=%s ,sqlSource=%s)",
                    RuleText.quote(p.id()), RuleText.quote(p.sqlSource()));
        }

        if (!"http".equalsIgnoreCase(p.protocol())) return "";
        if (p.url() == null && ctx(p).compatible()) return "";

        String written = p.url() == null ? "" : p.url();
        String url = ctx(p).syntax() == Syntax.KOTLIN
                ? written.replaceAll("(?<!\\\\)\\$(?=[{_A-Za-z]|`[^`]+`)", "\\\\\\$")
                : written;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(
                "@ExternalService(protocol=\"http\", id=%s ,url=%s", RuleText.quote(p.id()), RuleText.quote(url)));
        if (p.authKey() != null && !p.authKey().isEmpty()) {
            sb.append(String.format(", authKey=%s", RuleText.quote(p.authKey())));
        }
        for (Map.Entry<String, Integer> t : p.timeouts().entrySet()) {
            sb.append(String.format(", %s=%s", t.getKey(), t.getValue()));
        }
        sb.append(")");
        return sb.toString();
    }

    /**
     * What goes out of the rows the bodies of the port refer to. The runtime reads it where it writes a body, so nothing
     * else that writes the entity's class changes.
     */
    private static String sentReferences(SourceCode c, PortSpec p) {
        boolean kotlin = c.syntax() == Syntax.KOTLIN;
        StringBuilder sb = new StringBuilder();
        for (PortSpec.Reference r : p.references()) {
            List<String> elsewhere = RuleText.modelTypeImports(r.holder, ownPackages(p));
            sb.append(String.format(
                    "\n@SentReference(of = %s%s, field = %s, key = %s, sends = %s)",
                    elsewhere.isEmpty() ? r.holder : elsewhere.get(0),
                    kotlin ? "::class" : ".class",
                    RuleText.quote(r.field),
                    names(r.key, kotlin),
                    names(r.sends, kotlin)));
        }
        return sb.toString();
    }

    private static String names(List<String> names, boolean kotlin) {
        StringBuilder sb = new StringBuilder(kotlin ? "[" : "{");
        for (String name : names) sb.append(sb.length() > 1 ? ", " : "").append(RuleText.quote(name));
        return sb.append(kotlin ? "]" : "}").toString();
    }

    private static List<String> ownPackages(PortSpec p) {
        List<String> own = new ArrayList<String>();
        for (String layer : new String[] {"entity", "dto", "enumeration"}) {
            if (p.pkg(layer) != null) own.add(p.pkg(layer));
        }
        return own;
    }

    /** Each operation: its comment, its endpoint if it has one, its signature. */
    private void operations(SourceCode c, PortSpec p) {
        for (PortSpec.Operation op : p.operations()) {
            c.varLine("methodList", "/*")
             .varLine("methodList", " * %s", op.description())
             .varLine("methodList", "*/");

            if (op.url() != null) {
                c.varLine("methodList", AnnoCode.of("io.elasticore.runtime.port.HttpEndpoint")
                        .compact()
                        .val("url", op.url())
                        .val("method", op.httpMethod())
                        .val("contentType", op.contentType(), DEFAULT_CONTENT_TYPE)
                        .val("paramNames", paramNames(op))
                        .render());
            }

            c.varLine(
                            "methodList",
                            "%s",
                            c.syntax()
                                    .statement(
                                            // The runtime hands back the response body as it
                                            // came, and an empty response has none - so what a
                                            // port returns is a value that may be absent.
                                            c.syntax()
                                                    .methodSignature(
                                                            "",
                                                            c.syntax().nullableType(op.returnType()),
                                                            op.name(),
                                                            signature(c, op))))
                    .varLine("methodList", "");
        }
    }

    /** The parameter names the runtime binds the call's arguments by. */
    private static String paramNames(PortSpec.Operation op) {
        StringBuilder sb = new StringBuilder();
        for (String[] param : op.params()) {
            if (sb.length() > 0) sb.append(",");
            sb.append(param[1]);
        }
        return sb.toString();
    }

    private static String signature(SourceCode c, PortSpec.Operation op) {
        StringBuilder sb = new StringBuilder();
        for (String[] param : op.params()) {
            if (sb.length() > 0) sb.append(", ");
            String declared = param[0];
            String type = PortSpec.Operation.typeOf(param);
            if (c.syntax() == Syntax.KOTLIN && !c.compatible() && declared.endsWith(" " + type)) {
                // A Kotlin parameter has its annotation before the name, where Java's stands before the type.
                sb.append(declared, 0, declared.length() - type.length());
                declared = type;
            }
            sb.append(c.syntax().parameter(declared, param[1]));
        }
        return sb.toString();
    }

}
