package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.EntityTable;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinOpen;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinOwnCode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which Kotlin entities over JPA are written as they were before the generated code said open (KotlinOpen).
 *
 * The build opens what it writes whole. A class with code of the developer's in it, or above it, it leaves as it was:
 * whether that code answers the same behind one of Hibernate's proxies is the developer's to say, by writing open class.
 * They may have written that long before, when it made no proxy, as the generated half was final. So the word counts
 * only where the build has written it itself, or has left the class without it once (asked).
 *
 * An entity others extend has no proxy either: of one "pay is CardPay" is false, wherever it is asked. And of what the
 * build leaves out of the proxies nothing may be opened above it that kept them away: an abstract class stays as it was
 * with the first of those below it that would get one.
 *
 * An entity is known here by the full name of its class: two domains may each have a Card.
 */
final class ClosedEntities {

    /** What the project has of an entity's class: type is its simple name, or that of its generated half. */
    interface Files {
        /** The file on disk; null without one. */
        String onDisk(String entity, String type);

        /** What the build wrote into it last; null where that is not known. */
        String written(String entity, String type);

        /** Whether a file of which that is not known says by its stamp that nobody has changed it. */
        boolean untouched(String entity, String type);
    }

    private final Map<String, Entity> entities;
    private final Map<String, String> parents;
    private final Set<String> belowTheirs;
    private final Files files;
    private final Set<String> asked;
    /** The annotations whose classes the all-open plugin opens, by their simple names; null where that is not known. */
    private final Set<String> openedByBuild;

    private final Collection<String> extendedByHand;

    private final Set<String> extended = new HashSet<String>();
    private final Set<String> closed = new TreeSet<String>();
    private final Set<String> openBefore = new TreeSet<String>();
    /** Those the build opened when it wrote them whole, and the developer has written in since. */
    private final Set<String> openWithCode = new TreeSet<String>();

    private final Map<String, String> config = new HashMap<String, String>();

    /**
     * @param entities those of the model over JPA, by the full names of their classes, value objects left out
     * @param parents which of them each extends
     * @param belowTheirs those that extend a class of the developer's, which the model names whole: @extend(com.acme.Kept)
     * @param extendedByHand those that a class of the developer's extends
     * @param asked those an earlier build left without the word: this one's are put in
     */
    ClosedEntities(
            Map<String, Entity> entities,
            Map<String, String> parents,
            Set<String> belowTheirs,
            Collection<String> extendedByHand,
            Set<String> openedByBuild,
            Set<String> asked,
            Files files) {
        this.entities = entities;
        this.parents = parents;
        this.belowTheirs = belowTheirs;
        this.openedByBuild = openedByBuild;
        this.asked = asked;
        this.files = files;
        this.extendedByHand = extendedByHand;
        extended.addAll(extendedByHand);
        for (String name : entities.keySet()) for (String above : above(name)) extended.add(above);
        for (String name : entities.keySet()) if (!frame(name)) read(name);
        for (String name : entities.keySet()) if (frame(name)) readFrame(name);
    }

    /** How far each of them is opened, by its full name (KotlinOpen.CONFIG); nothing of one that is opened whole. */
    Map<String, String> config() {
        return config;
    }

    /**
     * What to say of them once a build, a line each: those the developer can open, and those that were opened whole and
     * hold their code now. Nothing is wrong with either, so it is a note and no warning of the DSL: a project that
     * passed the validation with -Pstrict passes it still.
     *
     * @param merging whether the word of the developer's is told from one of the build's (elasticore.merge)
     */
    List<String> notes(boolean merging) {
        List<String> out = new ArrayList<String>();
        List<String> names = new ArrayList<String>();
        for (String name : closed) if (!inHierarchy(name) && !openAnyway(name)) names.add(name);
        if (!names.isEmpty()) {
            String said =
                    "Kotlin entities with code of yours in them, or in a class they extend, are left as they were, without open: "
                            + String.join(", ", said(names))
                            + ". A reference to one is loaded at once and not on first use: more statements, the same answers. "
                            + GUIDE + " says how to open one, and what to look for before.";
            List<String> before = new ArrayList<String>(openBefore);
            before.retainAll(names);
            if (merging && !before.isEmpty()) {
                said += " " + String.join(", ", said(before)) + (before.size() == 1 ? " says" : " say")
                        + " open from before the build did: to have that count, take the word off, build once and write it"
                        + " again.";
            }
            out.add(said);
        }
        names = new ArrayList<String>();
        for (String name : openWithCode) if (!inHierarchy(name)) names.add(name);
        if (!names.isEmpty()) {
            out.add("Kotlin entities that are open and now hold code of yours: " + String.join(", ", said(names)) + ". "
                    + GUIDE + " lists what answers otherwise behind a lazy reference.");
        }
        return out;
    }

    private static final String GUIDE = "\"Your own code in an entity class\" in elasticore-rule-guide.md";

