package io.elasticore.gradle;

import org.gradle.api.provider.Property;

/**
 * The project's table and column names, from a naming dictionary: the registered abbreviation of each word,
 * instead of @table and @column on every entity and field.
 *
 * <pre>
 * elasticore {
 *     naming {
 *         dictionary = 'meta/words.yml'   // words, class words, subject areas
 *         table = '{area}_{words}'        // {words} (the default): no area
 *         unknownWord = 'fail'            // warn, or snake: that name stays as it is without the dictionary
 *         letterCase = 'upper'            // lower (the default)
 *     }
 * }
 * </pre>
 *
 * A name the DSL gives itself (@table, @column) stays. For the 3.0 code over JPA and MyBatis: a MongoDB
 * document keeps the names of its properties, and with {@code output = 'v2'} the block is ignored, with a
 * warning.
 */
public abstract class NamingSpec {

    /** The dictionary, a YAML file; a relative path is the project's. */
    public abstract Property<String> getDictionary();

    /** How a table's name is made: {words}, the entity's name abbreviated, and {area}, its domain's code. */
    public abstract Property<String> getTable();

    /** What a word that is not in the dictionary does: {@code fail} (the default), {@code warn} or {@code snake}. */
    public abstract Property<String> getUnknownWord();

    /** {@code upper} or {@code lower} (the default): how every table and column name is written. */
    public abstract Property<String> getLetterCase();
}
