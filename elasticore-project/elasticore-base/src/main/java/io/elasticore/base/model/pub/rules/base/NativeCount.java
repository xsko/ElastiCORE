package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules;
import io.elasticore.base.model.pub.rules.schema.Database;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The SQL that counts what a native query finds, for a Page of it.
 *
 * Spring Data would write one from the query's text. Without a JSqlParser on the
 * application's class path that is no SQL for a query with WITH, UNION, DISTINCT
 * s.*, a subquery in its FROM or an ORDER BY inside a subquery. So the generated
 * query says its own, and what no database takes is said while the code is written.
 */
final class NativeCount {

    private static final Pattern SELECT = Pattern.compile("\\bselect\\b(?:\\s+(?:distinct|all)\\b)?");
    private static final Pattern FROM = Pattern.compile("\\bfrom\\b");

    /** What decides, beside the FROM and the WHERE, how many rows there are: such a query is counted from outside. */
    private static final Pattern WHOLE = Pattern.compile(
            "\\b(distinct|top|union|intersect|except|minus|group\\s+by|having|qualify|limit|offset|fetch)\\b");

    /** The lock at a statement's end, which a database may refuse beside a COUNT: FOR UPDATE SKIP LOCKED, FOR SHARE. */
    private static final Pattern LOCK =
            Pattern.compile("\\b(for\\s+(no\\s+key\\s+)?update|for\\s+(key\\s+)?share|lock\\s+in\\s+share\\s+mode)\\b");

    /** SQL Server's lock, a hint behind the table: WITH (UPDLOCK, READPAST). A hint that says more than a lock stays. */
    private static final Pattern LOCK_HINT = Pattern.compile(
            "(?i)\\s*\\b(with)\\s*\\(\\s*(?:(?:updlock|xlock|readpast|holdlock|rowlock|paglock|tablockx?)"
                    + "\\b[\\s,]*)+\\)");

    private static final Pattern ORDER_BY = Pattern.compile("\\border\\s+by\\b");

    /** What SQL Server puts in no order but that of a column it answers. */
    private static final Pattern IN_ITS_COLUMNS =
            Pattern.compile("\\bselect\\s+distinct\\b|\\b(?:union|intersect|except)\\b");

    /** SQL Server's OPTION (MAXRECURSION 0) at a statement's end - its parentheses blanked. */
    private static final Pattern OPTION = Pattern.compile("\\soption\\s*$");

    /** TOP 3, LIMIT 3, OFFSET :n ROWS, FETCH FIRST 3 ROWS ONLY - and not a column of that name. */
    private static final Pattern OWN_PAGE =
            Pattern.compile("\\b(?:(?:limit|offset)\\s+[:?\\d]|fetch\\s+(?:first|next)\\b"
                    + "|select\\s+(?:(?:distinct|all)\\s+)?top\\b(?!\\s*(?:[,.]|as\\b|from\\b)))");

    /** A column as the select list names it: s.kind, ... AS kind, SUM(n) kind - the parentheses blanked. */
    private static final Pattern NAMED = Pattern.compile(
            "(?s)(?:[\\w$#]+\\.)*([a-z_][\\w$#]*)" + "|.*\\sas\\s+([a-z_][\\w$#]*)|[\\w$#.]+\\s+([a-z_][\\w$#]*)");

    /** Every column of a table: s.*, or * alone. */
    private static final Pattern STAR = Pattern.compile("(?:([\\w$#]+)\\.)?\\*");

    private NativeCount() {}

    static String of(String query) {
        // An OPTION is the whole statement's, so it stands behind the count as well.
        int option = optionAt(query);
        String sql = countable(query.substring(0, option));
        String top = MyBatisPortRules.topLevel(sql);
        // A WITH stays before the count: SQL Server takes none in a subquery either.
        int select = Math.max(0, find(SELECT, top, 0));
        return sql.substring(0, select) + "SELECT COUNT(*) "
                + (fromOutside(top) ? "FROM (" + sql.substring(select) + ") X" : sql.substring(find(FROM, top, select)))
                + query.substring(option).replaceAll("[\\s;]+$", "");
    }

    /** Where the query's own OPTION (...) starts; its end when it has none. */
    private static int optionAt(String query) {
        int at = find(OPTION, MyBatisPortRules.topLevel(query).replace(';', ' '), 0);
        return at < 0 || query.indexOf('(', at) < 0 ? query.length() : at;
    }

