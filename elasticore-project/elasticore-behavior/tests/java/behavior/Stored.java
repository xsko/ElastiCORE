package behavior;

import java.util.List;
import java.util.Map;

/**
 * What is in the store itself, past the API: a password in plain text answers 200 as well.
 *
 * <p>Read by the names of the DSL, whatever the store calls them: the entity's table or collection, and the fields.
 */
public interface Stored {

    /** The row of a table or collection, by its key: field name -> value. Null when there is none. */
    Map<String, Object> row(String table, String keyField, Object key);

    /** The value a row or a document keeps under a name the model gives itself: {@code @column(LEVEL_CD)}. */
    Object named(String table, String keyField, Object key, String name);

    /**
     * Has the indexes of a table or collection made. The schema of a database holds them; MongoDB's are the application's to
     * ask for (env guide: auto-index-creation, off by default), as this does for the ones the document's class declares.
     */
    default void makeIndexes(String table) {}

    /**
     * Changes a field of a row past the API, as another program would, or a part of a value object the row holds, as
     * code of the application's own would: day.rank.
     */
    void set(String table, String keyField, Object key, String part, Object value);

    /** The entries of a list of value objects a row holds: a table of their own, or a part of the document. */
    List<Map<String, Object>> valuesOf(String table, String keyField, Object key, String list);

    /** The lines of an order, in the order of their keys. */
    List<Map<String, Object>> linesOf(Object orderId);

    /** The steps of a plan, in the order of their keys. */
    List<Map<String, Object>> stepsOf(Object planNo);

    /** One member of a root, by its key: a row of its own table, or a document in the root's list. Null when there is none. */
    Map<String, Object> memberOf(String rootTable, Object rootKey, String list, String table, String keyField, Object key);
}
