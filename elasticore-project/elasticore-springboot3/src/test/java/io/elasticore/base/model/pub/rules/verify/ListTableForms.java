package io.elasticore.base.model.pub.rules.verify;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The table of forms a list in a value object or an @abstract class has: where the list is declared, and how the class that
 * declares it is held. Each form has classes of its own, numbered, so that all of them are one model.
 */
final class ListTableForms {

    /** A form of one kind of list: its name, its classes in the DSL, and the paths of the lists each entity has. */
    record Form(String kind, int number, String name, String classes, Map<String, List<String>> lists, Key key) {}

    /** The entity's key: the database makes it, the test gives it, or it is two fields the test gives. */
    enum Key {
        MADE,
        GIVEN,
        TWO_FIELDS
    }

    static final String HEAD = """
            enumeration:
              Grade:
                meta: enum @db(code)
                fields:
                  code: string(3)
                enum:
                  A: a1
                  B: b2
                  C: c3
            entity:
              Clerk:
                meta: entity @root
                fields:
                  clerkId: long @id @sequence
                  name: string(20)
              Pin:
                meta: entity @embeddable
                fields:
                  word: string(20)
            """;

    private static final String EMBEDDABLE = "@embeddable";
    private static final String ABSTRACT = "@abstract";

    /** The kinds of list there are, as the DSL has them. */
    static final Map<String, String> LISTS = Map.of(
            "codes", "List<Grade>",
            "texts", "List<String> @jpa:ElementCollection",
            "values", "List<Pin>",
            "references", "List<Clerk> @ManyToMany");

    private final List<Form> forms = new ArrayList<>();
    private final String kind;
    private final String list;
    private int number;

    /** The classes of the form being made, and the paths of its lists. */
    private StringBuilder classes;

    private Map<String, List<String>> lists;

    private ListTableForms(String kind, int number) {
        this.kind = kind;
        this.list = "      items: " + LISTS.get(kind) + "\n";
        this.number = number;
    }

    /** Every form for one kind of list. */
    static List<Form> of(String kind) {
        return of(kind, 0);
    }

    private static List<Form> of(String kind, int number) {
        ListTableForms forms = new ListTableForms(kind, number);
        for (Declared declared : Declared.values()) for (Holding held : Holding.values()) forms.add(declared, held);
        forms.withoutAValue();
        return forms.forms;
    }

    /** Of each kind of list the forms that were wrong once, and some of the others. */
    static List<Form> sample() {
        List<Form> sample = new ArrayList<>();
        int number = 0;
        for (String kind : new TreeSet<>(LISTS.keySet())) {
            List<Form> all = of(kind, number);
            number += all.size();
            for (Form form : all) if (SAMPLE.contains(form.name())) sample.add(form);
        }
        return sample;
    }

    private static final Set<String> SAMPLE = Set.of(
            "ABOVE_THE_VALUE / TWICE",
            "ABOVE_THE_VALUE / IN_TWO_ENTITIES",
            "ABOVE_THE_VALUE / FROM_ABOVE_AND_ITS_OWN",
            "ABOVE_A_VALUE_OF_THE_VALUE / TWICE_AND_IN_ANOTHER",
            "IN_THE_VALUE / TWICE_FROM_ABOVE_IN_TWO_ENTITIES",
            "IN_THE_VALUE / IN_AN_HEIR_WITH_A_TABLE",
            "IN_THE_VALUE / WITH_A_KEY_OF_TWO",
            "IN_A_VALUE_OF_THE_VALUE / BESIDE_A_LIST_OF_THE_NAME",
            "THREE_VALUES_DEEP / TWICE_ONE_PLAIN",
            "ABOVE THE ENTITY AND ITS VALUE",
            "ABOVE TWO VALUES OF ONE ENTITY");

    /** Where the list is declared. */
    private enum Declared {
        IN_THE_VALUE,
        ABOVE_THE_VALUE,
        TWO_ABOVE_THE_VALUE,
        IN_THE_VALUE_IT_EXTENDS,
        IN_A_VALUE_OF_THE_VALUE,
        THREE_VALUES_DEEP,
        ABOVE_A_VALUE_OF_THE_VALUE,
        IN_A_VALUE_ABOVE_THE_VALUE,
        IN_TWO_VALUES_OF_THE_VALUE
    }

    /** How an entity has the value. */
    private enum Holding {
        ONCE,
        ONCE_WITH_A_PREFIX,
        TWICE,
        TWICE_ONE_PLAIN,
        IN_TWO_ENTITIES,
        TWICE_AND_IN_ANOTHER,
        BESIDE_A_LIST_OF_THE_NAME,
        PLAIN_BESIDE_A_LIST_OF_THE_NAME,
        FROM_ABOVE,
        TWICE_FROM_ABOVE,
        FROM_ABOVE_IN_TWO_ENTITIES,
        TWICE_FROM_ABOVE_IN_TWO_ENTITIES,
        FROM_ABOVE_AND_ITS_OWN,
        IN_AN_ENTITY_AND_ITS_HEIR,
        IN_A_JOINED_HEIR,
        IN_AN_HEIR_IN_ONE_TABLE,
        IN_AN_HEIR_WITH_A_TABLE,
        WITH_A_KEY_OF_TWO
    }

