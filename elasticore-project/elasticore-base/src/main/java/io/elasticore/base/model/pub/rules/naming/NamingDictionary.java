package io.elasticore.base.model.pub.rules.naming;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

/**
 * The project's naming dictionary (elasticore { naming { dictionary = 'meta/words.yml' } }): the registered
 * abbreviation of each word, the class words a column ends in with the types each is for, the class word a
 * type gets when the name says none, and the subject area each domain's tables start with.
 *
 * <pre>
 * area:
 *   policy: PL
 * words:
 *   quote: QUOT
 *   phone number: PHONE_NO
 * classes:
 *   date: DT(date)
 *   amount: AMT(money, decimal)
 *   id: ID
 * defaults:
 *   money: AMT
 *   enum: CD
 * </pre>
 */
final class NamingDictionary {

    /** A word a column ends in: its abbreviation, and the DSL types it is for - none said: any. */
    static final class ClassWord {
        final String word;
        final String abbreviation;
        final Set<String> types;

        ClassWord(String word, String abbreviation, Set<String> types) {
            this.word = word;
            this.abbreviation = abbreviation;
            this.types = types;
        }
    }

    private static final Set<String> SECTIONS =
            new LinkedHashSet<String>(Arrays.asList("area", "words", "classes", "defaults"));

    /** The DSL's types a class word can name, by each word they are written with; enum is any enumeration. */
    private static final Map<String, String> TYPES = new HashMap<String, String>();

    static {
        for (String t : new String[] {
            "string",
            "text",
            "longtext",
            "html",
            "clob",
            "blob",
            "json",
            "int",
            "long",
            "float",
            "double",
            "decimal",
            "biginteger",
            "money",
            "quantity",
            "boolean",
            "date",
            "time",
            "datetime",
            "timestamp",
            "enum",
            "string[]",
            "int[]",
            "long[]",
            "double[]",
            "boolean[]"
        }) TYPES.put(t, t);
        TYPES.put("integer", "int");
        TYPES.put("bigdecimal", "decimal");
        TYPES.put("localdate", "date");
        TYPES.put("localtime", "time");
        TYPES.put("localdatetime", "datetime");
        TYPES.put("instant", "timestamp");
        TYPES.put("byte[]", "blob");
    }

    private static final Pattern ABBREVIATION = Pattern.compile("\\p{L}[\\p{L}\\p{N}_]*");

    /** Anything but a letter or a digit, a small letter or a digit before a capital, the last capital of an acronym. */
    private static final Pattern BETWEEN_WORDS =
            Pattern.compile("[^\\p{L}\\p{N}]+|(?<=[\\p{Ll}\\p{Lo}\\p{N}])(?=\\p{Lu})|(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})");

    /** AMT, or AMT(money, decimal). */
    private static final Pattern CLASS = Pattern.compile("([^\\s()]+)\\s*(?:\\(([^()]*)\\))?");

    private final Map<String, String> areas = new HashMap<String, String>();
    private final Map<String, String> words = new HashMap<String, String>();
    private final List<ClassWord> classes = new ArrayList<ClassWord>();
    private final Map<String, String> defaults = new HashMap<String, String>();

    /** The most words one entry has. */
    private int longest = 1;

    private NamingDictionary() {}