    /**
     * Why the query's pages or its count would fail on the project's databases (ddl.databases), a sentence each: what
     * each of them answered to the pages Hibernate writes (the pet store's PagedNativeQueryCheck). returned: the type the
     * method answers. A Page counts, a Page and a Slice go past the first page; a List may be the first rows and no more.
     */
    static List<String> refused(String query, String returned, List<Database> databases) {
        List<String> out = new ArrayList<String>();
        boolean counted = returned != null && returned.startsWith("Page<");
        String top = MyBatisPortRules.topLevel(query);
        boolean ordered = find(ORDER_BY, top, 0) >= 0;
        if (OWN_PAGE.matcher(top).find()) {
            out.add("the SQL has a LIMIT, OFFSET, FETCH or TOP of its own and the method takes a Pageable, which writes"
                    + " another beside it - the database refuses the two. Leave it to the Pageable, or answer a List"
                    + " without pageable: true.");
        }
        boolean sqlServer = databases.contains(Database.SQLSERVER);
        if (sqlServer && !ordered && find(IN_ITS_COLUMNS, top, 0) >= 0) {
            // Hibernate writes ORDER BY @@VERSION where the query has none.
            out.add(
                    "SQL Server pages a query with DISTINCT, UNION, INTERSECT or EXCEPT only in the order of a column it"
                            + " answers (errors 145 and 104). Give the SQL an ORDER BY, or each call a Sort.");
        }
        if (counted
                && sqlServer
                && fromOutside(MyBatisPortRules.topLevel(countable(query)))
                && columns(query, top, "", Collections.<String>emptyList()).contains("")) {
            out.add("SQL Server counts a query with DISTINCT, GROUP BY or UNION only where each column has a name. Give"
                    + " the calculated ones one (AS).");
        }
        // Hibernate writes the page around a query that locks: SELECT * FROM (...) WHERE ROWNUM <= ? FOR UPDATE.
        if (databases.contains(Database.ORACLE) && find(LOCK, top, 0) >= 0) {
            String instead =
                    " (ORA-02014). Find the keys a page at a time, and lock the rows of those by a query of its own.";
            if (ordered) out.add("Oracle answers no page of a query with ORDER BY and FOR UPDATE" + instead);
            else if (counted || RepositoryBaseRules.isSlice(returned)) {
                out.add("Oracle answers the first page alone of a query with FOR UPDATE" + instead);
            }
        }
        return out;
    }

    /** The query as its count reads it: the order counts nothing, and SQL Server takes none in a subquery. */
    private static String countable(String query) {
        return MyBatisPortRules.withoutOrderBy(withoutLock(query.trim().replaceAll("\\s*;$", "")));
    }

    /** The query as one that only reads: its count takes no lock, and skips no row another transaction holds. */
    private static String withoutLock(String sql) {
        String top = MyBatisPortRules.topLevel(sql);
        int lock = find(LOCK, top, 0);
        String read = lock < 0 ? sql : sql.substring(0, lock).trim();
        StringBuilder out = new StringBuilder();
        int from = 0;
        Matcher hint = LOCK_HINT.matcher(read);
        while (hint.find()) {
            if (!top.startsWith("with", hint.start(1))) continue;
            out.append(read, from, hint.start());
            from = hint.end();
        }
        return out.append(read.substring(from)).toString();
    }

    /** Whether the rows are counted around the query, not from its own FROM on. */
    private static boolean fromOutside(String top) {
        int select = find(SELECT, top, 0);
        return select < 0 || find(FROM, top, select) < 0 || find(WHOLE, top, select) >= 0;
    }

    private static int find(Pattern p, String top, int from) {
        Matcher m = p.matcher(top);
        return m.find(from) ? m.start() : -1;
    }

    /** What the first SELECT's columns are called: "" for a calculated one without a name, null where the text says none. */
    private static List<String> columns(String sql, String top, String table, Collection<String> own) {
        List<String> out = new ArrayList<String>();
        Matcher select = SELECT.matcher(top);
        int end = select.find() ? find(FROM, top, select.end()) : -1;
        int start = end < 0 ? 0 : select.end();
        for (int i = start; i <= end; i++) {
            if (i < end && top.charAt(i) != ',') continue;
            String column = top.substring(start, i).trim();
            Matcher named = NAMED.matcher(column);
            Matcher star = STAR.matcher(column);
            boolean calculated = sql.substring(start, i).trim().endsWith(")") || column.endsWith(" end");
            if (calculated) out.add("");
            else if (star.matches() && isTable(top, table, star.group(1))) out.addAll(own);
            else if (!named.matches()) out.add(null);
            else
                out.add(
                        named.group(1) != null
                                ? named.group(1)
                                : named.group(2) != null ? named.group(2) : named.group(3));
            start = i + 1;
        }
        return out;
    }

    /** Whether the alias - or, without one, the query - is of that table. */
    private static boolean isTable(String top, String table, String alias) {
        String name = "\\b" + Pattern.quote(table);
        if (alias == null || alias.equals(table)) return find(Pattern.compile(name + "\\b"), top, 0) >= 0;
        return find(Pattern.compile(name + "\\s+(?:as\\s+)?" + Pattern.quote(alias) + "\\b"), top, 0) >= 0;
    }

    /**
     * The first column name the query answers twice, or null. table and own are the entity's table and its columns, in
     * lower case: what its star stands for. What another table's star holds is not known here.
     */
    static String twice(String query, String table, Collection<String> own) {
        Set<String> seen = new HashSet<String>();
        for (String column : columns(query, MyBatisPortRules.topLevel(query), table, own)) {
            if (column != null && !column.isEmpty() && !column.equals("null") && !seen.add(column)) return column;
        }
        return null;
    }
}