    private void add(Declared declared, Holding held) {
        begin();
        List<String> inside = declare(declared);
        hold(held, inside);
        end(
                declared + " / " + held,
                held == Holding.WITH_A_KEY_OF_TWO
                        ? Key.TWO_FIELDS
                        : held == Holding.IN_AN_HEIR_WITH_A_TABLE ? Key.GIVEN : Key.MADE);
    }

    private void begin() {
        number++;
        classes = new StringBuilder();
        lists = new LinkedHashMap<>();
    }

    private void end(String name, Key key) {
        // Rows of a class and of its heir, each in a table of its own: no identity column makes a key for both.
        String text = key == Key.GIVEN ? classes.toString().replace(" @sequence", "") : classes.toString();
        forms.add(new Form(kind, number, name, text, lists, key));
    }

    private void type(String name, String meta, String fields) {
        classes.append("  ")
                .append(name)
                .append(number)
                .append(":\n    meta: entity ")
                .append(meta);
        classes.append("\n    fields:\n").append(fields);
    }

    private static String text(String name) {
        return "      " + name + ": string(20)\n";
    }

    /** A field of a value object, behind a prefix or, without one, plain. */
    private String value(String field, String type, String prefix) {
        return "      " + field + ": " + type + number + " @embedded" + (prefix == null ? "" : "(" + prefix + ")")
                + "\n";
    }

    /** The classes from the list to the value Place, and where the list is in it. */
    private List<String> declare(Declared declared) {
        switch (declared) {
            case IN_THE_VALUE -> type("Place", EMBEDDABLE, text("city") + list);
            case ABOVE_THE_VALUE -> {
                type("Frame", ABSTRACT, list);
                type("Place", EMBEDDABLE + " @extend(Frame" + number + ")", text("city"));
            }
            case TWO_ABOVE_THE_VALUE -> {
                type("Root", ABSTRACT, list);
                type("Frame", ABSTRACT + " @extend(Root" + number + ")", text("memo"));
                type("Place", EMBEDDABLE + " @extend(Frame" + number + ")", text("city"));
            }
            case IN_THE_VALUE_IT_EXTENDS -> {
                type("Base", EMBEDDABLE, text("memo") + list);
                type("Place", EMBEDDABLE + " @extend(Base" + number + ")", text("city"));
            }
            case IN_A_VALUE_OF_THE_VALUE -> {
                type("Spot", EMBEDDABLE, text("memo") + list);
                type("Place", EMBEDDABLE, text("city") + value("spot", "Spot", "in"));
                return List.of("spot.items");
            }
            case THREE_VALUES_DEEP -> {
                type("Nook", EMBEDDABLE, text("memo") + list);
                type("Spot", EMBEDDABLE, text("note") + value("nook", "Nook", "nk"));
                type("Place", EMBEDDABLE, text("city") + value("spot", "Spot", "in"));
                return List.of("spot.nook.items");
            }
            case ABOVE_A_VALUE_OF_THE_VALUE -> {
                type("Frame", ABSTRACT, list);
                type("Spot", EMBEDDABLE + " @extend(Frame" + number + ")", text("memo"));
                type("Place", EMBEDDABLE, text("city") + value("spot", "Spot", "in"));
                return List.of("spot.items");
            }
            case IN_A_VALUE_ABOVE_THE_VALUE -> {
                type("Spot", EMBEDDABLE, text("memo") + list);
                type("Frame", ABSTRACT, value("spot", "Spot", "in"));
                type("Place", EMBEDDABLE + " @extend(Frame" + number + ")", text("city"));
                return List.of("spot.items");
            }
            default -> {
                type("Spot", EMBEDDABLE, text("memo") + list);
                type("Place", EMBEDDABLE, text("city") + value("spot", "Spot", "in") + value("side", "Spot", "sd"));
                return List.of("spot.items", "side.items");
            }
        }
        return List.of("items");
    }

    private void entity(String name, String meta, String fields, List<String> paths) {
        String key = name.equals("Desk") ? "deskId" : "storeId";
        type(name, "@root" + meta, "      " + key + ": long @id @sequence\n" + text("name") + fields);
        lists.put(name + number, paths);
    }

    private static List<String> in(List<String> inside, String... fields) {
        List<String> paths = new ArrayList<>();
        for (String field : fields) for (String path : inside) paths.add(field + "." + path);
        return paths;
    }

    private static List<String> and(List<String> paths, String path) {
        List<String> all = new ArrayList<>(paths);
        all.add(path);
        return all;
    }

