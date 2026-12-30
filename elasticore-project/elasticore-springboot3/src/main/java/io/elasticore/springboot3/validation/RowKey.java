package io.elasticore.springboot3.validation;

import java.util.List;

/** The key of the row an update or a delete is for, asked by the generated services before they look for the row. */
public final class RowKey {

    private static final String CODE = "key.required";
    private static final String NO_ROW = "row.required";

    private RowKey() {}

    /**
     * Refuses a request that does not say which row it is for: a 400 that names the field.
     *
     * @param namesAndValues each field of the key and what the request has for it: {@code "itemId", dto.getItemId()}
     */
    public static void required(Object... namesAndValues) {
        for (int i = 0; i + 1 < namesAndValues.length; i += 2) {
            if (namesAndValues[i + 1] == null) {
                throw new BadRequestException(
                        CODE, "{0} is missing: it says which row is meant", String.valueOf(namesAndValues[i]));
            }
        }
    }

    /** Refuses a batch with a null among its rows: a 400 that says which, counted from 1. */
    public static void rows(List<?> rows) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) == null) {
                throw new BadRequestException(NO_ROW, "Row {0} is null: a batch has a row in every place", i + 1);
            }
        }
    }
}
