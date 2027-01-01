package io.elasticore.springboot3.bean;


import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.elasticore.springboot3.domain.Money;
import io.elasticore.springboot3.domain.Quantity;
import io.elasticore.springboot3.entity.EnumCodes;
import io.elasticore.runtime.port.DbmsService;
import io.elasticore.springboot3.dbms.DbmsSqlExecutor;
import io.elasticore.springboot3.dbms.meta.SqlQueryInfo;
import io.elasticore.springboot3.util.ReflectUtils;
import io.elasticore.springboot3.validation.BadRequestException;
import org.apache.commons.jexl3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.io.ResourceLoader;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What a DBMS port does with the SQL its declaration holds, whatever runs it:
 * reads the declaration (the port's YAML, reloaded while it changes in a
 * development checkout), keeps or drops its conditional lines, appends the
 * request's sort, binds the parameters by name, and maps the rows onto the
 * method's return type - a DTO by column label, a map, or one value.
 *
 * Running the SQL is the subclass's: {@link DbTransactionGateway} runs it
 * through JPA's EntityManager, {@link JdbcDbmsGateway} through JDBC, for an
 * application with no JPA - a MyBatis one.
 */
public abstract class SqlPortGateway implements DbmsSqlExecutor {

    private static final Logger logger = LoggerFactory.getLogger(SqlPortGateway.class);

    @Autowired
    private ResourceLoader resourceLoader;

    // The gateway's own, not static: the library outlives the application a DevTools restart replaces.
    private volatile ClassLoader classLoader;

    private static final JexlEngine jexl = new JexlBuilder().create();

    private static ObjectMapper mapper = new ObjectMapper(new YAMLFactory());

    private final Map<String, SqlQueryInfo> sqlQueryInfoMap = new ConcurrentHashMap<>();

    /** What was warned of once: a condition that cannot be read, a data source nobody has. */
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    // ---- what runs the SQL ------------------------------------------------------

    /**
     * The rows a query answers, each as its column labels to its values in
     * the order they were selected: first rows on, max of them at most (every
     * one when max is negative).
     */
    protected abstract List<Map<String, Object>> rows(SqlQueryInfo entry, String sql, Object input, String dataSource,
                                                      int first, int max);

    /** The single number a COUNT query answers. */
    protected abstract long count(String sql, Object input, String dataSource);

    /** Runs an UPDATE, INSERT or DELETE; answers the rows it changed. */
    protected abstract int update(String sql, Object input, String dataSource);

    /** The rows a page's query answers in all. */
    protected long count(SqlQueryInfo entry, String sql, Object input, String dataSource) {
        // No AS before the alias: Oracle takes none for a derived table. And
        // no ORDER BY inside it: SQL Server refuses one there, and a count needs none.
        return count("SELECT COUNT(*) FROM (" + withoutOrderBy(sql) + ") X", input, dataSource);
    }

    /** Runs a declaration's UPDATE, INSERT or DELETE as {@link #update(String, Object, String)} runs SQL. */
    protected int update(SqlQueryInfo entry, String sql, Object input, String dataSource) {
        return update(sql, input, dataSource);
    }

    /**
     * Runs writes in a transaction of the data source: the caller's where it has one there, else one of their own.
     * {@code @Transactional} on this class opens the application's own transaction, which another data source is not in.
     */
    protected int inTransaction(String dataSource, IntSupplier writes) {
        return writes.getAsInt();
    }

    /**
     * What a port runs on whose data source is none of the application's. With one data source it is that one, whatever
     * the port calls it; with several the SQL would run on the wrong database, so it is refused.
     */
    protected <D> D unknown(String dataSource, Map<String, D> known, D onlyOne) {
        Set<D> different = Collections.newSetFromMap(new IdentityHashMap<>());
        different.addAll(known.values());
        String names = String.join(", ", new TreeSet<>(known.keySet()));
        if (different.size() > 1) {
            throw new IllegalStateException("A DBMS port names the data source '" + dataSource
                    + "', and the application has none of that name. It has: " + names);
        }
        if (warned.add("data source " + dataSource)) {
            logger.warn(
                    "A DBMS port names the data source '{}', which the application does not have: it runs on the only"
                            + " one there is ({})",
                    dataSource,
                    names);
        }
        return onlyOne;
    }

    /**
     * Executes a query and returns the results as a list.
     * 
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/query to execute
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @return a list of results mapped to the specified output type
     * @throws IOException if an I/O error occurs during execution
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     * @throws IllegalAccessException if the method cannot be accessed
     */
    @Override
    @Transactional(readOnly = true)
    public <I, O> List<O> inqueryList(DbmsService dbmsSvcMeta, String methodName, I input, Class<O> outputType) throws IOException, InvocationTargetException, NoSuchMethodException, IllegalAccessException {
        String processId = dbmsSvcMeta.id() + "." + methodName;
        String datasource = dbmsSvcMeta.datasource();
        return executeQuery(dbmsSvcMeta, methodName, input, outputType, datasource);
    }


    /**
     * Executes a paginated query and returns the results as a Page.
     * 
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/query to execute
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @param pageable the pagination information
     * @return a Page containing the results and pagination metadata
     * @throws IOException if an I/O error occurs during execution
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     * @throws IllegalAccessException if the method cannot be accessed
     */
    @Override
    @Transactional(readOnly = true)
    public <I, O> Page<O> inqueryPage(DbmsService dbmsSvcMeta, String methodName, I input, Class<O> outputType, Pageable pageable) throws IOException, InvocationTargetException, NoSuchMethodException, IllegalAccessException {
        String processId = dbmsSvcMeta.id() + "." + methodName;
        String datasource = dbmsSvcMeta.datasource();
        return executePagedQuery(dbmsSvcMeta, methodName, input, outputType, pageable, datasource, true);
    }


