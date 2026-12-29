package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The TypeScript client names a field as the JSON of the server does. */
public class ClientNamesTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  Stage:",
            "    meta: enum",
            "    fields:",
            "      name: string(10)",
            "    enum:",
            "      OPEN: Open",
            "      SHUT: Shut",
            "entity:",
            "  Place:",
            "    meta: entity @embeddable",
            "    fields:",
            "      yCode: string(9)",
            "      zip: string(9) @json(zip_code)",
            "  Buyer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      plain: string(9) @search(eq)",
            "      userName: string(9)! @json(\"user_name\") @search(eq)",
            "      nick: string(9) @json(\"nick-name\") @length(min=2, max=9)",
            "      xCode: string(9)! @search(eq)",
            "      xDay: date @search(between)",
            "      stage: Stage @json(state)",
            "      place: Place @embedded",
            "    states:",
            "      stage:",
            "        initial: OPEN",
            "        shut: OPEN -> SHUT",
            "        delete: SHUT",
            "");

    @ParameterizedTest
    @ValueSource(strings = {"3", "4"})
    @DisplayName("in the types, the labels, the checks and the questions of a lifecycle")
    public void asInTheJson(String boot) throws Exception {
        try (GeneratedProject p = GeneratedProject.of("layered", "typescript", "jpa", boot, "", MODEL)) {
            assertEquals(0, p.code, p.log);
            String code = "3".equals(boot) ? "xcode" : "xCode";
            String dto = p.file("BuyerDTO");
            for (String said : new String[] {
                "    user_name: string;",
                "    \"nick-name\"?: string;",
                "    " + code + ": string;",
                "    state?: Stage;",
                "    plain?: string;",
                "    user_name: { label:",
                "    \"nick-name\": { label:",
                "value.user_name == null",
                "errors.user_name = ",
                "String(value[\"nick-name\"]).length < 2",
                "errors[\"nick-name\"] = ",
                "errors." + code + " = ",
                // As the server's fieldErrors name it: by the field of the class.
                "errors.push({ field: \"userName\", code: \"NotNull\"",
            }) has(dto, said);
            assertFalse(dto.contains("value.userName") || dto.contains("userName:"), dto);
            // The class of a search gives no names: its JSON has the fields'.
            String search = p.file("BuyerSrchDTO");
            has(search, "    userName?: string;");
            has(search, "    " + code + "?: string;");
            has(search, "3".equals(boot) ? "xdayFrom?: string;" : "xDayFrom?: string;");
            String api = p.file("BuyerApi");
            has(api, "value.state === Stage.OPEN");
            has(api, "value.state === Stage.SHUT");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"3", "4"})
    @DisplayName("in a value object the API holds itself, too")
    public void inAValueObject(String boot) throws Exception {
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "typescript", "jpa", boot, "", MODEL)) {
            assertEquals(0, p.code, p.log);
            has(p.file("BuyerDTO"), "    place?: Place;");
            String place = p.file("Place");
            has(place, "3".equals(boot) ? "    ycode?: string;" : "    yCode?: string;");
            has(place, "    zip_code?: string;");
        }
    }

    private static void has(String text, String said) {
        assertTrue(text.contains(said), said + " is not in " + text.replaceAll("\\R", "|"));
    }
}
