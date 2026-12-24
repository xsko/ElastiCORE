package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.UpgradeNotes;

/**
 * The methods a 3.0 CoreService calls for its extension service to override, beside {@code beforeSave}:
 * searchCondition (a condition of the application's own on every search, issue 394), shown and shownInList (what a
 * read shows of a row, issue 178). They add nothing, and hand on what they are given.
 *
 * <p>The service templates write them, the same in every store, language and architecture. What depends on the
 * entity is here: the row of a search that answers a DTO of its own, and what elcoreMigrationCheck is told - a
 * service of 3.0 may have a method of one of these names already.
 */
public final class ServiceHooks {

    private ServiceHooks() {}

    /**
     * The template's slot after shownInList, and the names for the migration check.
     *
     * @param conditionType what searchCondition returns in this store, as the language writes it
     */
    public static void vars(SourceCode c, EntitySpec e, String searchResultDto, String conditionType) {
        String entity = e.getName();
        String dto = String.format("%sDTO", entity);
        boolean kotlin = c.syntax() == Syntax.KOTLIN;

        // A search that answers a DTO of its own (@searchResult) has a row that shown does not take.
        c.var("shownInResult", searchResultDto.equals(dto) ? "" : shownInResult(kotlin, entity, searchResultDto));

        note(
                entity,
                "searchCondition",
                method(
                        kotlin,
                        conditionType,
                        "searchCondition",
                        parameter(kotlin, e.searchDtoClassName(), "searchDTO")));
        String row = parameter(kotlin, entity, "row") + ", " + parameter(kotlin, dto, "dto");
        note(entity, "shown", method(kotlin, dto, "shown", row));
        note(entity, "shownInList", method(kotlin, dto, "shownInList", row));
    }

    private static String shownInResult(boolean kotlin, String entity, String result) {
        String signature = method(
                kotlin,
                result,
                "shownInList",
                parameter(kotlin, entity, "row") + ", " + parameter(kotlin, result, "dto"));
        return "\n\n    /** The same for a row of a search, which answers " + result
                + ": as it is, unless it is overridden. */"
                + "\n    " + signature + " {"
                + "\n        return dto" + (kotlin ? "" : ";")
                + "\n    }";
    }

    private static String method(boolean kotlin, String type, String name, String parameters) {
        return kotlin
                ? "protected open fun " + name + "(" + parameters + "): " + type
                : "protected " + type + " " + name + "(" + parameters + ")";
    }

    private static String parameter(boolean kotlin, String type, String name) {
        return kotlin ? name + ": " + type : type + " " + name;
    }

    private static void note(String entity, String method, String signature) {
        UpgradeNotes.record(UpgradeNotes.Kind.SERVICE_HOOK, entity + "#" + method, signature);
    }
}