    /** Reads the file; everything wrong with it is said at once, in one IllegalArgumentException. */
    static NamingDictionary read(File file) {
        if (!file.isFile()) throw new IllegalArgumentException("naming: there is no dictionary at " + file.getPath());
        // The nodes, not the values: NO and N are false to YAML, and number's and name's abbreviations here.
        Node root;
        try (Reader in = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            root = new Yaml(new LoaderOptions()).compose(in);
        } catch (IOException | YAMLException e) {
            throw new IllegalArgumentException(
                    "naming: " + file.getPath() + " cannot be read - "
                            + String.valueOf(e.getMessage()).replaceAll("\\s+", " "),
                    e);
        }
        NamingDictionary d = new NamingDictionary();
        List<String> problems = new ArrayList<String>();
        d.load(root, problems);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("naming: " + file.getPath() + ": " + String.join("; ", problems));
        }
        return d;
    }

    private void load(Node root, List<String> problems) {
        if (!(root instanceof MappingNode)) {
            problems.add("it holds no words: section");
            return;
        }
        Map<String, Map<String, String>> sections = new HashMap<String, Map<String, String>>();
        for (NodeTuple t : ((MappingNode) root).getValue()) {
            String section = text(t.getKeyNode());
            if (!SECTIONS.contains(section)) {
                problems.add("'" + section + "' is no section of it - " + String.join(", ", SECTIONS));
            } else if (!(t.getValueNode() instanceof MappingNode)) {
                problems.add("'" + section + "' holds no entries");
            } else {
                sections.put(section, entries((MappingNode) t.getValueNode(), section, problems));
            }
        }
        for (String section : SECTIONS) {
            if (!sections.containsKey(section)) sections.put(section, Collections.<String, String>emptyMap());
        }
        for (Map.Entry<String, String> en : sections.get("area").entrySet()) {
            if (abbreviation(en.getValue(), "area " + en.getKey(), problems)) areas.put(en.getKey(), en.getValue());
        }
        for (Map.Entry<String, String> en : sections.get("words").entrySet()) {
            word(en.getKey(), en.getValue(), problems);
        }
        for (Map.Entry<String, String> en : sections.get("classes").entrySet()) {
            Matcher m = CLASS.matcher(en.getValue());
            if (!m.matches()) {
                problems.add("class word '" + en.getKey() + "' is written ABBREVIATION(type, type) - " + en.getValue());
                continue;
            }
            if (!word(en.getKey(), m.group(1), problems)) continue;
            Set<String> types = new LinkedHashSet<String>();
            for (String t : m.group(2) == null ? new String[0] : m.group(2).split(",")) {
                String type = type(t, "class word '" + en.getKey() + "'", problems);
                if (type != null) types.add(type);
            }
            classes.add(new ClassWord(en.getKey(), m.group(1), types));
        }
        for (Map.Entry<String, String> en : sections.get("defaults").entrySet()) {
            String type = type(en.getKey(), "defaults", problems);
            if (type == null) continue;
            ClassWord c = classWord(Collections.singletonList(en.getValue()));
            if (c == null || !c.abbreviation.equalsIgnoreCase(en.getValue())) {
                problems.add(
                        "defaults: " + en.getValue() + " (" + en.getKey() + ") is the abbreviation of no class word");
            } else if (!c.types.isEmpty() && !c.types.contains(type)) {
                problems.add("defaults: " + en.getValue() + " is not for " + en.getKey() + " - classes: gives it "
                        + String.join(", ", c.types));
            } else {
                defaults.put(type, c.abbreviation);
            }
        }
    }

    private static Map<String, String> entries(MappingNode node, String section, List<String> problems) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (NodeTuple t : node.getValue()) {
            String name = text(t.getKeyNode());
            if (out.put(name, text(t.getValueNode())) != null) {
                problems.add("'" + name + "' is in " + section + ": twice");
            }
        }
        return out;
    }

    /** A scalar as it is written; nothing for anything else. */
    private static String text(Node node) {
        return node instanceof ScalarNode ? ((ScalarNode) node).getValue().trim() : "";
    }

    /** Adds an entry under its words, however they are written: phone number, phoneNumber, phone_number. */
    private boolean word(String written, String abbreviation, List<String> problems) {
        if (!abbreviation(abbreviation, "'" + written + "'", problems)) return false;
        List<String> of = words(written);
        if (of.isEmpty()) {
            problems.add("'" + written + "' is no word");
            return false;
        }
        String had = words.put(String.join(" ", of), abbreviation);
        if (had != null && !had.equalsIgnoreCase(abbreviation)) {
            problems.add("'" + written + "' has two abbreviations, " + had + " and " + abbreviation);
            return false;
        }
        longest = Math.max(longest, of.size());
        return true;
    }

    private static boolean abbreviation(String text, String of, List<String> problems) {
        if (ABBREVIATION.matcher(text).matches()) return true;
        problems.add(
                text.isEmpty()
                        ? of + " has no abbreviation"
                        : "the abbreviation of " + of + ", " + text + ", is not letters, digits and _");
        return false;
    }

    private static String type(String text, String where, List<String> problems) {
        String type = TYPES.get(text.trim().toLowerCase(Locale.ROOT));
        if (type == null) problems.add(where + ": '" + text.trim() + "' is no type of the DSL, nor enum");
        return type;
    }

    /**
     * The words of a name, in lower case: phoneNumber is phone number, URLLink url link, customerID customer id,
     * phone_number phone number. A digit belongs to the word before it: address1 is one word.
     */
    @SuppressWarnings("StringSplitter") // an empty part is no word, and is left out
    static List<String> words(String name) {
        List<String> out = new ArrayList<String>();
        for (String w : BETWEEN_WORDS.split(name)) {
            if (!w.isEmpty()) out.add(w.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /**
     * The words abbreviated, the longest entry first: with an entry of its own, phone number is PHONE_NO and not
     * phone's and number's. A word ending in digits that has no entry is the word before them with the digits after
     * its abbreviation: address1 is ADDR1. The words that are not in the dictionary go to {@code unknown}.
     */
    List<String> abbreviate(List<String> of, List<String> unknown) {
        List<String> out = new ArrayList<String>();
        for (int at = 0; at < of.size(); ) {
            String found = null;
            int taken = 0;
            for (int n = Math.min(longest, of.size() - at); n > 0 && found == null; n--) {
                found = entry(String.join(" ", of.subList(at, at + n)));
                taken = n;
            }
            if (found == null) {
                unknown.add(of.get(at));
                at++;
            } else {
                out.addAll(Arrays.asList(found.toUpperCase(Locale.ROOT).split("_")));
                at += taken;
            }
        }
        return out;
    }

    private String entry(String words) {
        String found = this.words.get(words);
        if (found != null) return found;
        int end = words.length();
        while (end > 0 && Character.isDigit(words.charAt(end - 1))) end--;
        if (end == 0 || end == words.length()) return null;
        found = this.words.get(words.substring(0, end));
        return found == null ? null : found + words.substring(end);
    }

    /** The class word a name ends in - by its abbreviation, so BRTH_DT ends in DT - or null; digits after it aside. */
    ClassWord classWord(List<String> parts) {
        String name = ("_" + String.join("_", parts)).toUpperCase(Locale.ROOT).replaceAll("\\d+$", "");
        ClassWord found = null;
        for (ClassWord c : classes) {
            if (!name.endsWith("_" + c.abbreviation.toUpperCase(Locale.ROOT))) continue;
            if (found == null || c.abbreviation.length() > found.abbreviation.length()) found = c;
        }
        return found;
    }

    /** The class word's abbreviation a column of the type ends in when its name says none, or null. */
    String defaultFor(String type) {
        return defaults.get(type);
    }

    /** The subject area of a domain, or null. */
    String area(String domain) {
        return areas.get(domain);
    }

    /** The type of a class word's list a DSL type is, by any word it is written with; the word itself for another. */
    static String typeNamed(String word) {
        String type = TYPES.get(word.toLowerCase(Locale.ROOT));
        return type == null ? word : type;
    }
}
