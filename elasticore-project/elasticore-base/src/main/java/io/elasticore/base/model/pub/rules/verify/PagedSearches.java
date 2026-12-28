package io.elasticore.base.model.pub.rules.verify;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The searches a build turns from a List into a Page (issue 570). 2.x writes findBySearch of an entity with neither
 * {@code @expose} nor {@code @service} with a List, and its controller's search too; once the entity takes one of
 * them, as the move to the 3.0 code asks, both answer a Page. A loop and .stream() still compile on it and see the
 * first page only, and a client that reads an array gets an object. elcoreMigrationCheck says each.
 */
final class PagedSearches {

    private static final String CORE_SERVICE = "CoreService";

    private static final String CONTROLLER = "Controller";

    /** A call on the object itself: findBySearch(, this.findBySearch(, super.findBySearch(. */
    private static final String ON_ITSELF = "(?<![\\w$.:])(?:(?:this|super)\\s*\\.\\s*)?";

    /** The 2.x generator's own lines in a CoreService that answers a List: the method, and findFirstBySearch's call. */
    private static final Pattern GENERATED_LIST =
            Pattern.compile("\\bList<\\w+>\\s+(?:list\\s*=\\s*)?findBySearch\\s*\\(");

    private PagedSearches() {}

    /**
     * What to say, by relative path: the files the build writes as they are on disk and as it writes them, the
     * project's sources, and - for a file 2.x generated - the code 2.x generates for it, whose lines are not the
     * developer's.
     */
    static List<String> of(
            Map<String, String> disk,
            Map<String, String> written,
            Map<String, String> sources,
            Map<String, String> bases) {
        Set<String> out = new LinkedHashSet<String>();
        for (Map.Entry<String, String> file : written.entrySet()) {
            String name = file.getKey().replaceAll("^.*/|\\.\\w+$", "");
            String before = disk.get(file.getKey());
            if (before == null) continue;
            if (name.endsWith(CORE_SERVICE) && becomesPage("findBySearch", before, file.getValue())) {
                for (Map.Entry<String, String> source : sources.entrySet()) {
                    boolean itself = source.getKey().equals(file.getKey());
                    String said = callers(name, source.getKey(), source.getValue(), bases.get(source.getKey()), itself);
                    if (said != null) out.add(said);
                }
            } else if (name.endsWith(CONTROLLER) && becomesPage("search", before, file.getValue())) {
                out.add("[elcore3] " + file.getKey() + ": its search answers a page object - the rows in \"content\" -"
                        + " where the 2.x code answers an array. Change the clients of that request, or answer the"
                        + " service's listBySearch(searchDTO) there (elasticore-migration-guide.md).");
            }
        }
        return new ArrayList<String>(out);
    }

    private static boolean becomesPage(String method, String before, String after) {
        return answers("List", method, before) && answers("Page", method, after);
    }

    private static boolean answers(String type, String method, String text) {
        return Pattern.compile("\\b" + type + "<\\w+>\\s+" + method + "\\s*\\(")
                .matcher(text)
                .find();
    }

    /**
     * The lines of one source that use the service's findBySearch, in one message; null when it has none.
     *
     * @param itself whether the source is the CoreService, with code of the developer's in it
     */
    private static String callers(String coreService, String path, String text, String base, boolean itself) {
        String service = coreService.substring(0, coreService.length() - CORE_SERVICE.length()) + "Service";
        // A source that names neither class holds no variable of it.
        if (!text.contains(coreService) && !text.contains(service)) return null;
        String code = RulesGenRunner.blankComments(text);
        Set<String> variables = RulesGenRunner.variablesOf(RulesGenRunner.declarationsOf(coreService), code);
        variables.addAll(RulesGenRunner.variablesOf(RulesGenRunner.declarationsOf(service), code));
        List<String> receivers = new ArrayList<String>();
        if (!variables.isEmpty()) receivers.add("\\b(?:" + String.join("|", variables) + ")\\s*(?:\\.|::)\\s*");
        // The service itself and the class that extends it call it on themselves, or override it. In Kotlin the
        // superclass is the one constructed: ": ShelfCoreService(helper)", not a property of that type,
        // and may stand after an interface.
        if (itself
                || Pattern.compile("(?:\\bextends\\s+(?:[\\w.]+\\.)?" + coreService + "\\b)|(?:[:,]\\s*(?:[\\w.]+\\.)?"
                                + coreService + "\\s*\\()")
                        .matcher(code)
                        .find()) {
            receivers.add(ON_ITSELF);
        }
        if (receivers.isEmpty()) return null;
        Set<String> generated = RulesGenRunner.linesOf(base);
        String[] lines = code.split("\n", -1);
        Set<String> hits = new LinkedHashSet<String>();
        // Over the whole text: a chain may name the object on one line and call it on the next.
        Matcher call = Pattern.compile("(?:" + String.join("|", receivers) + ")(findBySearch)\\b")
                .matcher(code);
        int line = 0;
        int read = 0;
        while (call.find()) {
            for (; read < call.start(1); read++) if (code.charAt(read) == '\n') line++;
            if (generated.contains(lines[line].trim())) continue;
            if (itself && GENERATED_LIST.matcher(lines[line]).find()) continue;
            hits.add("line " + (line + 1));
        }
        if (hits.isEmpty()) return null;
        return "[elcore3] " + path + ": uses findBySearch of " + coreService + " (" + String.join(", ", hits)
                + "), a List in the 2.x code and a Page in this build's: a loop or .stream() still compiles and sees the"
                + " first page only. Where every row is needed, call listBySearch(searchDTO)"
                + " (elasticore-migration-guide.md).";
    }
}