    private static String simple(String name) {
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /** The names as they are said: the simple ones, and the full one where another entity has the same. */
    private List<String> said(Collection<String> names) {
        List<String> out = new ArrayList<String>();
        for (String name : names) {
            boolean one = true;
            for (String other : entities.keySet())
                one &= other.equals(name) || !simple(other).equals(simple(name));
            out.add(one ? simple(name) : name);
        }
        Collections.sort(out);
        return out;
    }

    // ---- a class -------------------------------------------------------------------------------------------------

    private void read(String name) {
        String type = simple(name);
        String own = files.onDisk(name, type);
        boolean open = own != null && KotlinOwnCode.saysOpen(own, type);
        if (holdsOrInherits(name)) {
            if (!open) asked.add(name);
            if (!open || !(asked.contains(name) || wroteOpen(name, own))) closed.add(name);
            else if (!asked.contains(name)) openWithCode.add(name);
        } else {
            asked.remove(name);
        }
        if (closed.contains(name) && open) openBefore.add(name);
        if (extended.contains(name)) {
            // Without the word another cannot extend it, where the build does not open it.
            boolean asItWas = closed.contains(name)
                    && (open
                            || (own != null
                                    && openedByBuild != null
                                    && KotlinOwnCode.hasAnnotation(own, type, openedByBuild)));
            config.put(name, asItWas ? KotlinOpen.AS_BEFORE : KotlinOpen.PROPERTIES_AS_BEFORE);
        } else if (closed.contains(name)) {
            config.put(name, KotlinOpen.AS_BEFORE);
        }
    }

    private void readFrame(String name) {
        // What a class of the developer's inherits of it, an entity perhaps, is as final as it was.
        if (extendedByHand.contains(name)) {
            config.put(name, KotlinOpen.AS_BEFORE);
            return;
        }
        boolean opened = !holdsOrInherits(name);
        for (String below : entities.keySet()) {
            if (frame(below) || !above(below).contains(name)) continue;
            opened |= !closed.contains(below);
            if (keepsProxyAway(below)) {
                config.put(name, KotlinOpen.AS_BEFORE);
                return;
            }
        }
        if (!opened) config.put(name, KotlinOpen.AS_BEFORE);
    }

    /** Whether it may be a final property above it that keeps the proxy from an entity that is to have none. */
    private boolean keepsProxyAway(String name) {
        if (!closed.contains(name) && !extended.contains(name)) return false;
        return openedByBuild == null
                || !openedByBuild.isEmpty()
                || openBefore.contains(name)
                || (extended.contains(name) && !hasOneOfItsOwn(name));
    }

    /** Whether the entity has a stored property of its own, which stays final and so keeps the proxy away. */
    private boolean hasOneOfItsOwn(String name) {
        int keys = 0;
        for (int i = 0;
                entities.get(name).getItems() != null
                        && i < entities.get(name).getItems().size();
                i++) {
            Field f = entities.get(name).getItems().get(i);
            if (f.hasAnnotation("transient", "formula", "disable")) continue;
            if (!f.hasAnnotation("id", "pk")) return true;
            keys++;
        }
        // Of a key in several parts Hibernate does not ask it.
        return keys == 1;
    }

    /** Whether the build opens all of it that a proxy asks for: it had one before, and has it as it stands. */
    private boolean openAnyway(String name) {
        if (openedByBuild == null) return false;
        List<String> classes = above(name);
        classes.add(0, name);
        for (String each : classes) {
            String type = simple(each);
            String own = files.onDisk(each, type);
            if (own == null || !openedWhole(own, type)) return false;
            if (!KotlinOwnCode.isSplit(own, type)) continue;
            String generated = files.onDisk(each, type + "Base");
            // A class called CardBase that the build has not written is the developer's: nothing of the entity is in
            // it.
            if (generated == null && files.written(each, type + "Base") == null) continue;
            if (generated == null || !openedWhole(generated, type + "Base")) return false;
        }
        return !belowTheirs.contains(classes.get(classes.size() - 1));
    }

    private boolean openedWhole(String file, String type) {
        return KotlinOwnCode.hasAnnotation(file, type, openedByBuild) && !KotlinOwnCode.hasFinalProperty(file, type);
    }

    // ---- code of the developer's ---------------------------------------------------------------------------------

    private boolean holdsOrInherits(String name) {
        if (holds(name)) return true;
        String last = name;
        for (String above : above(name)) {
            if (holds(above)) return true;
            last = above;
        }
        return belowTheirs.contains(last);
    }

    private boolean holds(String name) {
        String simple = simple(name);
        String own = files.onDisk(name, simple);
        if (own == null) return false;
        String half = simple + "Base";
        boolean split = KotlinOwnCode.isSplit(own, simple);
        if (split) {
            String written = files.written(name, simple);
            if (written == null ? !KotlinOwnCode.isBare(own, simple) : KotlinOwnCode.in(own, written)) return true;
        }
        String type = split ? half : simple;
        String generated = split ? files.onDisk(name, half) : own;
        if (generated == null) return false;
        String written = files.written(name, type);
        return written == null ? !files.untouched(name, type) : KotlinOwnCode.in(generated, written);
    }

    /** Whether the build wrote open into the class: it is in what it wrote last or, where that is lost, in the other half. */
    private boolean wroteOpen(String name, String own) {
        String type = simple(name);
        String written = files.written(name, type);
        if (written != null) return KotlinOwnCode.saysOpen(written, type);
        String half = KotlinOwnCode.isSplit(own, type) ? files.onDisk(name, type + "Base") : null;
        return half != null && KotlinOwnCode.hasOpenMember(half, type + "Base");
    }

    // ---- hierarchies ---------------------------------------------------------------------------------------------

    /** Whether it is an abstract class without rows, whose properties its entities have. */
    private boolean frame(String name) {
        return EntityTable.isFrame(entities.get(name));
    }

    /** The entities it extends, the nearest first. */
    private List<String> above(String name) {
        List<String> out = new ArrayList<String>();
        for (String at = parents.get(name); at != null && entities.containsKey(at); at = parents.get(at)) {
            if (at.equals(name) || out.contains(at)) break;
            out.add(at);
        }
        return out;
    }

    /** Whether it extends an entity with rows or is extended by another class: it has no proxy, whatever is written in it. */
    private boolean inHierarchy(String name) {
        if (extended.contains(name)) return true;
        for (String above : above(name)) if (!frame(above)) return true;
        return false;
    }
}
