package io.elasticore.base.model.pub.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only view of a transaction port - an interface whose implementation
 * ElastiCORE supplies at runtime, reaching either an HTTP service or a
 * database.
 */
public final class PortSpec {

    /** One operation of the port. */
    public static final class Operation {
        private final String name;
        private final String returnType;
        private final List<String[]> params = new ArrayList<String[]>();

        private String description;
        private String url;
        private String httpMethod;
        private String contentType;

        Operation(String name, String returnType) {
            this.name = name;
            this.returnType = returnType;
        }

        /** Declares a parameter as its type followed by its name. */
        public Operation param(String typeName, String name) {
            params.add(new String[]{typeName, name, typeName});
            return this;
        }

        /**
         * A parameter whose declaration carries more than its type - a
         * multipart part's @MultipartContentType - with the type alone.
         */
        public Operation param(String declaration, String name, String typeName) {
            params.add(new String[]{declaration, name, typeName});
            return this;
        }

        /** The parameter's type without anything its declaration adds. */
        public static String typeOf(String[] param) {
            return param.length > 2 ? param[2] : param[0];
        }

        /**
         * Whether the port runtime sends the parameter as a value of its own -
         * a path variable or one query parameter - rather than as an object:
         * a primitive, a String, a number, a boolean or a char, or an array
         * of them (HttpServiceProxyFactory.isPrimitiveOrWrapper).
         */
        public static boolean isSimple(String[] param) {
            String t = typeOf(param).trim();
            if (t.endsWith("[]")) t = t.substring(0, t.length() - 2).trim();
            return SIMPLE.contains(t);
        }

        private static final java.util.Set<String> SIMPLE = new java.util.HashSet<String>(java.util.Arrays.asList(
                "String", "java.lang.String", "int", "long", "short", "byte", "double", "float", "boolean", "char",
                "Integer", "Long", "Short", "Byte", "Double", "Float", "Boolean", "Character",
                "BigDecimal", "java.math.BigDecimal", "BigInteger", "java.math.BigInteger",
                "java.lang.Integer", "java.lang.Long", "java.lang.Double", "java.lang.Boolean"));

        /** The HTTP endpoint this operation reaches, if any. */
        public Operation endpoint(String url, String httpMethod, String contentType) {
            this.url = url;
            this.httpMethod = httpMethod;
            this.contentType = contentType;
            return this;
        }

        public Operation description(String description) {
            this.description = description;
            return this;
        }

        /** The SQL of a database port's operation as the DSL writes it, or null. */
        private String sql;

        /** The SQL a database port's operation runs, as the DSL writes it - :name binds, /* if:name *&#47; lines. */
        public Operation sql(String sql) {
            this.sql = sql;
            return this;
        }

        public String sql() {
            return sql;
        }

        public String name() { return name; }
        public String returnType() { return returnType; }
        public List<String[]> params() { return params; }
        public String url() { return url; }
        public String httpMethod() { return httpMethod; }
        public String contentType() { return contentType; }

        /** Falls back to the operation's own name, as 2.x does. */
        public String description() {
            return (description == null || description.isEmpty()) ? name : description;
        }
    }

    private final String name;
    private final String domainId;

    private final List<Operation> operations = new ArrayList<Operation>();
    private final Map<String, String> packages = new LinkedHashMap<String, String>();

    /** "http" or "dbms"; a proto port is a different artifact. */
    private String protocol;

    private String url;
    private String authKey;
    private final Map<String, Integer> timeouts = new LinkedHashMap<String, Integer>();

    private String datasource;
    private String sqlSource;
    private String description;

    private SourceCode code;

    /**
     * Whether this HTTP port is written as a Spring HTTP service client
     * (@HttpExchange, Spring Boot 4) instead of for the ElastiCORE port
     * runtime - env.yml "httpPort: spring".
     */
    private boolean springHttp;

    public PortSpec springHttp(boolean springHttp) {
        this.springHttp = springHttp;
        return this;
    }

    public boolean springHttp() {
        return springHttp;
    }

    private String domainClassName;

    /** The domain's class-name prefix - Erp for erp - which names its configuration class. */
    public PortSpec domainClassName(String domainClassName) {
        this.domainClassName = domainClassName;
        return this;
    }

    public String domainClassName() {
        return domainClassName == null ? domainId : domainClassName;
    }

    /** The domain's env.yml mode - mybatis writes a database port as a MyBatis mapper and adapter. */
    private String mode;

    public PortSpec mode(String mode) {
        this.mode = mode;
        return this;
    }

    public String mode() {
        return mode;
    }

    /** The enumerations a statement of the port may bind: simple name -> class. */
    private final Map<String, String> enumerations = new java.util.LinkedHashMap<String, String>();

    public PortSpec enumeration(String typeName, String className) {
        enumerations.put(typeName, className);
        return this;
    }

    /** The class of an enumeration, by its simple name; null for another type. */
    public String enumeration(String typeName) {
        return typeName == null ? null : enumerations.get(simple(typeName));
    }

