package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A row whose key is its owner: whoever is signed in makes their own, and a visitor has no identity to key one by. */
public class OwnerKeyTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Profile:",
            "    meta: entity @root @editable @expose(20) @owner(holder) @access(read=public, create=public, update=owner)",
            "    fields:",
            "      holder: long @id",
            "      text: string(30)",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa",
        "ddd, java, jpa",
        "hexagonal, java, jpa",
        "layered, kotlin, jpa",
        "hexagonal, kotlin, jpa",
        "layered, java, mybatis",
        "layered, kotlin, mybatis",
        "layered, java, mongo",
        "layered, kotlin, mongo"
    })
    @DisplayName("a visitor's create is refused before the row is claimed; a key the database gives asks nobody")
    public void aVisitorIsRefused(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", MODEL)) {
            assertEquals(1, said(p), p.log);
        }
        // The owner beside a generated key: a visitor's row is nobody's, as before.
        String beside = MODEL.replace("holder: long @id", "profileId: long @id @sequence\n      holder: long");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", beside)) {
            assertEquals(0, said(p), p.log);
        }
    }

    private static int said(GeneratedProject p) throws Exception {
        int found = 0;
        for (Map.Entry<String, String> file : p.files().entrySet()) {
            String text = file.getValue();
            // Not the merge base, which holds the same sources.
            if (!file.getKey().endsWith(".java") && !file.getKey().endsWith(".kt")) continue;
            int refused = text.indexOf("NotSignedInException(\"Sign in to create Profile\")");
            if (refused < 0) continue;
            // Before the key is taken from who is signed in.
            assertTrue(refused < text.replace("`as`", "as").indexOf("AccessPolicy.as(currentUser.id()"), text);
            found++;
        }
        return found;
    }
}
