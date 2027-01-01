package io.elasticore.base.model.loader;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.RemovedDeclaration;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.loader.module.AnnotationWords;
import io.elasticore.base.model.loader.module.EntityModelLoader;
import io.elasticore.base.util.ConsoleLog;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The names a blueprint writes in front of a colon - the sections of a model file, the keys of a declaration, the
 * settings of env.yml - and the warning for one nothing reads: "entitys:", "field:" for "fields:" and "maxPagesize:"
 * were dropped without a word, with all that stood under them.
 *
 * A name of the developer's own - an entity, a field, a command, an annotation of env.yml - is not looked at, nor a
 * top-level key that starts with "x-" or a dot, where YAML files keep what their anchors name.
 */
public final class DslKeys {

    /** What stands for any name of the developer's own. */
    private static final String ANY = "*";

    /** The keys a declaration of each section may have. */
    private static final Map<String, List<String>> DECLARATION = new LinkedHashMap<String, List<String>>();

    /** The keys a method may have, of a port and of a repository. */
    private static final Map<String, List<String>> METHOD = new LinkedHashMap<String, List<String>>();

    static {
        DECLARATION.put(
                ConstantParam.KEYNAME_ENTITY,
                keys(
                        "meta desc info fields methods staticValues",
                        EntityModelLoader.PROPERTY_COMMANDS,
                        EntityModelLoader.PROPERTY_STATES));
        DECLARATION.put(ConstantParam.KEYNAME_DTO, keys("meta desc info fields methods"));
        DECLARATION.put(ConstantParam.KEYNAME_ENUMERATION, keys("meta desc info fields enum"));
        DECLARATION.put(ConstantParam.KEYNAME_PORT, keys("meta desc info methods"));
        DECLARATION.put(ConstantParam.KEYNAME_REPOSITORY, keys("meta desc info methods"));
        // Of a method of a dbms port the runtime reads query, nativeQuery and ref, from this file.
        METHOD.put(
                ConstantParam.KEYNAME_PORT,
                keys("id name meta desc info params input return query nativeQuery pageable ref"));
        METHOD.put(ConstantParam.KEYNAME_REPOSITORY, keys("id name params input return query nativeQuery pageable"));
    }

    /** The sections of a model file: those with declarations, and those of the domain. */
    private static final List<String> SECTIONS = sections();

    /**
     * The settings of env.yml, each by its path below elasticore:. A path that ends in ".*" is one below which the
     * names are the developer's own.
     */
    private static final List<String> SETTINGS = Collections.unmodifiableList(Arrays.asList(
            "enable",
            "config.domainName",
            "config.framework",
            "config.mode",
            "config.j2ee",
            "config.springBoot",
            "config.apiPath",
            "config.adminRole",
            "config.annotations.*",
            "config.archTest",
            "config.context.uses",
            "config.context.publishes",
            "config.ddl.databases",
            "config.ddl.migration",
            "config.ddl.separate",
            "config.ddl.comments",
            "config.defaultGeneration.api",
            "config.defaultGeneration.service",
            "config.enumInputByName",
            "config.fieldRegx",
            "config.graphql.enable",
            "config.graphql.path",
            "config.graphql.mutations",
            "config.httpPort",
            "config.interface.pageable",
            "config.interface.sortable",
            "config.jpa.useQueryMethod",
            "config.jsonview",
            "config.labelLanguage",
            "config.mapping",
            "config.maxPageSize",
            "config.nestedRows",
            "config.outbox",
            // A map of the lists for each language says itself which key no run reads (RulesConfig.unreadRulesKeys).
            "config.publisher.rules.*",
            "config.publisher.suppress",
            "config.referenceColumn",
            "config.resource",
            "config.schemaInfo",
            "config.srcdir",
            "config.supportAI",
            "config.table.autoJoin",
            "config.table.fullEmbeddedColumns",
            "config.table.prefix",
            "config.tableSchema",
            "config.template.*",
            "config.testCode",
            "namespace.base",
            "namespace.control",
            "namespace.domainRepository",
            "namespace.domainService",
            "namespace.dto",
            "namespace.entity",
            "namespace.enumeration",
            "namespace.event",
            "namespace.inboundPort",
            "namespace.mapper",
            "namespace.persistence",
            "namespace.port",
            "namespace.processManager",
            "namespace.proto",
            "namespace.queryPort",
            "namespace.repository",
            "namespace.service"));

    /** The settings that take one of a few words, the default first: another word was read as the default, unsaid. */
    private static final Map<String, List<String>> VALUES = new LinkedHashMap<String, List<String>>();

    static {
        VALUES.put("enable", keys("true false"));
        VALUES.put("config.nestedRows", keys("readers public"));
        VALUES.put("config.jsonview", keys("false true auto"));
        VALUES.put("config.outbox", keys("false true"));
        VALUES.put("config.archTest", keys("false true"));
        VALUES.put("config.mapping", keys("annotations xml"));
        VALUES.put("config.referenceColumn", keys("default short field"));
        VALUES.put("config.httpPort", keys("default spring"));
        VALUES.put("config.ddl.separate", keys("false true"));
        VALUES.put("config.ddl.comments", keys("false true"));
        VALUES.put("config.graphql.enable", keys("false true yes on"));
        VALUES.put("config.graphql.mutations", keys("false true yes on"));
    }