    /** The classes the port runtime writes as one text, besides the enumerations (HttpServiceProxyFactory). */
    private static final java.util.Set<String> TEXTS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "java.time.LocalDate",
            "java.time.LocalDateTime",
            "java.time.LocalTime",
            "java.time.Instant",
            "java.time.OffsetDateTime",
            "java.time.OffsetTime",
            "java.time.ZonedDateTime",
            "java.time.Year",
            "java.time.YearMonth",
            "java.time.Duration",
            "java.time.Period",
            "java.time.DayOfWeek",
            "java.time.Month",
            "java.util.Date",
            "java.sql.Date",
            "java.sql.Timestamp",
            "java.util.UUID",
            "UUID"));

    /**
     * Whether the port runtime sends the parameter as its JSON text - a path variable, a query parameter, or the body
     * where it is all a method sends: a date or time, an enumeration of the model or a UUID.
     */
    public boolean isText(String[] param) {
        String t = Operation.typeOf(param).trim();
        if (t.endsWith("[]") || t.indexOf('<') >= 0) return false;
        return TEXTS.contains(t) || enumeration(t) != null;
    }

    /** The types of what an object a method takes holds, for the ones a statement binds in a way of their own. */
    private final Map<String, String> properties = new java.util.LinkedHashMap<String, String>();

    public PortSpec property(String owner, String name, String typeName) {
        properties.put(owner + "." + name, typeName);
        return this;
    }

    public String property(String owner, String name) {
        return owner == null ? null : properties.get(simple(owner) + "." + name);
    }

    /** The names of the fields of the model's types a method takes, by the type. */
    private final Map<String, java.util.Set<String>> fields =
            new java.util.LinkedHashMap<String, java.util.Set<String>>();

    public PortSpec field(String owner, String name) {
        fields.computeIfAbsent(simple(owner), k -> new java.util.LinkedHashSet<String>())
                .add(name);
        return this;
    }

    /** The names of the fields of a type of the model a method takes; null for another type. */
    public java.util.Set<String> fields(String owner) {
        return owner == null ? null : fields.get(simple(owner));
    }

    private static String simple(String typeName) {
        String t = typeName.trim();
        return t.substring(t.lastIndexOf('.') + 1);
    }

    public PortSpec(String name, String domainId) {
        this.name = name;
        this.domainId = domainId;
    }

    public String getName() {
        return name;
    }

    /** The id the runtime resolves the port by: domain and port name. */
    public String id() {
        return String.format("%s.%s", domainId, name);
    }

    public PortSpec protocol(String protocol) {
        this.protocol = protocol;
        return this;
    }

    public String protocol() {
        return protocol;
    }

    public PortSpec url(String url) {
        this.url = url;
        return this;
    }

    public String url() {
        return url;
    }

    public PortSpec authKey(String authKey) {
        this.authKey = authKey;
        return this;
    }

    public String authKey() {
        return authKey;
    }

    /**
     * A timeout in milliseconds, by the attribute the annotation names it
     * with: connectTimeout, readTimeout, writeTimeout, responseTimeout.
     */
    public PortSpec timeout(String attribute, Integer milliseconds) {
        if (milliseconds != null && milliseconds >= 0) timeouts.put(attribute, milliseconds);
        return this;
    }

    public Map<String, Integer> timeouts() {
        return timeouts;
    }

    public PortSpec datasource(String datasource) {
        this.datasource = datasource;
        return this;
    }

    public String datasource() {
        return datasource;
    }

    public PortSpec sqlSource(String sqlSource) {
        this.sqlSource = sqlSource;
        return this;
    }

    public String sqlSource() {
        return sqlSource;
    }

    public PortSpec description(String description) {
        this.description = description;
        return this;
    }

    public String description() {
        return description;
    }

    public Operation operation(String name, String returnType) {
        Operation op = new Operation(name, returnType);
        operations.add(op);
        return op;
    }

    public List<Operation> operations() {
        return operations;
    }

    /** A relation in what the port sends: the class that has it, its field, and what goes out of the row it refers to. */
    public static final class Reference {
        public final String holder;
        public final String field;
        public final List<String> key;
        public final List<String> sends;

        /** Whether a value object has it, whose class says the same for every JSON. */
        public final boolean inValue;

        Reference(String holder, String field, List<String> key, List<String> sends, boolean inValue) {
            this.holder = holder;
            this.field = field;
            this.key = key;
            this.sends = sends;
            this.inValue = inValue;
        }
    }

    private final List<Reference> references = new ArrayList<Reference>();

    public PortSpec reference(String holder, String field, List<String> key, List<String> sends, boolean inValue) {
        references.add(new Reference(holder, field, key, sends, inValue));
        return this;
    }

    public List<Reference> references() {
        return references;
    }

    public PortSpec pkg(String artifact, String packageName) {
        packages.put(artifact, packageName);
        return this;
    }

    public String pkg(String artifact) {
        return packages.get(artifact);
    }

    void attach(SourceCode code) {
        this.code = code;
    }

    SourceCode code() {
        return code;
    }
}