    /**
     * Executes a query and returns the first result or null if no results found.
     * 
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/query to execute
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @return the first result mapped to the specified output type, or null if no results
     * @throws IOException if an I/O error occurs during execution
     * @throws NoSuchMethodException if the specified method cannot be found
     * @throws IllegalAccessException if the method cannot be accessed
     * @throws InvocationTargetException if the underlying method throws an exception
     */
    @Override
    @Transactional(readOnly = true)
    public <I, O> O inqueryFirst(DbmsService dbmsSvcMeta, String methodName, I input, Class<O> outputType) throws IOException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        String processId = dbmsSvcMeta.id() + "." + methodName;
        String datasource = dbmsSvcMeta.datasource();
        Pageable pageable = PageRequest.of(0, 1);
        Page<O> page = executePagedQuery(dbmsSvcMeta, methodName, input, outputType, pageable, datasource, false);

        // Not stream().findFirst(): that throws on a null element - a SUM over no rows.
        List<O> content = page.getContent();
        return content.isEmpty() ? null : content.get(0);
    }

    /** The word a statement starts with, or the one its WITH leads to. */
    private static final Pattern VERB =
            Pattern.compile("(?:with\\b.*?\\b)?(select|insert|update|delete|merge|replace)\\b", Pattern.DOTALL);

    /** A write that answers rows: PostgreSQL's and MariaDB's RETURNING, SQL Server's OUTPUT. */
    private static final Pattern ANSWERS_ROWS =
            Pattern.compile("\\breturning\\b|\\boutput\\s+(?:inserted|deleted|\\$action)\\b");

    @Override
    public Statement statement(DbmsService dbmsSvcMeta, String methodName) throws IOException {
        SqlQueryInfo entry = findSqlQueryInfo(dbmsSvcMeta, methodName);
        return entry == null || entry.getSql() == null ? Statement.UNKNOWN : statementOf(entry.getSql());
    }

    /** What the SQL does, as the generator reads it (PortStatements.writes). */
    static Statement statementOf(String sql) {
        String top = topLevel(sql).trim();
        Matcher first = VERB.matcher(top);
        if (!first.lookingAt()) return Statement.UNKNOWN;
        if ("select".equals(first.group(1))) return Statement.QUERY;
        return ANSWERS_ROWS.matcher(top).find() ? Statement.UNKNOWN : Statement.WRITE;
    }

    /**
     * Executes an update, insert, or delete operation.
     *
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/operation to execute
     * @param input the input parameters for the operation
     * @return the number of rows affected by the operation
     * @throws IOException if an I/O error occurs during execution
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     */
    @Transactional
    public int executeUpdate(DbmsService dbmsSvcMeta, String methodName, Object input) throws IOException, InvocationTargetException, NoSuchMethodException {
        String dataSource = dbmsSvcMeta.datasource();
        SqlQueryInfo entry = findSqlQueryInfo(dbmsSvcMeta, methodName);
        if (entry == null) {
            throw new RuntimeException("Process ID not found: " + dbmsSvcMeta.id() + "." + methodName);
        }
        String processedQuery = processConditionalQuery(entry.getSql(), input);
        return inTransaction(dataSource, () -> update(entry, processedQuery, input, dataSource));
    }

    /**
     * Executes an update, insert, or delete operation once per element of the input list, all of them in one
     * transaction: written whole, or not at all.
     *
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/operation to execute
     * @param inputList the list of parameter source objects, one per execution
     * @return the total number of rows affected by all executions
     * @throws IOException if an I/O error occurs during execution
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     */
    @Override
    @Transactional
    public int executeBatchUpdate(DbmsService dbmsSvcMeta, String methodName, List<?> inputList)
            throws IOException, InvocationTargetException, NoSuchMethodException {
        if (inputList == null || inputList.isEmpty()) return 0;

        String dataSource = dbmsSvcMeta.datasource();
        SqlQueryInfo entry = findSqlQueryInfo(dbmsSvcMeta, methodName);
        if (entry == null) {
            throw new RuntimeException("Process ID not found: " + dbmsSvcMeta.id() + "." + methodName);
        }
        return inTransaction(dataSource, () -> updateEach(entry, inputList, dataSource));
    }

    /** Runs the statement for each element that is not null; answers the rows they changed. */
    protected int updateEach(SqlQueryInfo entry, List<?> inputList, String dataSource) {
        int total = 0;
        for (Object item : inputList) {
            if (item == null) continue;
            total += update(entry, processConditionalQuery(entry.getSql(), item), item, dataSource);
        }
        return total;
    }

    /**
     * Extracts sort code from the input object.
     * Supports various formats including sortCode, sortColumn fields and methods.
     * 
     * @param input the input object that may contain sorting information
     * @return the sort code string, or null if no sorting information found
     */
    protected String extractSortCode(Object input) {
        return sortCodeOf(input);
    }

    /** The sort code an input carries (sortCode, or sortColumn and sortAscending), or null. */
    static String sortCodeOf(Object input) {
        if (input == null) return null;

        Object sortCode = sortValue(input, "sortCode");
        if (sortCode != null) return sortCode.toString();

        Object sortColumn = sortValue(input, "sortColumn");
        if (sortColumn != null && !sortColumn.toString().isBlank()) {
            // A direction that is not given is ascending.
            boolean descending = "false".equalsIgnoreCase(String.valueOf(sortValue(input, "sortAscending")));
            return sortColumn + (descending ? "-" : "+");
        }

        return sortCodeOf(sortOf(input));
    }

    /** What a map holds under the name, or the object's getter answers; null where there is none. */
    private static Object sortValue(Object input, String name) {
        if (input instanceof Map<?, ?> map) return map.get(name);
        try {
            return input.getClass()
                    .getMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1))
                    .invoke(input);
        } catch (ReflectiveOperationException | RuntimeException none) {
            return null;
        }
    }

    /**
     * The Sort a call carries besides a sort code: a Pageable it is, or one of
     * its values by name (a port method's Pageable parameter) - or a Sort there.
     */
    static org.springframework.data.domain.Sort sortOf(Object input) {
        if (input instanceof Pageable pageable) return pageable.getSort();
        if (input instanceof org.springframework.data.domain.Sort sort) return sort;
        if (input instanceof Map<?, ?> map) {
            for (Object value : map.values()) {
                if (value instanceof Pageable pageable && pageable.getSort().isSorted()) return pageable.getSort();
                if (value instanceof org.springframework.data.domain.Sort sort) return sort;
            }
        }
        return null;
    }

    /**
     * A Sort as a sort code: each property and its direction, "lastName-,id+".
     * The properties are the SQL's column names or labels, and are checked
     * term by term as a sort code is.
     */
    static String sortCodeOf(org.springframework.data.domain.Sort sort) {
        if (sort == null || sort.isUnsorted()) return null;
        StringJoiner code = new StringJoiner(",");
        for (org.springframework.data.domain.Sort.Order order : sort) {
            code.add(order.getProperty() + (order.isAscending() ? "+" : "-"));
        }
        return code.toString();
    }

    /**
     * Appends an ORDER BY clause to the SQL query based on sort information from input.
     *
     * @param sql the original SQL query
     * @param input the input object containing sort information
     * @return the SQL query with ORDER BY clause appended, or original SQL if no sort info
     */
    private String appendSortClause(String sql, Object input) {
        String orderByClause = toOrderByClause(extractSortCode(input));
        if (orderByClause.isEmpty()) return sql;

        return withSort(sql, orderByClause);
    }

    /** LIMIT, OFFSET or FETCH as a keyword - not a :named parameter or a qualified column. */
    private static final Pattern PAGE_START = Pattern.compile("(?<![:.])\\b(limit|offset|fetch)\\b");

    /**
     * The SQL ordered by the requested terms. Where the SQL has an ORDER BY of its own - the
     * last at its top level, outside parentheses, quotes and comments - the requested terms go
     * first and its own stay after them as tie breakers. Where it has none, the clause goes
     * before a top-level LIMIT, OFFSET or FETCH, or at the end when there is none.
     *
     * @param sql the SQL after its conditional lines are applied
     * @param terms the checked body of an ORDER BY clause ("name DESC, id ASC")
     */
    static String withSort(String sql, String terms) {
        String top = topLevel(sql);
        Matcher own = ORDER_BY.matcher(top);
        int end = -1;
        while (own.find()) end = own.end();
        if (end >= 0) return sql.substring(0, end) + " " + terms + "," + sql.substring(end);

        Matcher pages = PAGE_START.matcher(top);
        if (pages.find()) {
            int at = pages.start();
            return sql.substring(0, at) + "ORDER BY " + terms + " " + sql.substring(at);
        }
        return sql + " ORDER BY " + terms;
    }


    /**
     * One term of a sort code: a column name, optionally qualified (o.created_at), and an
     * optional direction - '+' ascending, '-' descending, ascending when left out.
     * The quantifiers are possessive: a backtracking group loop recurses once per repetition
     * in java.util.regex, and a long "a.a.a..." term would overflow the stack.
     */
    private static final Pattern SORT_TERM = Pattern.compile(
            "([\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*+(?:\\.[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*+)*+)\\s*+([+-]?)");

    /**
     * Far longer than column names are in practice (an identifier is 63 to 128 characters at
     * most, depending on the database); the cap keeps the check cheap whatever the request says.
     */
    private static final int MAX_SORT_TERM = 256;

    /** More columns than any screen sorts by; a request with more is not a sort. */
    private static final int MAX_SORT_TERMS = 32;

    /** 32 full-length terms and their commas; a longer sort code is refused before it is split. */
    private static final int MAX_SORT_CODE = MAX_SORT_TERMS * (MAX_SORT_TERM + 1);

    /**
     * Turns a sort code into the body of an ORDER BY clause: "title+,name-" -> "title ASC, name DESC".
     * The sort code usually comes straight from a request and is written into the SQL text, so a
     * term that is not a plain column name with an optional direction is refused, never passed on.
     *
     * @param sortCode the sort code, may be null or blank
     * @return the ORDER BY body, or an empty string when there is nothing to sort by
     * @throws BadRequestException if a term is anything but a column name and a direction,
     *                             or there are more than 32 terms, or the sort code is longer
     *                             than 32 terms can be
     */
    static String toOrderByClause(String sortCode) {
        if (sortCode == null || sortCode.isBlank()) return "";
        if (sortCode.length() > MAX_SORT_CODE)
            throw new BadRequestException("Sort code too long: more than " + MAX_SORT_CODE + " characters");

        StringJoiner clause = new StringJoiner(", ");
        int terms = 0;
        for (String term : sortCode.split(",")) {
            term = term.trim();
            if (term.isEmpty()) continue;
            if (++terms > MAX_SORT_TERMS)
                throw new BadRequestException("Too many sort terms: more than " + MAX_SORT_TERMS);

            Matcher matcher = SORT_TERM.matcher(term);
            if (term.length() > MAX_SORT_TERM || !matcher.matches())
                throw new BadRequestException("Invalid sort term: " + abbreviate(term));
            clause.add(matcher.group(1) + ("-".equals(matcher.group(2)) ? " DESC" : " ASC"));
        }
        return clause.toString();
    }

    /**
     * The refused term as the error repeats it: at most 40 characters, a surrogate pair never
     * cut in half, and control, line-separator and invisible format characters - a CR/LF that
     * would fake a log line, a right-to-left override that would reorder it - shown as '?'.
     */
    private static String abbreviate(String term) {
        return io.elasticore.springboot3.validation.Refusals.shown(term);
    }


    /**
     * Executes a query using DBMS service metadata and returns results as a list.
     * 
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/query to execute
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @param dataSource the name of the datasource to use
     * @return a list of results mapped to the specified output type
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     * @throws IllegalAccessException if the method cannot be accessed
     * @throws IOException if an I/O error occurs during execution
     */
    @Transactional(readOnly = true)
    public <I, O> List<O> executeQuery(DbmsService dbmsSvcMeta, String methodName, I input, Class<O> outputType, String dataSource) throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, IOException {

            //ProcessConfig config = loadProcessConfig("process");
            //ProcessEntry entry = config.getProcessById(processId);
            //ProcessEntry entry = getProcessEntry(processId);
            SqlQueryInfo entry = findSqlQueryInfo(dbmsSvcMeta,methodName);

            return executeQuery(entry, input, outputType, dataSource);
    }

    /**
     * Executes a paginated query using SqlQueryInfo metadata and returns results as a Page.
     *
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param entry the SQL query information containing the query definition
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @param dataSource the name of the datasource to use
     * @param pageable the pagination information
     * @param checkTotalCount whether to calculate the total count for pagination
     * @return a Page containing the results and pagination metadata
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     */
    public <I, O> Page<O> executePageQuery(SqlQueryInfo entry, I input, Class<O> outputType, String dataSource, Pageable pageable, boolean checkTotalCount) throws InvocationTargetException, NoSuchMethodException {
        if (entry == null) {
            throw new RuntimeException("Process ID not found");
        }
        String processedQuery = processConditionalQuery(entry.getSql(), input);
        return page(entry, processedQuery, input, outputType, dataSource, pageable, checkTotalCount);
    }

    private static final Pattern ORDER_BY = Pattern.compile("\\border\\s+by\\b");
    private static final Pattern PAGES = Pattern.compile("\\b(limit|offset|fetch)\\b");

    /**
     * A query without its own last ORDER BY - the last at its top level,
     * outside parentheses, quotes and comments - for counting its rows. One
     * that a LIMIT, OFFSET or FETCH follows stays: it says which rows there
     * are, and SQL Server takes it in a derived table.
     */
    static String withoutOrderBy(String sql) {
        String top = topLevel(sql);
        Matcher m = ORDER_BY.matcher(top);
        int at = -1;
        while (m.find()) at = m.start();
        if (at < 0 || PAGES.matcher(top.substring(at)).find()) return sql;
        return sql.substring(0, at);
    }

    /** The SQL in lower case with the text in parentheses, quotes and comments blanked out, each at its place. */
    static String topLevel(String sql) {
        // Char by char, so each stays at its place: String.toLowerCase may lengthen the text
        // (a dotted capital I becomes two chars) and shift every index after it.
        char[] out = blanked(sql, true).toCharArray();
        for (int i = 0; i < out.length; i++) out[i] = Character.toLowerCase(out[i]);
        return new String(out);
    }

    /** The SQL with the text in quotes and comments blanked out, and in parentheses where asked, each at its place. */
    private static String blanked(String sql, boolean parentheses) {
        char[] out = sql.toCharArray();
        int depth = 0;
        for (int i = 0; i < out.length; i++) {
            char ch = out[i];
            int end = -1;
            if (ch == '\'' || ch == '"') {
                end = i + 1;
                while (end < out.length && out[end] != ch) end++;
            } else if (ch == '-' && i + 1 < out.length && out[i + 1] == '-') {
                end = i;
                while (end < out.length && out[end] != '\n') end++;
            } else if (ch == '/' && i + 1 < out.length && out[i + 1] == '*') {
                end = sql.indexOf("*/", i + 2);
                end = end < 0 ? out.length : end + 1;
            }
            if (end >= 0) {
                for (int j = i; j <= end && j < out.length; j++) if (out[j] != '\n') out[j] = ' ';
                i = end;
                continue;
            }
            if (!parentheses) continue;
            if (ch == '(') depth++;
            if (depth > 0 && ch != '\n') out[i] = ' ';
            if (ch == ')') depth--;
        }
        return new String(out);
    }

    /** One page of a query's rows, mapped, and how many there are in all when asked. */
    private <I, O> Page<O> page(SqlQueryInfo entry, String processedQuery, I input, Class<O> outputType, String dataSource,
                                Pageable pageable, boolean checkTotalCount) {
        int totalRows = 0;
        if (checkTotalCount) {
            totalRows = (int) count(entry, processedQuery, input, dataSource);
        }
        List<Map<String, Object>> resultList = rows(entry, processedQuery, input, dataSource,
                (int) pageable.getOffset(), pageable.getPageSize());
        if (!checkTotalCount && resultList != null) {
            totalRows = resultList.size();
        }
        return new PageImpl<>(map(resultList, outputType), pageable, totalRows);
    }

    @SuppressWarnings("unchecked")
    private <O> List<O> map(List<Map<String, Object>> resultList, Class<O> outputType) {
        if (Map.class.isAssignableFrom(outputType)) {
            return (List<O>) resultList.stream()
                    .map(this::convertRowToCamelCaseMap)
                    .collect(Collectors.toList());
        }
        return resultList.stream()
                .map(row -> convertRowToDto(row, outputType))
                .collect(Collectors.toList());
    }

    /**
     * Executes a query using SqlQueryInfo metadata and returns results as a list.
     *
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param entry the SQL query information containing the query definition
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @param dataSource the name of the datasource to use
     * @return a list of results mapped to the specified output type
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     */
    public <I, O> List<O> executeQuery(SqlQueryInfo entry, I input, Class<O> outputType, String dataSource) throws InvocationTargetException, NoSuchMethodException {
        if (entry == null) {
            throw new RuntimeException("Process ID not found");
        }
        String processedQuery = processConditionalQuery(entry.getSql(), input);
        return map(rows(entry, processedQuery, input, dataSource, 0, -1), outputType);
    }

    /**
     * Executes a paginated query using DBMS service metadata.
     * This method provides pagination support with optional total count calculation.
     *
     * @param <I> the input parameter type
     * @param <O> the output result type
     * @param dbmsSvcMeta the DBMS service metadata configuration
     * @param methodName the name of the method/query to execute
     * @param input the input parameters for the query
     * @param outputType the class of the expected output type
     * @param pageable the pagination information
     * @param dataSource the name of the datasource to use
     * @param checkTotalCount whether to calculate the total count for pagination
     * @return a Page containing the results and pagination metadata
     * @throws IOException if an I/O error occurs during execution
     * @throws RuntimeException if a runtime error occurs
     * @throws InvocationTargetException if the underlying method throws an exception
     * @throws NoSuchMethodException if the specified method cannot be found
     */
    @Transactional(readOnly = true)
    public <I, O> Page<O> executePagedQuery(DbmsService dbmsSvcMeta, String methodName, I input, Class<O> outputType, Pageable pageable, String dataSource, boolean checkTotalCount) throws IOException, RuntimeException, InvocationTargetException, NoSuchMethodException {
        SqlQueryInfo entry = findSqlQueryInfo(dbmsSvcMeta, methodName);
        if (entry == null) {
            throw new RuntimeException("Process ID not found: " + dbmsSvcMeta.id() + "." + methodName);
        }
        String processedQuery = processConditionalQuery(entry.getSql(), input);
        return page(entry, processedQuery, input, outputType, dataSource, pageable, checkTotalCount);
    }


    /**
     * Checks if a string is a valid Java identifier.
     * 
     * @param str the string to validate
     * @return true if the string is a valid Java identifier, false otherwise
     */
    public static boolean isValidJavaIdentifier(String str) {
        return str.matches("[a-zA-Z_$][a-zA-Z\\d_$]*");
    }

    /**
     * Processes conditional query logic and parameter substitution.
     * Handles template variables and conditional blocks.
     * 
     * @param query the SQL query template with conditional logic
     * @param input the input object containing parameters and conditions
     * @return the processed SQL query with conditions evaluated and parameters substituted
     */
    protected String processConditionalQuery(String query, Object input) {
        int chk1 = query.indexOf("${");
        int chk2 = query.indexOf("/* if");

        if(chk1>0) {
            NamelessArguments.refuse(input, query, REPLACED);
            try {
                query = replaceQueryParameters(query, input);
            }catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        if(chk2<0) {
            return query;
        }


        StringBuilder processedQuery = new StringBuilder();

        // The blocks open at this line, innermost first: whether each one's lines are
        // kept - its own condition and every one around it. A block inside a block
        // closes at its own if-end, and a conditional line inside a block is read as
        // one outside it is.
        Deque<Boolean> blocks = new ArrayDeque<Boolean>();
        for (String line : query.split("\n", -1)) {
            boolean keeping = blocks.isEmpty() || blocks.peek();
            if (!blocks.isEmpty() && isBlockEnd(line)) {
                blocks.pop();
                continue;
            }

            Matcher matcher = CONDITION.matcher(line);
            if (matcher.find()) {
                boolean conditionMet = keeping && conditionMet(matcher.group(1).trim(), input);
                if (line.trim().indexOf("/*") == 0) {
                    blocks.push(conditionMet);
                } else if (conditionMet) {
                    processedQuery
                            .append(stripTrailing(line.substring(0, matcher.start())))
                            .append("\n");
                }
                continue;
            }
            if (keeping) processedQuery.append(line).append("\n");
        }

        //return processedQuery.toString().trim();
        // apply sort
        return appendSortClause(processedQuery.toString(), input);

    }

    /** A conditional line's mark: /* if:name *&#47; or /* if:expression *&#47;. */
    private static final Pattern CONDITION = Pattern.compile("/\\* if:(.*?) \\*/");

    /** The line that closes a block: a comment that names if-end. */
    static boolean isBlockEnd(String line) {
        return line.indexOf("/*") >= 0 && line.indexOf("if-end") > 0;
    }

    private static final Pattern REPLACED = Pattern.compile("\\$\\{(\\w+)}");
    private static final Pattern NAME = Pattern.compile("^(\\w+)$");
    private static final Pattern INPUT = Pattern.compile("\\binput\\.(\\w+)");

    /** Whether a line or block is kept: a name with a value, or a JEXL expression that holds. */
    private boolean conditionMet(String condition, Object input) {
        if (!isValidJavaIdentifier(condition)) {
            NamelessArguments.refuse(input, condition, INPUT);
            return evaluateCondition(condition, input);
        }
        NamelessArguments.refuse(input, condition, NAME);
        if (input instanceof Map) {
            return PortRows.present(((Map<?, ?>) input).get(condition));
        }
        return hasValue(input, condition);
    }

    private static String stripTrailing(String text) {
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }

    /**
     * Evaluates a JEXL condition expression against the input object. A value that was not given makes it false; so
     * does an expression that cannot be read - a name the input does not have, a typo - and that one is warned of
     * once, for the line it leaves out may be the filter of the query.
     *
     * @param condition the JEXL expression to evaluate
     * @param input the input object to use as context for evaluation
     * @return true if the condition evaluates to true, false otherwise
     */
    private boolean evaluateCondition(String condition, Object input) {
        try {
            JexlContext context = new MapContext();
            context.set("input", input);
            Object holds = jexl.createExpression(condition).evaluate(context);
            if (holds instanceof Boolean met) return met;
            if (holds != null)
                warnOfCondition(condition, "it answers a " + holds.getClass().getSimpleName() + ", not true or false");
        } catch (Exception e) {
            // A null in arithmetic or in && is a value that was not given.
            if (!(e.getCause() instanceof ArithmeticException)) warnOfCondition(condition, e.getMessage());
        }
        return false;
    }

    private void warnOfCondition(String condition, String reason) {
        if (warned.add("condition " + condition)) {
            logger.warn(
                    "The condition of a DBMS port is taken as false, and the lines it is on are left out: {} ({})",
                    condition,
                    reason);
        }
    }

    /**
     * Checks if an input object has a non-null, non-empty value for the specified parameter.
     * 
     * @param input the input object to check
     * @param paramName the name of the parameter to check
     * @return true if the parameter has a value, false otherwise
     */
    private boolean hasValue(Object input, String paramName) {
        try {
            String getterMethod = "get" + Character.toUpperCase(paramName.charAt(0)) + paramName.substring(1);
            Method method = input.getClass().getMethod(getterMethod);
            return PortRows.present(method.invoke(input));
        } catch (Exception e) {
            return false;
        }
    }

    /** A row as a map of camel-case column labels to its values. */
    protected Map<String, Object> convertRowToCamelCaseMap(Map<String, Object> row) {
        Map<String, Object> map = new LinkedHashMap<>();
        row.forEach((label, value) -> map.put(toCamelCase(label), plain(value)));
        return map;
    }

    /**
     * A value without a class of the driver's: a long text or long bytes whole where it is a locator, and a moment of SQL
     * Server's as a Timestamp, as the other databases answer theirs. Any other value as it is.
     */
    static Object plain(Object value) {
        if (value != null && DateTimes.SQL_SERVER.equals(value.getClass().getName())) {
            return java.sql.Timestamp.from((java.time.Instant) DateTimes.as(value, java.time.Instant.class));
        }
        try {
            if (value instanceof java.sql.Clob clob) return clob.getSubString(1, Math.toIntExact(clob.length()));
            if (value instanceof java.sql.Blob blob) return blob.getBytes(1, Math.toIntExact(blob.length()));
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Reading a long column failed", e);
        }
        return value;
    }

    /**
     * A port method that answers one value - {@code long countX()}, a name, a total -
     * gets the row's first column. It used to be instantiated as a DTO
     * ({@code new Long()}), which failed every call.
     */
    static boolean isSingleValue(Class<?> type) {
        return type.isPrimitive()
                || Number.class.isAssignableFrom(type)
                || type == String.class
                || type == Boolean.class
                || type == Character.class
                || java.time.temporal.Temporal.class.isAssignableFrom(type)
                || java.util.Date.class.isAssignableFrom(type)
                || type == byte[].class
                || type == Money.class
                || type == Quantity.class
                || type.isEnum();
    }

    @SuppressWarnings("unchecked")
    protected <O> O convertRowToDto(Map<String, Object> row, Class<O> outputType) {
        return rowToDto(row, outputType);
    }

    /** A row as the type a port method answers: its first column for one value, a DTO by column label otherwise. */
    @SuppressWarnings("unchecked")
    static <O> O rowToDto(Map<String, Object> row, Class<O> outputType) {
        if (isSingleValue(outputType)) {
            if (row.isEmpty()) return null;
            return (O) convertValue(row.values().iterator().next(), outputType);
        }
        // SELECT u FROM User u, for a port that answers User: the row is the entity.
        if (row.size() == 1 && outputType.isInstance(row.values().iterator().next())) {
            return (O) row.values().iterator().next();
        }
        try {
            O dto = outputType.getDeclaredConstructor().newInstance();
            for (Map.Entry<String, Object> element : row.entrySet()) {
                String colName = element.getKey();
                String fieldName = toCamelCase(colName);
                Field field = ReflectUtils.getField(outputType, fieldName);
                if(field==null) field = ReflectUtils.getField(outputType, colName);
                if (field != null) {
                    Object value = element.getValue();
                    Object convertedValue = convertValue(value, field.getType());
                    field.set(dto, convertedValue);
                }
            }
            return dto;
        } catch (Exception e) {
            throw new RuntimeException("Failed to map tuple to DTO: " + outputType.getSimpleName(), e);
        }
    }

    /**
     * A column read as an enum, the reverse of how a condition writes one ({@link #bound}): its @db code, a text
     * or a number. For an enum without one a number is the ordinal, and a text what its fromCode(String) answers
     * (in Kotlin on the companion), or the constant of that name.
     */
    static Object toEnum(Object value, Class<?> enumType) {
        Object[] constants = enumType.getEnumConstants();
        if (EnumCodes.has(enumType)) {
            Object coded;
            try {
                coded = EnumCodes.constant(enumType, value);
            } catch (IllegalArgumentException unknown) {
                coded = null;
            }
            if (coded != null) return coded;
            if (value instanceof Number && EnumCodes.numeric(enumType))
                throw new IllegalArgumentException("No " + enumType.getName() + " has the code " + value);
        }
        if (value instanceof Number num) {
            int ordinal = num.intValue();
            if (ordinal >= 0 && ordinal < constants.length) return constants[ordinal];
            throw new IllegalArgumentException("No " + enumType.getName() + " at ordinal " + ordinal);
        }
        String text = value.toString().trim();
        Object byCode = fromCode(enumType, text);
        if (byCode != null) return byCode;
        for (Object constant : constants) {
            if (((Enum<?>) constant).name().equals(text)) return constant;
        }
        throw new IllegalArgumentException("No " + enumType.getName() + " has the code or the name " + text);
    }

    /** What the enum's fromCode(String) answers for the text, or null when it has none or knows no such code. */
    private static Object fromCode(Class<?> enumType, String text) {
        try {
            Method m = enumType.getMethod("fromCode", String.class);
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) return m.invoke(null, text);
        } catch (NoSuchMethodException e) {
            // A Kotlin enum keeps it on the companion.
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
        try {
            Object companion = enumType.getField("Companion").get(null);
            return companion.getClass().getMethod("fromCode", String.class).invoke(companion, text);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    static Object convertValue(Object value, Class<?> targetType) {
        if (value == null) return null;

        Class<?> sourceType = value.getClass();

        if (targetType.isAssignableFrom(sourceType)) {
            return value;
        }

        // Number
        if (value instanceof Number num) {
            if (targetType == Long.class || targetType == long.class) return num.longValue();
            if (targetType == Integer.class || targetType == int.class) return num.intValue();
            if (targetType == Double.class || targetType == double.class) return num.doubleValue();
            if (targetType == Float.class || targetType == float.class) return num.floatValue();
            if (targetType == Short.class || targetType == short.class) return num.shortValue();
            if (targetType == Byte.class || targetType == byte.class) return num.byteValue();
            if (targetType == java.math.BigDecimal.class) return new java.math.BigDecimal(num.toString());
            if (targetType == java.math.BigInteger.class) return new java.math.BigDecimal(num.toString()).toBigInteger();
            if (targetType == Money.class) return Money.of(new java.math.BigDecimal(num.toString()));
            if (targetType == Quantity.class) {
                return Quantity.of(new java.math.BigDecimal(num.toString()).intValueExact());
            }
        }

        // A long text or long bytes, which Hibernate answers as the driver's locator: its toString() is no text.
        if ((value instanceof java.sql.Clob && targetType == String.class)
                || (value instanceof java.sql.Blob && targetType == byte[].class)) {
            return plain(value);
        }

        // Boolean
        if (targetType == Boolean.class || targetType == boolean.class) {
            if (value instanceof Boolean b) return b;
            if (value instanceof String s) return Boolean.parseBoolean(s);
            if (value instanceof Number n) return n.intValue() != 0;
        }

        Object dateOrTime = DateTimes.as(value, targetType);
        if (dateOrTime != null) {
            return dateOrTime;
        }

        // A one-letter column (CHAR(1), a code) read into a char
        if (targetType == Character.class || targetType == char.class) {
            if (value instanceof Character c) return c;
            String text = value.toString();
            if (text.length() == 1) return text.charAt(0);
        }

        if (targetType == String.class) {
            return value.toString();
        }

        if (targetType.isEnum()) {
            return toEnum(value, targetType);
        }

        throw new IllegalArgumentException(
                "Cannot convert value of type " + sourceType.getName() + " to " + targetType.getName()
        );
    }



    private String replaceQueryParameters(String sql, Object input) throws NoSuchMethodException, InvocationTargetException, IllegalAccessException {
        Pattern pattern = Pattern.compile("\\$\\{(\\w+)}");
        Matcher matcher = pattern.matcher(sql);
        StringBuffer result = new StringBuffer();

        while (matcher.find()) {
            String paramName = matcher.group(1);
            Object value;

            if (input instanceof Map) {
                value = ((Map<?, ?>) input).get(paramName);
            } else {
                String getterMethod = "get" + Character.toUpperCase(paramName.charAt(0)) + paramName.substring(1);
                Method method = input.getClass().getMethod(getterMethod);
                value = method.invoke(input);
            }

            matcher.appendReplacement(result, Matcher.quoteReplacement(value != null ? value.toString() : ""));
        }

        matcher.appendTail(result);
        return result.toString();
    }

    /**
     * The values of the named parameters a statement holds (:name), read
     * from the input by name - a map's entry, or a getter's value - in the
     * order they appear. A colon in a quoted text or a comment names none:
     * 'HH24:MI' is a format.
     */
    protected Map<String, Object> parameters(String sql, Object input) {
        Map<String, Object> values = new LinkedHashMap<>();
        Pattern pattern = Pattern.compile("(?<!:):(\\w+)");
        String code = blanked(sql, false);
        NamelessArguments.refuse(input, code, pattern);
        Matcher matcher = pattern.matcher(code);
        while (matcher.find()) {
            String paramName = matcher.group(1);
            Object value = null;
            if (input instanceof Map) {
                value = ((Map<?, ?>) input).get(paramName);
            } else if (input != null) {
                try {
                    String getterMethod = "get" + Character.toUpperCase(paramName.charAt(0)) + paramName.substring(1);
                    Method method = input.getClass().getMethod(getterMethod);
                    value = method.invoke(input);
                } catch (NoSuchMethodException re) {
                    if (warned.add(
                            "parameter " + paramName + " of " + input.getClass().getName())) {
                        logger.warn(
                                "The SQL of a DBMS port asks for :{}, and {} has no getter for it: NULL is bound",
                                paramName,
                                input.getClass().getName());
                    }
                } catch (IllegalAccessException iae) {
                    // left unbound, as before
                    continue;
                } catch (InvocationTargetException ite) {
                    throw new IllegalStateException("Reading parameter " + paramName + " failed", ite.getCause());
                }
            }
            values.put(paramName, value);
        }
        return values;
    }

    /**
     * A value as a native statement binds it: a constant of an enum with a @db code as that code, which is what its
     * column holds, and each of a list's or an array's. A driver or Hibernate given the constant binds its ordinal, so
     * a condition found nothing and an update wrote 0 into a column of codes. JPQL takes the constant itself.
     */
    static Object bound(Object value) {
        if (value instanceof Enum<?> constant) {
            return EnumCodes.has(constant.getDeclaringClass()) ? EnumCodes.stored(constant) : value;
        }
        if (value instanceof java.util.Collection<?> all) {
            if (all.stream().noneMatch(one -> one instanceof Enum<?>)) return value;
            List<Object> out = new ArrayList<>(all.size());
            for (Object one : all) out.add(bound(one));
            return out;
        }
        if (value instanceof Enum<?>[] all) {
            Object[] out = new Object[all.length];
            for (int i = 0; i < all.length; i++) out[i] = bound(all[i]);
            return out;
        }
        return value;
    }

    private static String getProjectRootDirectory() {
        try {
            Path currentPath = Paths.get("").toAbsolutePath();
            return currentPath.normalize().toString();
        } catch (Exception e) {
            throw new RuntimeException("Failed to determine project root directory", e);
        }
    }


    private ClassLoader getMainClassLoader() {
        if(classLoader!=null)
            return classLoader;

        for (StackTraceElement element : Thread.currentThread().getStackTrace()) {
            try {
                Class<?> cls = Class.forName(element.getClassName());
                if (cls.isAnnotationPresent(SpringBootApplication.class)) {
                    classLoader = cls.getClassLoader();
                    break;
                }
            } catch (ClassNotFoundException e) {
            }

        }
        if(classLoader==null) {
            classLoader = getClass().getClassLoader();
        }
        return classLoader;
    }

    private String getNativeSqlId(String sqlSourcePath, String portSvcName, String methodName) {
        String id = sqlSourcePath+"!"+portSvcName+"."+methodName;
        return id;
    }

    private String getNativeSqlId(DbmsService dbmsSvcMeta, String methodName) {
        String idWithDomain = dbmsSvcMeta.id(); // with domain id;
        int p = idWithDomain.indexOf(".");

        String portSvcName = idWithDomain.substring(p+1);
        String id = dbmsSvcMeta.sqlSource()+"!"+portSvcName+"."+methodName;
        return id;
    }

    private String getBooleanStr(Object val, String defaultVal) {

        if(val instanceof String) {
            if("true".equals(val)) {
                return "true";
            }else if("false".equals(val)) {
                return "false";
            }
        }
        if(val instanceof Boolean) {
            Boolean b = (Boolean) val;
            if(Boolean.FALSE.equals(b)) {
                return "false";
            }else {
                return "true";
            }
        }

        return defaultVal;
    }

    private void setSqlQueryInfo(String sqlSourcePath, String portSvcName, Map<String, Map> values,long lastModifiedTime) {

        Map<String, Map> methods =  values.get("methods");
        methods.forEach((methodName, value) -> {

            String sqlTxt = (String) value.get("query");
            String nativeQuery = getBooleanStr(value.get("nativeQuery") , "true");

            String id = getNativeSqlId(sqlSourcePath, portSvcName, methodName);
            String ref = (String) value.get("ref");


            SqlQueryInfo q = new SqlQueryInfo();
            q.setId(id);
            q.setSql(sqlTxt);
            q.setNativeQuery(nativeQuery);
            q.setLastModifiedTime(lastModifiedTime);
            q.setRef(ref);

            sqlQueryInfoMap.put(id,q);
        });

    }

    private File findProjectRoot(File startDir) {
        File current = startDir;

        while (current != null) {
            String name = current.getName();

            // Maven: target/classes
            // Gradle: build/classes
            // IntelliJ: out/production/classes
            if ("target".equals(name) || "build".equals(name)) {
                File projectRoot = current.getParentFile();
                if (projectRoot != null &&
                        new File(projectRoot, "src/main/resources").isDirectory()) {
                    return projectRoot;
                }
            }

            if ("production".equals(name) &&
                    current.getParentFile() != null &&
                    "out".equals(current.getParentFile().getName())) {
                File projectRoot = current.getParentFile().getParentFile();
                if (projectRoot != null &&
                        new File(projectRoot, "src/main/resources").isDirectory()) {
                    return projectRoot;
                }
            }

            current = current.getParentFile();
        }
        return null;
    }

    /** The SQL a port's method runs: its own, or that of the method its ref names. Null when there is no such method. */
    protected SqlQueryInfo findSqlQueryInfo(DbmsService dbmsSvcMeta, String methodName) throws IOException {
        SqlQueryInfo found = declared(dbmsSvcMeta, methodName);
        Set<String> followed = new LinkedHashSet<>();
        followed.add(methodName);
        while (found != null && found.getRef() != null && !found.getRef().isEmpty()) {
            String ref = found.getRef();
            if (!followed.add(ref)) {
                throw new IllegalStateException("The ref of " + dbmsSvcMeta.id() + "." + methodName
                        + " goes round and names no SQL: " + String.join(" -> ", followed) + " -> " + ref);
            }
            found = declared(dbmsSvcMeta, ref);
            if (found == null) {
                throw new IllegalStateException("The ref of " + dbmsSvcMeta.id() + "." + methodName + " is " + ref
                        + ", and the port has no method of that name");
            }
        }
        return found;
    }

    /** The method as the port's file declares it. The file is read once, and in a development checkout when it changed. */
    private SqlQueryInfo declared(DbmsService dbmsSvcMeta, String methodName) throws IOException {
        String sqlSourcePath = dbmsSvcMeta.sqlSource();
        String sqlId = getNativeSqlId(dbmsSvcMeta, methodName);

        File devSrcFile = developmentSource(sqlSourcePath);
        long lastModifiedTime = devSrcFile == null ? -1 : devSrcFile.lastModified();

        SqlQueryInfo read = sqlQueryInfoMap.get(sqlId);
        if (read != null && read.getLastModifiedTime() == lastModifiedTime) {
            return read;
        }

        try (InputStream is = devSrcFile != null
                ? new FileInputStream(devSrcFile)
                : getMainClassLoader().getResourceAsStream(sqlSourcePath)) {
            if (is == null) {
                throw new FileNotFoundException("resource not found in JAR: " + sqlSourcePath);
            }
            logger.debug("Port:SqlSource: {}", devSrcFile != null ? devSrcFile : sqlSourcePath);
            Map<String, Map> map = mapper.readValue(is, LinkedHashMap.class);
            Map<String, Map> port = map.get("port");
            port.forEach((portSvcName, value) -> setSqlQueryInfo(sqlSourcePath, portSvcName, value, lastModifiedTime));
        }
        read = sqlQueryInfoMap.get(sqlId);
        return read != null && read.getLastModifiedTime() == lastModifiedTime ? read : null;
    }

    /** The file in the sources of a development checkout; null in a jar, taken apart or not. */
    private File developmentSource(String sqlSourcePath) {
        URL classesUrl = getMainClassLoader().getResource(".");
        File projectRoot = classesUrl == null ? null : findProjectRoot(new File(classesUrl.getFile()));
        if (projectRoot == null) return null;
        File source = new File(projectRoot.getAbsolutePath() + "/src/main/resources/" + sqlSourcePath);
        return source.isFile() ? source : null;
    }


    static String toCamelCase(String columnName) {
        if (columnName == null) {
            throw new IllegalStateException("A column of a JPQL query has no name to fill a field by: name each one,"
                    + " SELECT u.id AS id, u.name AS name FROM ...");
        }
        String[] parts = columnName.split("_");
        StringBuilder camelCaseString = new StringBuilder(parts[0].toLowerCase());
        for (int i = 1; i < parts.length; i++) {
            camelCaseString.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1).toLowerCase());
        }
        return camelCaseString.toString();
    }
}