    private DslKeys() {}

    private static List<String> keys(String names, String... more) {
        List<String> out = new ArrayList<String>(Arrays.asList(names.split(" ")));
        out.addAll(Arrays.asList(more));
        return Collections.unmodifiableList(out);
    }

    private static List<String> sections() {
        List<String> out = new ArrayList<String>(DECLARATION.keySet());
        out.add(ConstantParam.KEYNAME_METRICS);
        out.add(RemovedDeclaration.DOMAIN_SERVICE);
        out.add(RemovedDeclaration.PROCESS_MANAGER);
        return Collections.unmodifiableList(out);
    }

    /** The settings of env.yml, for the test that holds them against the sources. */
    static List<String> settings() {
        return SETTINGS;
    }

    /**
     * Says which settings of an env.yml nothing reads - in a run of the rule engine: the 2.x generator fails a build on
     * any DSL warning, and these built there - and none in a project that adds rule sets of its own, which may read any
     * (EntitySpec.config).
     *
     * @param domain  the domain, or null for the blueprint/env.yml every domain takes
     * @param content the file as read
     * @param config  the settings the domain has, those of blueprint/env.yml among them
     */
    @SuppressWarnings("unchecked")
    public static void checkEnv(String domain, File file, Map<?, ?> content, Object config) {
        if (Boolean.getBoolean("elasticore.rules.v2")) return;
        if (!BaseFieldType.ruleEngineTypes()) return;
        String section = content.get("env") == null ? "elasticore" : "env";
        if (!(content.get(section) instanceof Map) || !(config == null || config instanceof Map)) return;
        if (AnnotationWords.teamRules((Map<String, Object>) config)) return;
        for (String unread : ofEnv(domain, file, section, (Map<?, ?>) content.get(section))) {
            if (!ConsoleLog.storedLogs("DSL_WARN").contains(unread)) ConsoleLog.storeLog("DSL_WARN", unread);
        }
    }

    // ---- a model file -----------------------------------------------------------------

    /**
     * The warnings for the names of a model file nothing reads, each after its file and line.
     *
     * @param domain  the domain, as a warning names it
     * @param file    the file
     * @param content what YAML read of it
     */
    public static List<String> ofModel(String domain, File file, Map<?, ?> content) {
        if (Boolean.getBoolean("elasticore.rules.v2")) return new ArrayList<String>();
        List<String> out = new ArrayList<String>();
        for (Map.Entry<?, ?> section : content.entrySet()) {
            String name = String.valueOf(section.getKey()).trim();
            if (name.startsWith("x-") || name.startsWith(".")) continue;
            if (!SECTIONS.contains(name)) {
                out.add(said(
                        file,
                        String.format(
                                "[%s] %s: is no section of a model file%s; nothing under it is read",
                                domain, name, meant(name, SECTIONS)),
                        name));
                continue;
            }
            List<String> known = DECLARATION.get(name);
            if (known == null || !(section.getValue() instanceof Map)) continue;
            for (Map.Entry<?, ?> d : ((Map<?, ?>) section.getValue()).entrySet()) {
                if (!(d.getValue() instanceof Map)) continue;
                String declared = String.valueOf(d.getKey()).trim();
                Map<?, ?> body = (Map<?, ?>) d.getValue();
                unread(out, domain, file, body, known, "a declaration of " + name + ":", name, declared);
                methods(out, domain, file, body.get(ConstantParam.PROPERTY_METHODS), name, declared);
            }
        }
        return out;
    }

    /** The methods of a port, by name, or of a repository, an entity or a DTO, a list. */
    private static void methods(
            List<String> out, String domain, File file, Object methods, String section, String declared) {
        if (methods instanceof Map && ConstantParam.KEYNAME_PORT.equals(section)) {
            for (Map.Entry<?, ?> m : ((Map<?, ?>) methods).entrySet()) {
                method(out, domain, file, m.getValue(), section, declared, String.valueOf(m.getKey()));
            }
        } else if (methods instanceof List && !ConstantParam.KEYNAME_PORT.equals(section)) {
            int i = 0;
            for (Object m : (List<?>) methods) {
                method(out, domain, file, m, ConstantParam.KEYNAME_REPOSITORY, declared, String.valueOf(i++), section);
            }
        }
    }

    private static void method(
            List<String> out,
            String domain,
            File file,
            Object body,
            String kind,
            String declared,
            String key,
            String... section) {
        if (!(body instanceof Map)) return;
        String in = section.length > 0 ? section[0] : kind;
        unread(
                out,
                domain,
                file,
                (Map<?, ?>) body,
                METHOD.get(kind),
                "a method",
                in,
                declared,
                ConstantParam.PROPERTY_METHODS,
                key);
    }

