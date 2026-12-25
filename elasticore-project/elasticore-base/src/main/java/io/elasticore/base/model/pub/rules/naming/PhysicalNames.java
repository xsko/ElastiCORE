package io.elasticore.base.model.pub.rules.naming;

import io.elasticore.base.model.DataModelComponent;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.entity.TypeInfo;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnRename;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.Table;
import io.elasticore.base.model.repo.Method;
import io.elasticore.base.model.repo.Repository;
import io.elasticore.base.util.ConsoleLog;
import io.elasticore.base.util.StringUtils;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The physical names a naming dictionary gives the model (elasticore { naming }, issue 326): each table and
 * column takes the name its words abbreviate to, written into the model as the @table and @column a developer
 * would have written - so the entities, the mapper XML, the DDL, schema.yml, the diagrams and the semantic model
 * all read the same one. A name the DSL gives itself stays.
 *
 * <pre>
 * elasticore {
 *     naming {
 *         dictionary = 'meta/words.yml'
 *         table = '{area}_{words}'
 *         unknownWord = 'fail'          // warn | snake
 *         letterCase = 'upper'          // lower
 *     }
 * }
 * </pre>
 *
 * Once per run, after the model is loaded: {@link #apply} before the domain rules shape the references, {@link
 * #settle} after, when every column is there to be checked. For the 3.0 code over JPA and MyBatis: a MongoDB
 * document keeps the names of its properties.
 */
public final class PhysicalNames {

    public static final String DICTIONARY = "elasticore.naming.dictionary";
    public static final String TABLE = "elasticore.naming.table";
    public static final String UNKNOWN_WORD = "elasticore.naming.unknownWord";
    public static final String LETTER_CASE = "elasticore.naming.letterCase";

    private static final Pattern IDENTIFIER = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*");

    /** How a hierarchy is stored, and the column that tells its entities apart, in JPA's words on an entity. */
    private static final Pattern STRATEGY =
            Pattern.compile("\\bInheritance\\b.*?(SINGLE_TABLE|JOINED|TABLE_PER_CLASS)");

    private static final Pattern DISCRIMINATOR =
            Pattern.compile("\\bDiscriminatorColumn\\b.*?\\bname\\s*=\\s*\"([^\"]+)\"");

    private final NamingDictionary dictionary;

    /** The dictionary as the messages name it. */
    private final String file;

    private final String tablePattern;
    private final String unknownWord;
    private final boolean upper;

    private final IdentityHashMap<Entity, String> domains = new IdentityHashMap<Entity, String>();

    /** The domain a field is declared in: its type is looked up from there. */
    private final IdentityHashMap<Field, String> homes = new IdentityHashMap<Field, String>();

    /** Every entity of the models, once. */
    private final Set<Entity> every = Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());

    /** The fields whose column, and the entities whose table, the dictionary did not name. */
    private final Set<Object> given = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

    /** What a field's column would be without the dictionary; more than one where a setting decides it. */
    private final IdentityHashMap<Field, List<String>> before = new IdentityHashMap<Field, List<String>>();

    /** The prefix an @embedded relation had. */
    private final IdentityHashMap<Field, String> prefixes = new IdentityHashMap<Field, String>();

    /** What the tables ("mbr") and columns ("mbr.mbr_id") would be without the dictionary, by their name; lower case. */
    private final Map<String, Set<String>> beforeNames = new HashMap<String, Set<String>>();

    /** The table of each entity that has one. */
    private final IdentityHashMap<Entity, String> tableOf = new IdentityHashMap<Entity, String>();

    /** The names of {@link #beforeNames} the DSL gives itself, which are the same without the dictionary. */
    private final Set<String> explicitNames = new HashSet<String>();

    /** The tables the dictionary named, without their schema; lower case. */
    private final Set<String> namedTables = new HashSet<String>();

    private final Set<String> unknown = new TreeSet<String>();

    /** What was said, once each. */
    private final Set<String> said = new HashSet<String>();

    private PhysicalNames(NamingDictionary dictionary, String file, String table, String unknownWord, boolean upper) {
        this.dictionary = dictionary;
        this.file = file;
        this.tablePattern = table;
        this.unknownWord = unknownWord;
        this.upper = upper;
    }

    /**
     * What the build says in elasticore { naming }, or null when it says nothing. A setting that is not one, or
     * a dictionary that cannot be read, is an IllegalArgumentException that says why.
     */
    public static PhysicalNames configured() {
        String dictionary = System.getProperty(DICTIONARY, "").trim();
        String table = System.getProperty(TABLE, "").trim();
        String unknownWord = System.getProperty(UNKNOWN_WORD, "").trim();
        String letterCase = System.getProperty(LETTER_CASE, "").trim();
        if (dictionary.isEmpty()) {
            if (table.isEmpty() && unknownWord.isEmpty() && letterCase.isEmpty()) return null;
            throw new IllegalArgumentException("naming: no dictionary is named - dictionary = 'meta/words.yml'");
        }
        if (!Arrays.asList("", "fail", "warn", "snake").contains(unknownWord)) {
            throw new IllegalArgumentException("naming: unknownWord = '" + unknownWord + "' - fail, warn or snake");
        }
        if (!Arrays.asList("", "upper", "lower").contains(letterCase)) {
            throw new IllegalArgumentException("naming: letterCase = '" + letterCase + "' - upper or lower");
        }
        if (table.isEmpty()) table = "{words}";
        if (!table.matches("[\\p{L}\\p{N}_]*(\\{area}[\\p{L}\\p{N}_]*)?\\{words}[\\p{L}\\p{N}_]*")) {
            throw new IllegalArgumentException("naming: table = '" + table
                    + "' - {words}, with {area} before it where the names start with one ('{area}_{words}')");
        }
        File at = new File(dictionary);
        return new PhysicalNames(
                NamingDictionary.read(at),
                relative(at),
                table,
                unknownWord.isEmpty() ? "fail" : unknownWord,
                "upper".equals(letterCase));
    }

    /** The file as the build names it: from the project's folder, when it is in it. */
    private static String relative(File file) {
        String path = file.getAbsolutePath().replace('\\', '/');
        String root = new File(System.getProperty("elasticore.base.path", ""))
                        .getAbsolutePath()
                        .replace('\\', '/')
                + "/";
        return path.startsWith(root) ? path.substring(root.length()) : path;
    }

    /** The setting in one line, for the run's log. */
    public String describe() {
        return file + ", tables " + tablePattern + (upper ? ", in upper case" : "");
    }

    /** Whether the names are written in upper case. */
    public boolean upperCase() {
        return upper;
    }

    /** Whether the model has tables to name: a relational domain's. */
    public static boolean appliesTo(ECoreModel model) {
        RulesConfig.Persistence p = RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"));
        return p == RulesConfig.Persistence.JPA || p == RulesConfig.Persistence.MYBATIS;
    }

    // ---- the names --------------------------------------------------------------------

    /** Names every table and column of the models that the DSL does not name itself. */
    public void apply(List<ECoreModel> models) {
        List<ECoreModel> named = relational(models);
        for (ECoreModel model : models) {
            for (Entity e : entitiesOf(model)) domains.put(e, model.getInternalDomainName());
        }
        settleHomes(models);
        for (ECoreModel model : models) if (!named.contains(model)) sayDocuments(model, named.isEmpty());
        // A relation's column ends in its target's key: the values first, in every domain.
        for (ECoreModel m : named) for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) nameValue(e, f);
        for (ECoreModel m : named) for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) nameRelation(e, f);
        for (ECoreModel m : named) for (Entity e : entitiesOf(m)) nameTable(m, e);
        for (ECoreModel m : named) {
            // MyBatis reads no collection kept in a table of its own.
            if (RulesConfig.mybatis(m.getConfig("mode"))) continue;
            for (Entity e : entitiesOf(m)) {
                for (Field f : fieldsOf(e)) {
                    nameCollection(m, e, f);
                    nameCollectionsIn(m, e, f);
                }
            }
        }
        for (ECoreModel m : named) nameQueries(m);
        if (!unknown.isEmpty() && !"snake".equals(unknownWord)) {
            ConsoleLog.printWarn("[elcore3] naming: " + unknown.size() + " word(s) are not in " + file + ": "
                    + String.join(", ", unknown));
        }
    }

    private void settleHomes(List<ECoreModel> models) {
        every.clear();
        for (ECoreModel m : models) {
            for (Entity e : entitiesOf(m)) {
                every.add(e);
                for (Field f : fieldsOf(e)) homes.put(f, e.getIdentity().getDomainId());
            }
        }
    }

    /** The models with tables, each once: the shared context may offer one twice. */
    private static List<ECoreModel> relational(List<ECoreModel> models) {
        List<ECoreModel> out = new ArrayList<ECoreModel>();
        for (ECoreModel m : models) if (appliesTo(m) && !out.contains(m)) out.add(m);
        return out;
    }

    private static void sayDocuments(ECoreModel model, boolean alone) {
        String message = "[" + model.getInternalDomainName()
                + "] elasticore { naming } names tables and columns - the documents of a MongoDB domain keep the names of"
                + " the model";
        // Beside a relational domain the setting is at work, and this only says where it is not.
        if (alone) ConsoleLog.storeLog("DSL_WARN", message);
        else System.out.println("[elcore3] naming    : " + message);
    }

    private void nameValue(Entity e, Field f) {
        if (!isValue(f)) return;
        String explicit = explicit(f);
        boolean base = f.getTypeInfo().isBaseType();
        String today = base ? StringUtils.camelToSnake(f.getName()) : spring(f.getName());
        if (explicit != null) {
            // A history 3.1.0-rc5 or an earlier release wrote has an enumeration's column by the field's name, whatever
            // the
            // DSL gave it (NamedColumns): a dictionary turned on over it has to list that one.
            before.put(f, base ? Collections.singletonList(explicit) : Arrays.asList(explicit, today));
            keep(f, explicit);
            return;
        }
        before.put(f, Collections.singletonList(today));
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place(e, f), "@column");
        if (name == null) {
            keep(f, today);
            return;
        }
        String type = typeOf(f);
        NamingDictionary.ClassWord ends = dictionary.classWord(name);
        if (ends == null && dictionary.defaultFor(type) != null) {
            name.addAll(Arrays.asList(dictionary.defaultFor(type).split("_")));
        } else if (ends != null && !ends.types.isEmpty() && !ends.types.contains(type)) {
            say(place(e, f) + ": a name ending in '" + ends.word + "' (" + ends.abbreviation + ") is for "
                    + String.join(", ", ends.types) + " in " + file + ", and the field is " + type
                    + " - name or type it otherwise, or name its column with @column");
        }
        column(f, cased(String.join("_", name)));
    }

    private void nameRelation(Entity e, Field f) {
        Entity target =
                f.getTypeInfo() == null || unmapped(f) || f.getTypeInfo().isList() ? null : entityOf(f);
        if (target == null) return;
        if (embeddable(target)) {
            namePrefix(e, f);
            return;
        }
        if (!holdsKey(f)) return;
        if (explicit(f) != null) {
            keep(f, explicit(f));
            return;
        }
        Field key = keyOf(target);
        if (key == null) {
            sayKey(place(e, f), target);
            return;
        }
        // JPA's name, and those referenceColumn gives the reference (IdReferences).
        String snake = StringUtils.camelToSnake(f.getName());
        String identity = key.getName().startsWith(f.getName())
                ? key.getName()
                : f.getName()
                        + Character.toUpperCase(key.getName().charAt(0))
                        + key.getName().substring(1);
        before.put(
                f,
                Arrays.asList(
                        spring(f.getName()) + "_" + before.get(key).get(0),
                        snake + "_id",
                        StringUtils.camelToSnake(identity)));
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place(e, f), "@column");
        if (name == null) keep(f, spring(f.getName()) + "_" + columnOf(key));
        else column(f, cased(behind(name, columnOf(key))));
    }

    /** The prefix of an embedded value, ship in @embedded(ship), is a word like any other. */
    private void namePrefix(Entity e, Field f) {
        String prefix = prefixOf(f);
        if (prefix == null) return;
        prefixes.put(f, prefix);
        List<String> name =
                abbreviated(NamingDictionary.words(prefix), place(e, f) + ": @embedded(" + prefix + ")", null);
        String now = name == null ? prefix : String.join("_", name);
        if (name != null || upper) now = cased(now);
        f.getAnnotationMap().put("embedded", Annotation.create("embedded", now));
    }

    private void nameTable(ECoreModel model, Entity e) {
        if (!hasTable(e)) return;
        Map<String, Annotation> meta = e.getMetaInfo().getMetaAnnotationMap();
        String explicit = e.getMetaInfo().getMetaAnnotationValue("table", "immutable");
        if (explicit != null) {
            given.add(e);
            if (upper && meta.containsKey("table")) meta.put("table", Annotation.create("table", cased(explicit)));
            tableOf.put(e, model.getConfig("table.prefix", "") + e.getTableName());
            return;
        }
        String today = StringUtils.camelToSnake(nameOf(e));
        String name = tableName(model, e);
        if (name == null) given.add(e);
        else namedTables.add((model.getConfig("table.prefix", "") + name).toLowerCase(Locale.ROOT));
        meta.put("table", Annotation.create("table", cased(name == null ? today : name)));
        String prefix = model.getConfig("table.prefix", "");
        tableOf.put(e, prefix + e.getTableName());
        was(tableOf.get(e), null, prefix + today);
        was(tableOf.get(e), null, prefix + spring(nameOf(e)));
    }

    private String tableName(ECoreModel model, Entity e) {
        String domain = model.getInternalDomainName();
        String area = "";
        if (tablePattern.contains("{area}")) {
            area = dictionary.area(domain);
            if (area == null) {
                say("[" + domain + "] naming: " + file + " has no area for the domain - area: " + domain + ": ...");
                return null;
            }
        }
        List<String> name = abbreviated(wordsOf(e), "[" + domain + "] " + nameOf(e), "@table");
        if (name == null) return null;
        return tablePattern.replace("{area}", area).replace("{words}", String.join("_", name));
    }

    /**
     * The words of an entity's name - without its domain's in front, where the area code says the domain already:
     * PolicyQuote of the domain policy is PL_QUOT.
     */
    private List<String> wordsOf(Entity e) {
        List<String> words = NamingDictionary.words(nameOf(e));
        if (!tablePattern.contains("{area}")) return words;
        List<String> domain = NamingDictionary.words(domains.get(e));
        int n = domain.size();
        return words.size() > n && words.subList(0, n).equals(domain) ? words.subList(n, words.size()) : words;
    }

    /**
     * The table of a collection JPA keeps apart: the join table of a @ManyToMany or a @OneToMany without
     * mappedBy, a list of enumeration codes, one of value objects and one of plain values (@jpa:ElementCollection). It
     * is named after its owner's table and the field, its columns after the keys of the two entities, or the code; a
     * value object's have their names, and a plain value's is the field's (nameValue).
     */
    private void nameCollection(ECoreModel model, Entity e, Field f) {
        if (f.getTypeInfo() == null || !f.getTypeInfo().isList() || unmapped(f) || embeddable(e)) return;
        Entity target = entityOf(f);
        boolean codes = isEnumeration(f);
        boolean values = target != null && embeddable(target);
        boolean plain = target == null && !codes && isValue(f) && f.hasAnnotation("jpa:elementcollection");
        if (target == null && !codes && !plain) return;
        if (!holdsKey(f)) return;
        if (!hasTable(e)) {
            // The rows a value refers to are named in each place it is held (nameCollectionsIn).
            if (!refersToRows(f) || !aboveValuesAlone(e)) sayCollection(place(e, f), e);
            return;
        }
        Field key = keyOf(e);
        Field other = target == null || values ? null : keyOf(target);
        String place = place(e, f);
        if (key == null || (target != null && !values && other == null)) {
            sayKey(place, key == null ? e : target);
            return;
        }
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place, null);
        List<String> owner = abbreviated(wordsOf(e), place, null);
        List<String> held = target == null || values ? name : abbreviated(wordsOf(target), place, null);
        if (name == null || owner == null || held == null) {
            if (values || plain) {
                String entity = spring(nameOf(e));
                valuesWere(e, f, target, entity + "_" + spring(f.getName()), entity + "_" + columnOf(key));
            } else if (target != null) {
                collectionWas(
                        e,
                        f,
                        target,
                        tableOf.get(e) + "_" + spring(f.getName()),
                        collectionOwner(e, f, target) + "_" + columnOf(key),
                        spring(f.getName()) + "_" + columnOf(other));
            }
            return;
        }

        String ownerColumn = behind(owner, columnOf(key));
        String item;
        if (values) {
            item = "";
            // Said in full where a field of the value has that name: the two are in one table.
            for (ValuePart p :
                    ValuePart.of(target, type -> entity(target.getIdentity().getDomainId(), type))) {
                if (hasColumn(p.field) && part(f, p).name.equalsIgnoreCase(ownerColumn)) {
                    ownerColumn = String.join("_", owner) + "_" + columnOf(key);
                    break;
                }
            }
        } else if (plain) {
            item = columnOf(f);
            if (item.equalsIgnoreCase(ownerColumn)) ownerColumn = String.join("_", owner) + "_" + columnOf(key);
        } else if (target != null) {
            item = behind(held, columnOf(other));
            // Rows of the same kind: the field says which side this is.
            if (item.equalsIgnoreCase(ownerColumn)) item = String.join("_", name) + "_" + columnOf(other);
        } else {
            item = String.join("_", name);
            String code = dictionary.defaultFor("enum");
            if (dictionary.classWord(name) == null && code != null) item = item + "_" + code;
        }
        String table = model.getConfig("table.prefix", "") + e.getTableName() + "_" + String.join("_", name);
        Properties p = new Properties();
        p.setProperty("name", cased(table));
        p.setProperty("owner", cased(ownerColumn));
        p.setProperty("target", cased(item));
        f.getAnnotationMap().put(Field.PHYSICAL_TABLE, Annotation.create(Field.PHYSICAL_TABLE, null, p));
        namedTables.add(table.toLowerCase(Locale.ROOT));
        if (values || plain) valuesWere(e, f, target, table, ownerColumn);
        else collectionWas(e, f, target, table, ownerColumn, item);
    }

    /** An @abstract class has no name to give: its collection is a table for each entity that extends it. */
    private void sayCollection(String place, Entity e) {
        String message = place + ": the table of a collection of "
                + (frame(e) ? "an @abstract class" : "a @rollup entity")
                + " keeps the names JPA gives it and its columns, not the dictionary's - declare the collection on"
                + (!frame(e)
                        ? " the parent"
                        : aboveValuesAlone(e) ? " the entity that holds the value" : " the entities that extend it")
                + " where they matter";
        if (said.add(message)) ConsoleLog.storeLog("DSL_WARN", message);
    }

    /** Whether value objects take over what an @abstract class declares, and no entity does. */
    private boolean aboveValuesAlone(Entity frame) {
        boolean values = false;
        for (Entity e : every) {
            if (e == null || frame(e)) continue;
            boolean below = false;
            Entity at = parentOf(e);
            for (int i = 0; at != null && !below && i < 50; i++) {
                below = nameOf(at).equals(nameOf(frame));
                at = parentOf(at);
            }
            if (below && !embeddable(e)) return false;
            values |= below;
        }
        return values;
    }

    /**
     * The join tables of the lists of references in the value a field holds. The value object names none: it would be one
     * for every place the value is in. So the field does, by the path of the list: the entity's table and the list, and
     * where the entity has another list of the name, the prefix of the value between them, as its columns have it.
     */
    private void nameCollectionsIn(ECoreModel model, Entity e, Field f) {
        if (f.getTypeInfo() == null || f.getTypeInfo().isList() || unmapped(f) || embeddable(e)) return;
        Entity value = entityOf(f);
        if (value == null || !embeddable(value)) return;
        Properties named = new Properties();
        String home = value.getIdentity().getDomainId();
        for (ValuePart part : ValuePart.of(value, name -> entity(home, name))) {
            Field list = part.field;
            if (!refersToRows(list)) continue;
            String place = place(e, f) + "." + part.path;
            if (!hasTable(e)) {
                sayCollection(place, e);
                continue;
            }
            Entity target = entityOf(list);
            Field key = keyOf(e);
            Field other = keyOf(target);
            if (key == null || other == null) {
                sayKey(place, key == null ? e : target);
                continue;
            }
            List<String> name = abbreviated(NamingDictionary.words(list.getName()), place, null);
            List<String> owner = abbreviated(wordsOf(e), place, null);
            List<String> held = abbreviated(wordsOf(target), place, null);
            if (name == null || owner == null || held == null) continue;
            String between = between(e, f, part, place);
            if (between == null) continue;
            String ownerColumn = behind(owner, columnOf(key));
            String item = behind(held, columnOf(other));
            if (item.equalsIgnoreCase(ownerColumn)) item = String.join("_", name) + "_" + columnOf(other);
            String table =
                    model.getConfig("table.prefix", "") + e.getTableName() + "_" + between + String.join("_", name);
            named.setProperty(part.path + ".name", cased(table));
            named.setProperty(part.path + ".owner", cased(ownerColumn));
            named.setProperty(part.path + ".target", cased(item));
            namedTables.add(table.toLowerCase(Locale.ROOT));
            String field = spring(list.getName());
            for (String of : wasOr(tableOf.get(e))) {
                was(table, null, of + "_" + (between.isEmpty() ? "" : prefixesWere(f, part)) + field);
            }
            for (String of : before.get(key)) was(table, ownerColumn, collectionOwner(e, list, target) + "_" + of);
            for (String of : before.get(other)) was(table, item, field + "_" + of);
        }
        if (!named.isEmpty())
            f.getAnnotationMap().put(Field.PHYSICAL_TABLE, Annotation.create(Field.PHYSICAL_TABLE, null, named));
    }

    /** Whether the field is a list of references with a join table of its own. */
    private boolean refersToRows(Field f) {
        if (f.getTypeInfo() == null || !f.getTypeInfo().isList() || unmapped(f) || !holdsKey(f)) return false;
        Entity target = entityOf(f);
        return target != null && !embeddable(target);
    }

    /**
     * What stands before the list's name where the entity has another by the name: the value's prefix. Beside a list of
     * the entity's own, a value without a prefix is told apart by the field that holds it; null where the dictionary
     * has no word for that one, which is said.
     */
    private String between(Entity e, Field f, ValuePart part, String place) {
        int lists = 0;
        boolean own = false;
        ListMap<String, Field> row = e.getAllFieldListMap();
        for (Field x : row.values()) {
            if (refersToRows(x)) {
                own |= x.getName().equalsIgnoreCase(part.field.getName());
                continue;
            }
            Entity value = x.getTypeInfo() == null || x.getTypeInfo().isList() || unmapped(x) ? null : entityOf(x);
            if (value == null || !embeddable(value)) continue;
            String home = value.getIdentity().getDomainId();
            for (ValuePart p : ValuePart.of(value, name -> entity(home, name))) {
                if (refersToRows(p.field) && p.field.getName().equalsIgnoreCase(part.field.getName())) lists++;
            }
        }
        if (lists < 2 && !own) return "";
        String now = part.prefixed(prefixOf(f));
        if (now != null)
            return now.substring(
                    0, now.length() - part.field.getEmbeddedColumn().length());
        if (!own) return "";
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place, null);
        return name == null ? null : String.join("_", name) + "_";
    }

    private String prefixesWere(Field f, ValuePart part) {
        StringBuilder was = new StringBuilder();
        if (prefixes.get(f) != null) was.append(prefixes.get(f)).append('_');
        for (Field inside : part.through) {
            if (prefixes.get(inside) != null) was.append(prefixes.get(inside)).append('_');
        }
        return was.toString();
    }

    /** What the table of a list of values and its columns would be: JPA names it after the entity, not its table. */
    private void valuesWere(Entity e, Field f, Entity value, String table, String owner) {
        String entity = spring(nameOf(e));
        was(table, null, entity + "_" + spring(f.getName()));
        for (String of : before.get(keyOf(e))) was(table, owner, entity + "_" + of);
        if (value == null) {
            for (String of : before.get(f)) was(table, columnOf(f), of);
            return;
        }
        String home = value.getIdentity().getDomainId();
        for (ValuePart p : ValuePart.of(value, name -> entity(home, name))) {
            if (!hasColumn(p.field)) continue;
            Mapped m = part(f, p);
            for (String b : m.before) was(table, m.name, b);
        }
    }

    /**
     * What the table of a collection and its columns would be: the names of a list of codes are the generator's
     * (JpaEntityBaseRules), those of a join table JPA's.
     */
    private void collectionWas(Entity e, Field f, Entity target, String table, String owner, String item) {
        String field = spring(f.getName());
        if (target == null) {
            was(table, null, spring(nameOf(e)) + "_" + field);
            was(table, owner, "map_seq");
            was(table, item, "code");
            return;
        }
        for (String of : wasOr(tableOf.get(e))) was(table, null, of + "_" + field);
        for (String of : before.get(keyOf(e))) was(table, owner, collectionOwner(e, f, target) + "_" + of);
        for (String of : before.get(keyOf(target))) was(table, item, field + "_" + of);
    }

    /** What JPA calls the owner's key after in a join table: the other side's list where there is one, else the entity. */
    private static String collectionOwner(Entity e, Field f, Entity target) {
        for (Field x : fieldsOf(target)) {
            for (String relation : new String[] {"manytomany", "manytoone"}) {
                Annotation a = x.getAnnotation(relation);
                if (a != null
                        && a.getProperties() != null
                        && f.getName().equals(a.getProperties().getProperty("mappedBy"))
                        && nameOf(e).equals(x.getTypeInfo().getCoreItemType())) return spring(x.getName());
            }
        }
        return spring(nameOf(e));
    }

    /** A native query that lists no params takes them from the entity of its table, which it says by the new name. */
    private static void nameQueries(ECoreModel model) {
        List<Method> methods = new ArrayList<Method>();
        if (model.getRepositoryModels() != null) {
            for (Repository r : model.getRepositoryModels().getOrgItems().getItemList())
                methods.addAll(r.getOrgItems().getItemList());
        }
        if (model.getPortModels() != null) {
            for (Port p : model.getPortModels().getOrgItems().getItemList())
                methods.addAll(p.getOrgItems().getItemList());
        }
        for (Method m : methods) {
            if (m.getQueryInfo() != null) m.getQueryInfo().tablesNamed(model.getEntityModels());
        }
    }

    /** The words abbreviated, or null with the ones missing said. {@code by}: how the DSL gives the name instead. */
    private List<String> abbreviated(List<String> words, String place, String by) {
        List<String> missing = new ArrayList<String>();
        List<String> name = dictionary.abbreviate(words, missing);
        if (missing.isEmpty()) return name;
        unknown.addAll(missing);
        if (!"snake".equals(unknownWord)) {
            boolean one = missing.size() == 1;
            String then = "fail".equals(unknownWord)
                    ? " - add " + (one ? "it" : "them") + " under words:"
                            + (by == null ? "" : ", or give the name with " + by)
                    : " - the name stays as it is without the dictionary";
            say(place + ": '" + String.join("', '", missing) + "' " + (one ? "is" : "are") + " not in " + file + then);
        }
        return null;
    }

    /** What stops the build, or with unknownWord = 'warn' and 'snake' is only said. */
    private void say(String message) {
        if ("fail".equals(unknownWord)) ModelCheck.fail(message);
        else if (said.add(message)) ConsoleLog.storeLog("DSL_WARN", message);
    }

    private void sayKey(String place, Entity target) {
        String message = place + ": " + nameOf(target) + " has no single key that is a value, so the columns of the"
                + " relation keep the names JPA gives them - the field's and each key column's";
        if (said.add(message)) ConsoleLog.storeLog("DSL_WARN", message);
    }

    /** A column the dictionary does not name: as the DSL gives it, or as it would be without the dictionary. */
    private void keep(Field f, String name) {
        given.add(f);
        column(f, upper ? cased(name) : name);
    }

    /** Writes the column into the model, as @column says it. */
    private void column(Field f, String name) {
        Map<String, Annotation> map = f.getAnnotationMap();
        map.put("column", Annotation.create("column", name));
        String physical = isValue(f) ? Field.PHYSICAL_COLUMN : Field.PHYSICAL_KEY;
        map.put(physical, Annotation.create(physical, name));
    }

    // ---- after the references are shaped ----------------------------------------------

    /** A column of an entity's table: the field, as the model names it, and what the column was. */
    private static final class Mapped {
        final String path;
        final Field field;
        final String name;
        final List<String> before;

        Mapped(String path, Field field, String name, List<String> before) {
            this.path = path;
            this.field = field;
            this.name = name;
            this.before = before == null ? Collections.<String>emptyList() : before;
        }
    }

    /**
     * Once the model has every column it will have - the identities of references, the blind indexes: two names
     * that became one and names a database does not take are refused, and the columns of an @Index become the ones
     * the table has now.
     */
    public void settle(List<ECoreModel> models) {
        settleHomes(models);
        Map<String, String> tables = new HashMap<String, String>();
        for (ECoreModel model : relational(models)) {
            String at = "[" + model.getInternalDomainName() + "] ";
            for (Entity e : entitiesOf(model)) for (Field f : fieldsOf(e)) derived(e, f);
            for (Entity e : entitiesOf(model)) {
                if (embeddable(e) || frame(e)) continue;
                List<Mapped> columns = columnsOf(e);
                columnsWere(e, columns);
                Map<String, Mapped> byName = new HashMap<String, Mapped>();
                for (Mapped m : columns) {
                    Mapped had = byName.put(m.name.toLowerCase(Locale.ROOT), m);
                    if (had != null && !(given.contains(had.field) && given.contains(m.field))) {
                        ModelCheck.fail(at + nameOf(e) + "." + had.path + " and " + nameOf(e) + "." + m.path
                                + " are both the column " + m.name + " - name one of them with @column, or, for a"
                                + " relation and the field that holds its key, write @joinBy on the relation");
                    }
                    if (!given.contains(m.field)) fits(at + nameOf(e) + "." + m.path, m.name, "@column", model);
                }
                // The row of a subclass may hold its parent's columns too, whose names were checked with the parent.
                for (Mapped m : inherited(e)) {
                    Mapped had = byName.get(m.name.toLowerCase(Locale.ROOT));
                    if (had == null
                            || had.field.equals(m.field)
                            || (given.contains(had.field) && given.contains(m.field))) continue;
                    ModelCheck.fail(at + nameOf(e) + "." + had.path + " and " + m.path + " of the entity it extends are"
                            + " both the column " + m.name + " of one row - name one of them with @column");
                }
                audited(at, e, columns);
                index(e, columns);
                if (!hasTable(e)) continue;
                // A schema, and a domain with a database of its own (ddl.separate), has its own tables.
                String schema = e.getMetaInfo().getMetaAnnotationValue("schema");
                String space = ("true".equalsIgnoreCase(model.getConfig("ddl.separate", "")) ? at : "")
                        + (schema == null ? model.getConfig("tableSchema", "") : schema) + ".";
                table(tables, space, model, e, nameOf(e), model.getConfig("table.prefix", "") + e.getTableName());
                for (Field f : fieldsOf(e)) {
                    Annotation apart = f.getAnnotation(Field.PHYSICAL_TABLE);
                    if (apart == null) continue;
                    for (String said :
                            new java.util.TreeSet<String>(apart.getProperties().stringPropertyNames())) {
                        if (!said.equals("name") && !said.endsWith(".name")) continue;
                        String path = said.equals("name") ? "" : "." + said.substring(0, said.length() - 5);
                        table(
                                tables,
                                space,
                                model,
                                f,
                                nameOf(e) + "." + f.getName() + path,
                                apart.getProperties().getProperty(said));
                    }
                }
            }
            oneRow(at, model);
        }
    }

    /** What the columns of the entity's table were: its own, and those of the entities above it, whose key it has. */
    private void columnsWere(Entity e, List<Mapped> own) {
        List<Entity> above = above(e);
        String table = tableOf.get(e);
        for (Entity at : above) if (table == null) table = tableOf.get(at);
        if (table == null) return;
        List<Mapped> all = new ArrayList<Mapped>(own);
        for (Entity at : above) all.addAll(columnsOf(at));
        for (Mapped m : all) {
            for (String b : m.before) was(table, m.name, b);
            if (explicit(m.field) != null && !m.before.isEmpty() && m.name.equalsIgnoreCase(m.before.get(0))) {
                explicitNames.add(key(table, m.name));
            }
        }
    }

    /** Envers gives an audit table two columns of its own. */
    private void audited(String at, Entity e, List<Mapped> columns) {
        if (!e.getMetaInfo().hasMetaAnnotation("audited")) return;
        for (Mapped m : columns) {
            if (given.contains(m.field) || !m.name.toLowerCase(Locale.ROOT).matches("rev|revtype")) continue;
            ModelCheck.fail(
                    at + nameOf(e) + "." + m.path + ": " + m.name + " is a column Envers gives the audit table of"
                            + " an @audited entity - name the field's with @column");
        }
    }

    /**
     * The one table of a hierarchy holds the columns of every entity in it, and the discriminator. Two that extend one
     * parent may share a column by a name both have in the DSL, as without a dictionary; what the dictionary made one
     * name of two is refused, and so is a column by the discriminator's.
     */
    private void oneRow(String at, ECoreModel model) {
        Map<Entity, List<Entity>> rows = new LinkedHashMap<Entity, List<Entity>>();
        for (Entity e : entitiesOf(model)) {
            List<Entity> above = embeddable(e) || frame(e) ? Collections.<Entity>emptyList() : above(e);
            if (above.isEmpty() || !"SINGLE_TABLE".equals(strategy(e))) continue;
            Entity root = above.get(above.size() - 1);
            if (!rows.containsKey(root)) rows.put(root, new ArrayList<Entity>(Collections.singletonList(root)));
            rows.get(root).add(e);
        }
        for (Map.Entry<Entity, List<Entity>> row : rows.entrySet()) {
            String kind = discriminator(row.getKey());
            Map<String, Entity> of = new HashMap<String, Entity>();
            Map<String, Mapped> byName = new HashMap<String, Mapped>();
            for (Entity e : row.getValue()) {
                for (Mapped m : columnsOf(e)) {
                    String name = m.name.toLowerCase(Locale.ROOT);
                    if (name.equals(kind) && !given.contains(m.field)) {
                        ModelCheck.fail(at + nameOf(e) + "." + m.path + ": " + m.name + " is the column that tells the"
                                + " entities of the table apart - name the field's with @column, or that one with"
                                + " @jpa:DiscriminatorColumn(name = \"...\") on " + nameOf(row.getKey()));
                    }
                    Mapped had = byName.get(name);
                    Entity by = of.get(name);
                    if (had == null) {
                        byName.put(name, m);
                        of.put(name, e);
                    } else if (!had.field.equals(m.field)
                            // A name of its parent's is refused with the parent.
                            && !above(e).contains(by)
                            && !(given.contains(had.field) && given.contains(m.field))
                            && Collections.disjoint(had.before, m.before)) {
                        ModelCheck.fail(at + nameOf(e) + "." + m.path + " and " + nameOf(by) + "." + had.path
                                + " are both the column " + m.name + " of the one table of " + nameOf(row.getKey())
                                + " - name one of them with @column");
                    }
                }
            }
        }
    }

    /** The column that tells the entities of a table apart; null where a field of the entity is it (@discriminator). */
    private static String discriminator(Entity root) {
        for (Field f : fieldsOf(root)) if (f.hasAnnotation("discriminator")) return null;
        String named = said(root, DISCRIMINATOR);
        return named == null ? "dtype" : named.toLowerCase(Locale.ROOT);
    }

    /** Two entities on one table are said where the dictionary made one of the names, and a name too long. */
    private void table(
            Map<String, String> tables, String space, ECoreModel model, Object of, String path, String table) {
        String at = "[" + model.getInternalDomainName() + "] ";
        String had = tables.put((space + table).toLowerCase(Locale.ROOT), at + path);
        if (given.contains(of)) return;
        if (had != null) {
            ModelCheck.fail(at + path + " and " + (had.startsWith(at) ? had.substring(at.length()) : had)
                    + " are both the table " + table + " - name one of them with @table");
        }
        fits(at + path, table, "@table", model);
    }

    /** A name longer than a database of the domain takes; where the build names none, than any of the four does. */
    private static void fits(String place, String name, String by, ECoreModel model) {
        List<Database> of;
        try {
            of = DdlConfig.forDomain(DdlConfig.global(), model::getConfig).databases;
        } catch (IllegalArgumentException e) {
            // Said where the DDL is written.
            return;
        }
        for (Database db : of.isEmpty() ? Arrays.asList(Database.values()) : of) {
            if (name.length() <= db.nameLimit()) continue;
            ModelCheck.fail(place + ": " + name + " is " + name.length() + " characters, and " + db.title + " takes "
                    + db.nameLimit() + " - shorten an abbreviation, or give the name with " + by
                    + (of.isEmpty() ? "; if the project does not use it, name its databases in ddl { }" : ""));
            return;
        }
    }

    /**
     * A field the generator added after the names were given: the identity of a reference, in the relation's
     * column, or the blind index of an encrypted field, named after that field's column.
     */
    private void derived(Entity e, Field f) {
        if (given.contains(f) || before.containsKey(f) || f.getAnnotation("db") == null) return;
        if (upper) f.getAnnotationMap().put("db", Annotation.create("db", cased(explicit(f))));
        String relation = f.getAnnotationValue("idof");
        String encrypted = f.getAnnotationValue(EncryptRules.INDEX_OF);
        for (Field x : fieldsOf(e)) {
            if (x.getName().equals(relation)) {
                before.put(f, before.get(x));
            } else if (x.getName().equals(encrypted) && before.get(x) != null) {
                List<String> were = new ArrayList<String>();
                for (String b : before.get(x)) were.add(b + "_bidx");
                before.put(f, were);
            } else {
                continue;
            }
            if (given.contains(x)) given.add(f);
        }
    }

    /** The columns of the entity's own table, those of the plain @abstract classes above it included. */
    private List<Mapped> columnsOf(Entity e) {
        List<Mapped> out = new ArrayList<Mapped>();
        for (Field f : inItsTable(e)) {
            if (f.getTypeInfo() == null || f.getTypeInfo().isList() || unmapped(f)) continue;
            Entity target = entityOf(f);
            if (target == null) {
                out.add(new Mapped(f.getName(), f, columnOf(f), before.get(f)));
            } else if (embeddable(target)) {
                for (ValuePart p :
                        ValuePart.of(target, name -> entity(target.getIdentity().getDomainId(), name)))
                    if (hasColumn(p.field)) out.add(part(f, p));
            } else if (holdsKey(f) && explicit(f) != null) {
                out.add(new Mapped(f.getName(), f, explicit(f), before.get(f)));
            }
        }
        return out;
    }

    /** One column of an embedded value: its own, or behind the relation's prefix. */
    private Mapped part(Field f, ValuePart part) {
        Field p = part.field;
        String path = f.getName() + "." + part.path;
        String now = part.prefixed(prefixOf(f));
        if (now == null) return new Mapped(path, p, columnOf(p), before.get(p));
        // The prefixes it had: this relation's, and those of the values inside on the way to it.
        String was = prefixesWere(f, part);
        List<String> were = new ArrayList<String>();
        // Behind a prefix a relation is called by its field alone. By which it is told apart says the key too, as an
        // entity's own does: with another key, or to another entity, it is another column.
        if (!isValue(p) && before.get(p) != null) were.add(was + before.get(p).get(0));
        were.add(was + StringUtils.camelToSnake(p.getName()));
        return new Mapped(path, p, now, were);
    }

    /**
     * The columns the entity's row has of the entities it extends: one table holds the whole hierarchy, unless its root
     * says otherwise, and TABLE_PER_CLASS gives a subclass's table the columns of its parents. None where each has a
     * table of its own (JOINED).
     */
    private List<Mapped> inherited(Entity e) {
        List<Mapped> out = new ArrayList<Mapped>();
        if ("JOINED".equals(strategy(e))) return out;
        for (Entity at : above(e)) out.addAll(columnsOf(at));
        return out;
    }

    /** The entities the entity extends, the nearest first, the root last; an @abstract class is none. */
    private List<Entity> above(Entity e) {
        List<Entity> out = new ArrayList<Entity>();
        Set<String> seen = new HashSet<String>(Collections.singleton(nameOf(e)));
        for (Entity at = parentOf(e); at != null && seen.add(nameOf(at)); at = parentOf(at)) {
            if (!frame(at)) out.add(at);
        }
        return out;
    }

    /** What the entity extends: its @extend, or else what its @rollup(entity=X) folds it into (EntitySpec.parentName). */
    private Entity parentOf(Entity e) {
        String parent = e.getMetaInfo().getMetaAnnotationValue("extend");
        if (parent == null && ownKey(e) == null) {
            parent = e.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_ROLL_UP_TARGET);
        }
        return parent == null ? null : entity(e.getIdentity().getDomainId(), parent.trim());
    }

    private static Field ownKey(Entity e) {
        for (Field f : fieldsOf(e)) if (f.isPrimaryKey() || f.hasAnnotation("pk")) return f;
        return null;
    }

    /** How the hierarchy is stored, as @jpa:Inheritance of an entity of it says; JPA's one table where none does. */
    private String strategy(Entity e) {
        List<Entity> line = new ArrayList<Entity>(above(e));
        line.add(e);
        for (Entity at : line) if (said(at, STRATEGY) != null) return said(at, STRATEGY);
        return "SINGLE_TABLE";
    }

    /** What an annotation of the entity says, in JPA's own words; null where none does. */
    private static String said(Entity e, Pattern what) {
        for (Annotation a : e.getMetaInfo().getMetaAnnotationMap().values()) {
            // One without arguments has no text.
            String text = a == null ? null : a.toString();
            Matcher m = text == null ? null : what.matcher(text);
            if (m != null && m.find()) return m.group(1);
        }
        return null;
    }

    private static boolean rollup(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("rollup");
    }

    private List<Field> inItsTable(Entity e) {
        Map<String, Field> out = new LinkedHashMap<String, Field>();
        Set<String> seen = new HashSet<String>();
        Entity at = e;
        do {
            for (Field f : fieldsOf(at)) if (!out.containsKey(f.getName())) out.put(f.getName(), f);
            at = parentOf(at);
        } while (at != null && frame(at) && seen.add(nameOf(at)));
        return new ArrayList<Field>(out.values());
    }

    /** An @Index says its columns by the fields, or as the table would have them without the dictionary. */
    private static void index(Entity e, List<Mapped> columns) {
        Annotation index = e.getMetaInfo().getMetaAnnotation("index");
        if (index == null) return;
        Map<String, String> now = new HashMap<String, String>();
        for (Mapped m : columns) for (String b : m.before) now.put(b.toLowerCase(Locale.ROOT), m.name);
        for (Mapped m : columns) now.put(m.path.toLowerCase(Locale.ROOT), m.name);
        for (Mapped m : columns) now.put(m.name.toLowerCase(Locale.ROOT), m.name);
        for (Annotation one : index.getSiblings()) {
            String list =
                    one.getProperties() == null ? null : one.getProperties().getProperty("columnList");
            if (list == null) continue;
            Matcher name = IDENTIFIER.matcher(list);
            StringBuffer sb = new StringBuffer();
            while (name.find()) {
                String to = now.get(name.group().toLowerCase(Locale.ROOT));
                name.appendReplacement(sb, Matcher.quoteReplacement(to == null ? name.group() : to));
            }
            one.getProperties().setProperty("columnList", name.appendTail(sb).toString());
        }
    }

    /** What a migration history and the model differ in where a dictionary gives the names. */
    public static final class Renames {

        private final List<String> renamed = new ArrayList<String>();
        private final List<String> added = new ArrayList<String>();
        private final List<String> gone = new ArrayList<String>();
        private boolean crossed;

        /** What the dictionary calls otherwise, a table each: {@code policy_quote -> pl_quot (quote_id -> quot_id, ...)}. */
        public List<String> renamed() {
            return renamed;
        }

        /** The tables, and the columns as {@code pl_quot.memo}, the model has and the history does not. */
        public List<String> added() {
            return added;
        }

        /** Those the history has and the model does not. */
        public List<String> gone() {
            return gone;
        }

        /** Whether one of them gets a name that is another's until then. */
        public boolean crossed() {
            return crossed;
        }
    }

    /**
     * What a migration history calls by other names than the model because of the dictionary, and what else the two
     * differ in. Nothing is renamed where it has the names of the model.
     *
     * <p>The names are compared as they are without a dictionary, which the state of a history written with one keeps
     * ({@link Schema#withoutNaming}). So a dictionary turned on, one taken out of the build and an entry of it that
     * changed are told from what the DSL changed: a field by another name and a reference to another entity are a new
     * column, though it stands at the place of the old one. And a name that is in both may stand for something else,
     * where an abbreviation went from one word to another.
     *
     * @param names null when the build has no dictionary
     */
    public static Renames renamed(PhysicalNames names, Schema state, Schema model) {
        Renames out = new Renames();
        if (names == null && state.withoutNaming().isEmpty()) return out;
        Pairs pairs = new Pairs(names, state, model);
        for (Table t : model.tables()) {
            Table had = pairs.tables.get(t.name);
            if (had == null) {
                out.added.add(t.name);
                continue;
            }
            Map<String, String> were = pairs.columns(had, t);
            List<String> columns = new ArrayList<String>();
            for (Column c : t.columns()) {
                String was = were.get(c.name);
                if (was == null) out.added.add(t.name + "." + c.name);
                if (was == null || was.equals(c.name)) continue;
                columns.add(was + " -> " + c.name);
                out.crossed |= had.column(c.name) != null;
            }
            for (Column c : had.columns()) if (!were.containsValue(c.name)) out.gone.add(had.name + "." + c.name);
            boolean moved = !had.name.equals(t.name);
            if (!moved && columns.isEmpty()) continue;
            out.crossed |= moved && state.table(t.name) != null;
            out.renamed.add((moved ? had.name + " -> " + t.name : t.name)
                    + (columns.isEmpty() ? "" : " (" + String.join(", ", columns) + ")"));
        }
        for (Table each : state.tables()) if (!pairs.taken.contains(each)) out.gone.add(each.name);
        return out;
    }

    /** The tables of a history and those of the model that are the same ones, and their columns. */
    private static final class Pairs {

        private final PhysicalNames names;
        private final Schema state;
        private final Schema model;
        private final Map<String, Set<String>> then;
        private final Map<String, Set<String>> now;

        /** The history's table of each of the model's, by the model's name. */
        final Map<String, Table> tables = new HashMap<String, Table>();

        /** Those of the history that have one. */
        final Set<Table> taken = Collections.newSetFromMap(new IdentityHashMap<Table, Boolean>());

        /** The name of each table, of an audit table that of the one it is of. */
        private final IdentityHashMap<Table, String> bases = new IdentityHashMap<Table, String>();

        Pairs(PhysicalNames names, Schema state, Schema model) {
            this.names = names;
            this.state = state;
            this.model = model;
            this.then = state.withoutNaming();
            this.now = names == null ? Collections.<String, Set<String>>emptyMap() : names.beforeNames;
            bases(state);
            bases(model);
            for (By by : By.values()) {
                for (Table t : model.tables()) {
                    if (tables.containsKey(t.name)) continue;
                    Table had = null;
                    for (Table each : state.tables()) {
                        if (taken.contains(each)
                                || each.source.endsWith(AUDIT) != t.source.endsWith(AUDIT)
                                || !schemaOf(each).equals(schemaOf(t))
                                || !same(each, t, by)) continue;
                        // Of two that could be it, the one that has the name.
                        if (had == null || each.name.equals(t.name)) had = each;
                    }
                    if (had == null) continue;
                    tables.put(t.name, had);
                    taken.add(had);
                }
            }
        }

        private void bases(Schema of) {
            Map<String, Table> bySource = new HashMap<String, Table>();
            for (Table t : of.tables()) if (!bySource.containsKey(t.source)) bySource.put(t.source, t);
            for (Table t : of.tables()) {
                Table base = t.source.endsWith(AUDIT)
                        ? bySource.get(t.source.substring(0, t.source.length() - AUDIT.length()))
                        : t;
                bases.put(t, bare(base == null ? t : base));
            }
        }

        private boolean same(Table had, Table t, By by) {
            String is = bases.get(t);
            if (by == By.NAME) return had.name.equals(t.name);
            if (by != By.SOURCE) return stands(bases.get(had), is, by);
            // The names a history of before the dictionary was given by hand: it says what it made the table of.
            return names != null
                    && then.isEmpty()
                    && names.namedTables.contains(is)
                    && !had.source.isEmpty()
                    && inModel(had.source).equals(inModel(t.source));
        }

        /** What the history calls each column of the table, by the name it has now. */
        Map<String, String> columns(Table had, Table t) {
            String was = bases.get(had);
            String is = bases.get(t);
            Map<String, String> out = new HashMap<String, String>();
            // In a history of before the dictionary, a name that went from one enumeration to another is still the
            // first one's: the names a column may have had do not tell the two apart.
            if (then.isEmpty()) out.putAll(ColumnRename.due(state, had, t));
            for (By by : new By[] {By.JPA_NAME, By.NAME, By.OTHER_NAME}) {
                for (Column c : t.columns()) {
                    if (out.containsKey(c.name)) continue;
                    String found = null;
                    for (Column each : had.columns()) {
                        if (out.containsValue(each.name)) continue;
                        boolean same = by == By.NAME
                                ? each.name.equals(c.name)
                                : stands(key(was, each.name), key(is, c.name), by)
                                        && (by == By.JPA_NAME || each.type == c.type)
                                        && sameTarget(had, each.name, t, c.name);
                        if (same && (found == null || each.name.equals(c.name))) found = each.name;
                    }
                    if (found != null) out.put(c.name, found);
                }
            }
            return out;
        }

        /** Whether two names stand for one thing. */
        private boolean stands(String had, String name, By by) {
            Set<String> was = then.containsKey(had) ? then.get(had) : Collections.singleton(own(had));
            Set<String> is = now.containsKey(name) ? now.get(name) : Collections.singleton(own(name));
            if (by == By.JPA_NAME)
                return was.iterator().next().equals(is.iterator().next());
            // Only where one of the two sides has no dictionary.
            return now.isEmpty() ? was.contains(own(name)) : then.isEmpty() && is.contains(own(had));
        }

        /** A key that points at another table now is another column. */
        private boolean sameTarget(Table had, String was, Table t, String is) {
            String from = targetOf(had, was);
            String to = targetOf(t, is);
            if (from == null || to == null || state.table(from) == null || model.table(to) == null) return true;
            Table pair = tables.get(to);
            return pair != null && pair.name.equals(from);
        }

        private static String targetOf(Table t, String column) {
            for (Table.ForeignKey fk : t.foreignKeys()) {
                if (fk.columns.size() == 1 && fk.columns.get(0).equals(column)) return fk.table;
            }
            return null;
        }
    }

    /** What two names are compared by, in this order. */
    private enum By {
        /** The one JPA gives without a dictionary, which says a relation's target too: owner_club_id. */
        JPA_NAME,
        /** The name they have. */
        NAME,
        /** Another one the column may have without a dictionary, by a setting or from an earlier release: owner_id. */
        OTHER_NAME,
        /** The entity or the field the history made the table of. */
        SOURCE
    }

    /** What the tables and columns of the schema that the dictionary named would be called without it. */
    public Map<String, Set<String>> without(Schema schema) {
        Map<String, Set<String>> out = new LinkedHashMap<String, Set<String>>();
        for (Table t : schema.tables()) {
            List<String> keys = new ArrayList<String>(Collections.singletonList(bare(t)));
            for (Column c : t.columns()) keys.add(key(bare(t), c.name));
            for (String key : keys) {
                Set<String> of = beforeNames.get(key);
                if (of == null || explicitNames.contains(key) || of.equals(Collections.singleton(own(key)))) continue;
                out.put(key, of);
            }
        }
        return out;
    }

    /** How a column is noted: mbr.mbr_id. */
    private static String key(String table, String column) {
        return (table + "." + column).toLowerCase(Locale.ROOT);
    }

    /** The table's or the column's own name of a key. */
    private static String own(String key) {
        return key.substring(key.lastIndexOf('.') + 1);
    }

    private static final String AUDIT = " (audit)";

    /** Member.clubs of io.acme.shop.domain.model.Member.clubs: another architecture has another package. */
    private static String inModel(String source) {
        return source.replaceFirst("^(?:[\\p{Ll}_][^.]*\\.)+(?=\\p{Lu})", "");
    }

    private static String bare(Table t) {
        return t.name.substring(t.name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static String schemaOf(Table t) {
        return t.name.substring(0, t.name.lastIndexOf('.') + 1);
    }

    /** Notes what a table, or with a column that one of it, would be called without the dictionary; JPA's name first. */
    private void was(String table, String column, String before) {
        String key = column == null ? table.toLowerCase(Locale.ROOT) : key(table, column);
        if (!beforeNames.containsKey(key)) beforeNames.put(key, new LinkedHashSet<String>());
        beforeNames.get(key).add(before.toLowerCase(Locale.ROOT));
    }

    /** What the table would be called without the dictionary, or its name. */
    private Set<String> wasOr(String table) {
        Set<String> of = beforeNames.get(table.toLowerCase(Locale.ROOT));
        return of == null ? Collections.singleton(table) : of;
    }

    // ---- the model --------------------------------------------------------------------

    private String cased(String name) {
        return upper ? name.toUpperCase(Locale.ROOT) : name.toLowerCase(Locale.ROOT);
    }

    /** Spring Boot's name of a property's column, which a field without @Column has. */
    private static String spring(String name) {
        return MyBatisSql.springName(name).toLowerCase(Locale.ROOT);
    }

    /** The column a value was given. */
    private static String columnOf(Field f) {
        return explicit(f) != null ? explicit(f) : f.getDbColumnName();
    }

    private static String explicit(Field f) {
        String name = f.getAnnotationValue(EntityAnnotation.COLUMN_NAME);
        return name == null || name.trim().isEmpty() ? null : name.trim();
    }

    /** The name and the key's column behind it, what both say written once: PRDT and PRDT_CD are PRDT_CD. */
    private static String behind(List<String> name, String keyColumn) {
        List<String> key = Arrays.asList(keyColumn.toUpperCase(Locale.ROOT).split("_"));
        int same = Math.min(name.size(), key.size());
        while (same > 0 && !name.subList(name.size() - same, name.size()).equals(key.subList(0, same))) same--;
        List<String> out = new ArrayList<String>(name);
        out.addAll(key.subList(same, key.size()));
        return String.join("_", out);
    }

    private static List<Entity> entitiesOf(ECoreModel model) {
        List<Entity> out = new ArrayList<Entity>();
        if (model.getEntityModels() == null) return out;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) out.add(all.get(i));
        return out;
    }

    private static List<Field> fieldsOf(Entity e) {
        List<Field> out = new ArrayList<Field>();
        ModelComponentItems<Field> all = e.getItems();
        for (int i = 0; i < all.size(); i++) out.add(all.get(i));
        return out;
    }

    private static String nameOf(Entity e) {
        return e.getIdentity().getName();
    }

    private String place(Entity e, Field f) {
        return "[" + domains.get(e) + "] " + nameOf(e) + "." + f.getName();
    }

    /** A field with no column: computed, or left out of the entity. */
    private static boolean unmapped(Field f) {
        return f.hasAnnotation("transient", "formula", "disable");
    }

    /** A value in a column: neither a relation, an embedded value nor a list of codes. */
    private boolean isValue(Field f) {
        TypeInfo type = f.getTypeInfo();
        return type != null && !unmapped(f) && entityOf(f) == null && !(type.isList() && isEnumeration(f));
    }

    /** Whether a field of a value object is one column of the row: a value, or a relation the value holds the key of. */
    private boolean hasColumn(Field f) {
        if (isValue(f)) return true;
        return f.getTypeInfo() != null
                && !f.getTypeInfo().isList()
                && !unmapped(f)
                && entityOf(f) != null
                && holdsKey(f)
                && explicit(f) != null;
    }

    private Entity entityOf(Field f) {
        return f.getTypeInfo().isBaseType()
                ? null
                : entity(homes.get(f), f.getTypeInfo().getCoreItemType());
    }

    /** The entity a domain means by a name; null where it means none. */
    private static Entity entity(String domain, String name) {
        DataModelComponent found = BaseECoreModelContext.findFrom(domain, name);
        return found instanceof Entity ? (Entity) found : null;
    }

    private boolean isEnumeration(Field f) {
        String type = f.getTypeInfo().getCoreItemType();
        return type != null && BaseECoreModelContext.findFrom(homes.get(f), type) instanceof EnumModel;
    }

    /** Whether this side stores the relation, and the DSL does not say how with JPA's own annotation. */
    private static boolean holdsKey(Field f) {
        if (f.hasAnnotation("joinby", "joinfield", "embedded")) return false;
        for (String relation : new String[] {"onetoone", "onetomany", "manytomany"}) {
            Annotation a = f.getAnnotation(relation);
            if (a != null && a.getProperties() != null && a.getProperties().getProperty("mappedBy") != null)
                return false;
        }
        for (String key : f.getAnnotationMap().keySet()) {
            if (key.toLowerCase(Locale.ROOT).matches("jpa:(joincolumn|jointable|collectiontable)")) return false;
        }
        return true;
    }

    /** The entity's one key, a parent's included, when it is a value; null otherwise. */
    private Field keyOf(Entity e) {
        Field key = null;
        ListMap<String, Field> all = e.getAllFieldListMap();
        for (Field f : all.values()) {
            if (!f.isPrimaryKey() && !f.hasAnnotation("pk")) continue;
            if (key != null) return null;
            key = f;
        }
        return key != null && before.containsKey(key) ? key : null;
    }

    /** Whether the entity has a table: a @rollup one's rows are in its parent's. */
    private static boolean hasTable(Entity e) {
        return !embeddable(e) && !frame(e) && !rollup(e);
    }

    private static boolean embeddable(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    /** A plain @abstract: its columns are in the table of what extends it. */
    private static boolean frame(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("abstract")
                && !"entity".equalsIgnoreCase(e.getMetaInfo().getMetaAnnotationValue("abstract"));
    }

    private static String prefixOf(Field f) {
        String prefix = f.getAnnotationValue(EntityAnnotation.EMBEDDED_PREFIX);
        return prefix == null || prefix.trim().isEmpty() ? null : prefix.trim();
    }

    /** The field's type as the DSL writes it, which the dictionary's class words name; enum for an enumeration. */
    private String typeOf(Field f) {
        TypeInfo type = f.getTypeInfo();
        if (type.isList()) return NamingDictionary.typeNamed(type.getCoreItemType());
        if (isEnumeration(f)) return "enum";
        for (String word : new String[] {"html", "longtext", "text"}) if (f.hasAnnotation(word)) return word;
        if (f.hasAnnotation("lob")) return type.isStringType() ? "clob" : "blob";
        if (type.isStringType() && "json".equals(f.getAnnotationValue("columndef"))) return "json";
        return NamingDictionary.typeNamed(type.getBaseTypeName());
    }
}
