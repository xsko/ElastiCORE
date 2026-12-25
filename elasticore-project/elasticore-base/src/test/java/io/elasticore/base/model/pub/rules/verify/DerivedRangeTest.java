package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The range an {@code @expose} search gives a date by its type: for one an answer shows, under its own name or another's
 * ({@code @ref}), and where the model says {@code between} itself. The search DTO, the mapper or the repository, the XML and
 * the search information agree on the properties.
 */
public class DerivedRangeTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Staff:",
            "    meta: entity @root @expose(20) @access(*=public)",
            "    fields:",
            "      staffId: long @id @sequence",
            "      name: string(20)",
            "      joined: date",
            "      moved: datetime",
            "      birth: date",
            "      ended: datetime",
            "      paused: date @search(between)",
            "dto:",
            "  StaffDTO:",
            "    meta: dto @template(Staff)",
            "    fields:",
            "      movedAt: datetime @ref(moved)",
            "      moved: --",
            "      birth: --",
            "      ended: --",
            "      paused: --",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa",
        "hexagonal, kotlin, jpa",
        "layered, java, mybatis",
        "ddd, kotlin, mybatis",
        "layered, kotlin, mongo",
        "hexagonal, java, mongo"
    })
    @DisplayName("a date no answer shows is searched by its value, any other by its range")
    public void aRangeForWhatAnAnswerShows(String architecture, String language, String mode) throws Exception {
        Pattern range = Pattern.compile("(?i)\\b(?:s\\.|get)?(joined|moved|birth|ended|paused)(?:From|To)\\b");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", MODEL)) {
            String extension = language.equals("kotlin") ? ".kt" : ".java";
            Set<String> found = new TreeSet<String>();
            for (Map.Entry<String, String> file : p.files().entrySet()) {
                // The guides beside the blueprint have examples of their own.
                if (file.getKey().endsWith(".md")) continue;
                Matcher m = range.matcher(file.getValue());
                while (m.find()) found.add(m.group(1).toLowerCase(java.util.Locale.ROOT));
            }
            assertEquals("[joined, moved, paused]", found.toString());
            String search = p.named("StaffSrchDTO" + extension);
            assertTrue(
                    Pattern.compile("(?:LocalDate birth;|var birth: \\S*LocalDate\\?)")
                            .matcher(search)
                            .find(),
                    search);
        }
    }
}