    /** Each key of a map that is none of the known ones; the path leads to the map, the declaration its second name. */
    private static void unread(
            List<String> out, String domain, File file, Map<?, ?> body, List<String> known, String of, String... path) {
        for (Object key : body.keySet()) {
            String name = String.valueOf(key).trim();
            if (known.contains(name)) continue;
            // Methods by their names, without a methods: list: the loader of the repository says it, once for all.
            if (path.length == 2
                    && ConstantParam.KEYNAME_REPOSITORY.equals(path[0])
                    && body.get(key) instanceof Map
                    && !body.containsKey(ConstantParam.PROPERTY_METHODS)) continue;
            String[] at = Arrays.copyOf(path, path.length + 1);
            at[path.length] = name;
            String where = path[1];
            if (path.length > 3) {
                Object id = body.get("id");
                where += "." + (id == null ? path[3] : id);
            }
            out.add(said(
                    file,
                    String.format(
                            "[%s] %s: %s: is no key of %s%s; it is ignored",
                            domain, where, name, of, meant(name, known)),
                    at));
        }
    }

    // ---- env.yml ----------------------------------------------------------------------

    /**
     * The warnings for the settings of an env.yml nothing reads.
     *
     * @param domain  the domain, or null for the blueprint/env.yml every domain takes
     * @param file    the file
     * @param section the key the settings stand under, elasticore or env
     * @param env     the settings as written
     */
    public static List<String> ofEnv(String domain, File file, String section, Map<?, ?> env) {
        List<String> out = new ArrayList<String>();
        settings(out, domain, file, env, "", section);
        return out;
    }

    private static void settings(
            List<String> out, String domain, File file, Map<?, ?> env, String above, String... path) {
        for (Map.Entry<?, ?> e : env.entrySet()) {
            String name = String.valueOf(e.getKey()).trim();
            String setting = above + name;
            String[] at = Arrays.copyOf(path, path.length + 1);
            at[path.length] = name;
            List<String> here = below(above);
            List<String> values = VALUES.get(setting);
            if (values != null && e.getValue() != null) {
                String value = String.valueOf(e.getValue()).trim();
                if (!values.contains(value.toLowerCase(java.util.Locale.ROOT))) {
                    String close = closest(value, values);
                    out.add(said(
                            file,
                            String.format(
                                    "%s%s: %s is none of its values (%s)%s; %s is used",
                                    domain == null ? "" : "[" + domain + "] ",
                                    setting,
                                    value,
                                    String.join(", ", values),
                                    close == null ? "" : " - did you mean " + close + "?",
                                    values.get(0)),
                            at));
                }
            }
            if (here.contains(name)) {
                boolean own = below(setting + ".").contains(ANY);
                if (!own && e.getValue() instanceof Map) {
                    settings(out, domain, file, (Map<?, ?>) e.getValue(), setting + ".", at);
                }
                continue;
            }
            out.add(said(
                    file,
                    String.format(
                            "%s%s is no setting ElastiCORE reads%s; it is ignored",
                            domain == null ? "" : "[" + domain + "] ", setting, meant(name, here)),
                    at));
        }
    }

    /** The names that may stand below a path of settings: "" - "config." - "config.table.". */
    private static List<String> below(String above) {
        List<String> out = new ArrayList<String>();
        for (String setting : SETTINGS) {
            if (!setting.startsWith(above)) continue;
            String rest = setting.substring(above.length());
            String name = rest.indexOf('.') < 0 ? rest : rest.substring(0, rest.indexOf('.'));
            if (!out.contains(name)) out.add(name);
        }
        return out;
    }

    // ---- the sentence -----------------------------------------------------------------

    private static String said(File file, String text, String... path) {
        return DslLocations.place(file, path) + ": " + text;
    }

    private static String meant(String name, Collection<String> known) {
        String close = closest(name, known);
        return close == null ? "" : " - did you mean " + close + ":?";
    }

    /**
     * The one known name close to this one, or null: a letter or two apart, else the one that starts as it does
     * (enum - enumeration, entities - entity).
     */
    public static String closest(String name, Collection<String> known) {
        List<String> found = new ArrayList<String>();
        int best = name.length() <= 4 ? 2 : 3;
        for (String each : known) {
            int d = AnnotationWords.distance(name, each);
            if (d < best) {
                best = d;
                found.clear();
            }
            if (d == best && d < (name.length() <= 4 ? 2 : 3)) found.add(each);
        }
        if (found.isEmpty()) {
            int longest = 4;
            for (String each : known) {
                int same = 0;
                while (same < Math.min(name.length(), each.length()) && name.charAt(same) == each.charAt(same)) same++;
                if (same > longest) {
                    longest = same;
                    found.clear();
                }
                if (same == longest) found.add(each);
            }
        }
        return found.size() == 1 ? found.get(0) : null;
    }
}
