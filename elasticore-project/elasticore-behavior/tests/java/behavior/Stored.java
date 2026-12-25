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

    /** The lines of an order, in the order of their keys. */
    List<Map<String, Object>> linesOf(Object orderId);

    /** The steps of a plan, in the order of their keys. */
    List<Map<String, Object>> stepsOf(Object planNo);

    /** One member of a root, by its key: a row of its own table, or a document in the root's list. Null when there is none. */
    Map<String, Object> memberOf(String rootTable, Object rootKey, String list, String table, String keyField, Object key);
}