    private void hold(Holding held, List<String> inside) {
        String home = value("home", "Place", "hm");
        String work = value("work", "Place", "wk");
        String above = " @extend(Holder" + number + ")";
        switch (held) {
            case ONCE -> entity("Store", "", value("home", "Place", null), in(inside, "home"));
            case ONCE_WITH_A_PREFIX -> entity("Store", "", home, in(inside, "home"));
            case TWICE -> entity("Store", "", home + work, in(inside, "home", "work"));
            case TWICE_ONE_PLAIN ->
                entity("Store", "", value("home", "Place", null) + work, in(inside, "home", "work"));
            case IN_TWO_ENTITIES -> {
                entity("Store", "", value("home", "Place", null), in(inside, "home"));
                entity("Desk", "", value("home", "Place", null), in(inside, "home"));
            }
            case TWICE_AND_IN_ANOTHER -> {
                entity("Store", "", home + work, in(inside, "home", "work"));
                entity("Desk", "", value("seat", "Place", "st"), in(inside, "seat"));
            }
            case BESIDE_A_LIST_OF_THE_NAME -> entity("Store", "", home + list, and(in(inside, "home"), "items"));
            case PLAIN_BESIDE_A_LIST_OF_THE_NAME ->
                entity("Store", "", list + value("home", "Place", null), and(in(inside, "home"), "items"));
            case FROM_ABOVE -> {
                type("Holder", ABSTRACT, home);
                entity("Store", above, "", in(inside, "home"));
            }
            case TWICE_FROM_ABOVE -> {
                type("Holder", ABSTRACT, home + work);
                entity("Store", above, "", in(inside, "home", "work"));
            }
            case FROM_ABOVE_IN_TWO_ENTITIES -> {
                type("Holder", ABSTRACT, home);
                entity("Store", above, "", in(inside, "home"));
                entity("Desk", above, "", in(inside, "home"));
            }
            case TWICE_FROM_ABOVE_IN_TWO_ENTITIES -> {
                type("Holder", ABSTRACT, home + work);
                entity("Store", above, "", in(inside, "home", "work"));
                entity("Desk", above, "", in(inside, "home", "work"));
            }
            case FROM_ABOVE_AND_ITS_OWN -> {
                type("Holder", ABSTRACT, home);
                entity("Store", above, work, in(inside, "home", "work"));
            }
            case IN_AN_ENTITY_AND_ITS_HEIR -> heir("", home, work, inside);
            case IN_A_JOINED_HEIR -> heir("JOINED", home, work, inside);
            case IN_AN_HEIR_IN_ONE_TABLE -> heir("SINGLE_TABLE", home, work, inside);
            case IN_AN_HEIR_WITH_A_TABLE -> heir("TABLE_PER_CLASS", home, work, inside);
            case WITH_A_KEY_OF_TWO -> {
                type("Store", "@root", "      area: string(5) @id\n      no: long @id\n" + text("name") + home + work);
                lists.put("Store" + number, in(inside, "home", "work"));
            }
        }
    }

    private void heir(String strategy, String home, String work, List<String> inside) {
        String how = strategy.isEmpty() ? "" : " @jpa:Inheritance(strategy = InheritanceType." + strategy + ")";
        entity("Store", how, home, in(inside, "home"));
        type("Shop", "@root @extend(Store" + number + ")", work);
        lists.put("Shop" + number, in(inside, "home", "work"));
    }

    /** A list of the entity's own that an @abstract class declares, alone and beside one of a value. */
    private void withoutAValue() {
        String above = " @extend(Frame" + number() + ")";
        begin();
        type("Frame", ABSTRACT, list);
        entity("Store", above, "", List.of("items"));
        end("ABOVE THE ENTITY", Key.MADE);

        above = " @extend(Frame" + number() + ")";
        begin();
        type("Frame", ABSTRACT, list);
        entity("Store", above, "", List.of("items"));
        entity("Desk", above, "", List.of("items"));
        end("ABOVE TWO ENTITIES", Key.MADE);

        above = " @extend(Frame" + number() + ")";
        begin();
        type("Frame", ABSTRACT, list);
        type("Place", EMBEDDABLE, text("city") + list);
        entity("Store", above, value("home", "Place", "hm"), List.of("home.items", "items"));
        end("ABOVE THE ENTITY, AND ONE IN ITS VALUE", Key.MADE);

        above = " @extend(Frame" + number() + ")";
        begin();
        type("Frame", ABSTRACT, list);
        type("Place", EMBEDDABLE + above, text("city"));
        entity("Store", above, value("home", "Place", "hm"), List.of("home.items", "items"));
        end("ABOVE THE ENTITY AND ITS VALUE", Key.MADE);

        above = " @extend(Frame" + number() + ")";
        begin();
        type("Frame", ABSTRACT, list);
        type("Place", EMBEDDABLE + above, text("city"));
        type("Side", EMBEDDABLE + above, text("memo"));
        entity(
                "Store",
                "",
                value("home", "Place", "hm") + value("side", "Side", "sd"),
                List.of("home.items", "side.items"));
        end("ABOVE TWO VALUES OF ONE ENTITY", Key.MADE);
    }

    private int number() {
        return number + 1;
    }
}
