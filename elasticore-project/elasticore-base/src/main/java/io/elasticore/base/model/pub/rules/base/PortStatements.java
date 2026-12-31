package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.PortSpec;
import io.elasticore.base.model.pub.rules.RulesConfig;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the SQL of a database port's method says of itself: whether it changes rows, and the names it asks its method
 * for. The runtime's SqlPortGateway.writes answers the first question the same way.
 */
public final class PortStatements {

    /** The word a statement starts with, or the one its WITH leads to. */
    private static final Pattern VERB =
            Pattern.compile("(?:with\\b.*?\\b)?(select|insert|update|delete|merge|replace)\\b", Pattern.DOTALL);
    /** A write that answers rows: PostgreSQL's and MariaDB's RETURNING, SQL Server's OUTPUT. */
    private static final Pattern ANSWERS_ROWS =
            Pattern.compile("\\breturning\\b|\\boutput\\s+(?:inserted|deleted|\\$action)\\b");

    private static final Pattern CONDITION = Pattern.compile("/\\* if:(.*?) \\*/");
    private static final Pattern INPUT = Pattern.compile("\\binput\\.(\\w+)\\b(?!\\s*\\()");
    private static final Pattern BIND = Pattern.compile("(?<![:\\w]):([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern REPLACED = Pattern.compile("\\$\\{(\\w+)}");
    private static final Pattern MARK = Pattern.compile("(?<!\\?)\\?(?!\\?)");

    /** What the runtime reads of an input beside its fields: the page and the sort. */
    private static final Set<String> PAGING = new HashSet<String>(Arrays.asList(
            "page", "pageNumber", "size", "sizeVal", "pageable", "sortCode", "sortColumn", "sortAscending"));

    private PortStatements() {}

    /**
     * Whether the statement changes rows: TRUE for an INSERT, UPDATE, DELETE, MERGE or REPLACE, after a WITH too, and
     * FALSE for a SELECT. Null where the statement alone does not say - one that answers the rows it changed, a CALL,
     * a word a ${name} puts there - and the method's name decides.
     */
    public static Boolean writes(String sql) {
        if (sql == null) return null;
        String top = topLevel(sql).trim();
        Matcher first = VERB.matcher(top);
        if (!first.lookingAt()) return null;
        if ("select".equals(first.group(1))) return Boolean.FALSE;
        return ANSWERS_ROWS.matcher(top).find() ? null : Boolean.TRUE;
    }

    /** Whether the method runs its SQL as a write: what the SQL says, else what the method's name does. */
    public static boolean writes(String sql, String method) {
        Boolean said = writes(sql);
        if (said != null) return said;
        String name = method.toLowerCase(Locale.ROOT);
        return name.contains("update") || name.contains("delete") || name.contains("insert");
    }

    /** The SQL in lower case with the text in parentheses, quotes and comments blanked out. */
    private static String topLevel(String sql) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        String code = code(sql);
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (ch == '(') depth++;
            out.append(depth > 0 ? ' ' : Character.toLowerCase(ch));
            if (ch == ')') depth--;
        }
        return out.toString();
    }

    /** The SQL with the text in quotes and comments blanked out. */
    private static String code(String sql) {
        char[] out = sql.toCharArray();
        for (int i = 0; i < out.length; i++) {
            char ch = out[i];
            char next = i + 1 < out.length ? out[i + 1] : ' ';
            int end;
            if (ch == '\'' || ch == '"') end = sql.indexOf(ch, i + 1);
            else if (ch == '-' && next == '-') end = sql.indexOf('\n', i);
            else if (ch == '/' && next == '*') end = sql.indexOf("*/", i + 2) < 0 ? -1 : sql.indexOf("*/", i + 2) + 1;
            else continue;
            if (end < 0) end = out.length - 1;
            for (int j = i; j <= end; j++) if (out[j] != '\n') out[j] = ' ';
            i = end;
        }
        return new String(out);
    }

    /** Warns of what a database port's SQL asks for and its method does not have: it fails, or finds nothing, at run time. */
    public static void check(PortSpec port) {
        if (!"dbms".equals(port.protocol())) return;
        boolean mybatis = RulesConfig.mybatis(port.mode());
        for (PortSpec.Operation op : port.operations()) {
            String sql = op.sql();
            if (sql == null || sql.trim().isEmpty()) continue;
            String code = code(sql);
            if (MARK.matcher(code).find()) {
                say(port, op, "has a ? in its SQL, which no value is bound to; write the value's name, :name");
            }
            String answer = op.returnType() == null ? "void" : op.returnType().trim();
            if (Boolean.TRUE.equals(writes(sql)) && !counts(answer)) {
                say(
                        port,
                        op,
                        "changes rows and answers " + answer + "; what a write answers is how many rows it"
                                + " changed - return: int");
            }
            Set<String> names = names(port, op);
            String holder = held(port, op);
            // MyBatis takes no name that is none of the parameters: that is an error (MyBatisPortRules).
            if (names == null || (mybatis && holder == null)) continue;
            for (String asked : asked(sql, code)) {
                if (has(names, asked)) continue;
                say(
                        port,
                        op,
                        "asks for " + asked + " in its SQL, and "
                                + (holder == null ? "the method has no parameter" : holder + " has no field")
                                + " of that name");
            }
        }
    }

    private static void say(PortSpec port, PortSpec.Operation op, String what) {
        ModelCheck.warn(String.format("[elcore3] port %s.%s %s", port.id(), op.name(), what));
    }

    private static boolean counts(String type) {
        return Arrays.asList("void", "int", "Integer", "long", "Long").contains(RuleText.simpleName(type));
    }

    /** The names a statement reads: its binds, the names it is written with, and those its conditions test. */
    private static Set<String> asked(String sql, String code) {
        Set<String> names = new LinkedHashSet<String>();
        for (Matcher m = BIND.matcher(code); m.find(); ) names.add(m.group(1));
        for (Matcher m = REPLACED.matcher(sql); m.find(); ) names.add(m.group(1));
        for (Matcher m = CONDITION.matcher(sql); m.find(); ) {
            String condition = m.group(1).trim();
            if (condition.matches("[a-zA-Z_$][a-zA-Z\\d_$]*")) names.add(condition);
            else for (Matcher in = INPUT.matcher(condition); in.find(); ) names.add(in.group(1));
        }
        return names;
    }

    /** The type whose fields are the names, where the method takes one object of the model, or a list of them. */
    private static String held(PortSpec port, PortSpec.Operation op) {
        String[] only = null;
        for (String[] param : op.params()) {
            if (paging(param)) continue;
            if (only != null) return null;
            only = param;
        }
        if (only == null) return null;
        String type = PortSpec.Operation.typeOf(only).trim();
        String item = RepositoryBaseRules.typeArgument(type);
        if (item != null) type = item;
        return port.fields(type) == null ? null : RuleText.simpleName(type);
    }

    /** The names a method gives its SQL; null where they are not known - a map, a class of the application's own. */
    private static Set<String> names(PortSpec port, PortSpec.Operation op) {
        String holder = held(port, op);
        if (holder != null) return port.fields(holder);
        Set<String> names = new HashSet<String>();
        int values = 0;
        String[] last = null;
        for (String[] param : op.params()) {
            names.add(param[1]);
            if (paging(param)) continue;
            values++;
            last = param;
        }
        if (values != 1) return names;
        String type = PortSpec.Operation.typeOf(last).trim();
        String item = type.endsWith("[]")
                ? type.substring(0, type.length() - 2)
                : RepositoryBaseRules.typeArgument(type) != null ? RepositoryBaseRules.typeArgument(type) : type;
        return PortSpec.Operation.isSimple(new String[] {item, "x"}) || port.enumeration(item) != null ? names : null;
    }

    /** Whether a name is there: a field, or what a search DTO makes of one - the ends of a range, a list of values. */
    private static boolean has(Set<String> names, String asked) {
        if (names.contains(asked) || PAGING.contains(asked)) return true;
        // The runtime reads :Name by getName() too.
        if (names.contains(Character.toLowerCase(asked.charAt(0)) + asked.substring(1))) return true;
        for (String made : Arrays.asList("From", "To", "Item")) {
            if (asked.endsWith(made) && names.contains(asked.substring(0, asked.length() - made.length()))) return true;
        }
        return false;
    }

    private static boolean paging(String[] param) {
        String type = RuleText.simpleName(PortSpec.Operation.typeOf(param).trim());
        return "Pageable".equals(type) || "Sort".equals(type);
    }
}
