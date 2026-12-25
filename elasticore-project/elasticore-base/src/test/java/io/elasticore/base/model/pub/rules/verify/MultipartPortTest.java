package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the build says and writes of a port that sends multipart/form-data. */
public class MultipartPortTest {

    private static String port(String name, String contentType, String... params) {
        return "      " + name + ":\n        meta: method @HttpEndpoint(url=\"/x\", method=\"POST\", contentType=\""
                + contentType + "\")\n        params:\n          " + String.join("\n          ", params)
                + "\n        return: string\n";
    }

    private static final String MODEL = String.join(
                    "\n",
                    "entity:",
                    "  Place:",
                    "    meta: entity @embeddable",
                    "    fields:",
                    "      city: string(20) @json(town)",
                    "  Store:",
                    "    meta: entity @root @dto",
                    "    fields:",
                    "      storeId: long @id @sequence",
                    "      home: Place @embedded",
                    "dto:",
                    "  ParcelDTO:",
                    "    meta: dto",
                    "    fields:",
                    "      title: string(20) @json(title)",
                    "      renamed: string(20) @json(other_name)",
                    "      kept: string(20) @json(kept_name) @jsonignore",
                    "      home: Place",
                    "port:",
                    "  Mail:",
                    "    meta: http @url(\"http://localhost:1\")",
                    "    methods:")
            + "\n"
            + port("parts", "multipart/form-data", "body: ParcelDTO @body")
            + port("value", "Multipart/Form-Data", "note: string", "body: Place @body")
            + port("part", "multipart/form-data", "data: ParcelDTO @contentType(\"application/json\")")
            + port("form", "application/x-www-form-urlencoded", "body: ParcelDTO @body")
            + port("json", "application/json", "body: ParcelDTO @body")
            + port("file", "multipart/form-data", "file: org.springframework.core.io.FileSystemResource");

    @ParameterizedTest
    @CsvSource({"hexagonal, java, jpa", "layered, kotlin, jpa", "ddd, kotlin, mybatis", "layered, java, mongo"})
    @DisplayName("a part is named after the field, and a field the JSON names otherwise is said")
    public void aPartIsNamedAfterTheField(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", MODEL)) {
            assertTrue(
                    p.log.contains(
                            "crm.Mail.parts sends ParcelDTO as multipart/form-data, where the part is called renamed:"
                                    + " @json(other_name) names it in JSON and in a form"),
                    p.log);
            assertTrue(
                    p.log.contains("crm.Mail.value sends Place as multipart/form-data, where the part is called city"));
            // Not of a field that is sent nowhere or named alike, a part that is JSON, a form, or a file.
            assertEquals(3, p.log.split("where the part is called", -1).length, p.log);
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("@contentType is written where the language has a parameter's annotation")
    public void aPartWithATypeOfItsOwn(String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", MODEL)) {
            String annotation = "@MultipartContentType(\"application/json\") ";
            assertTrue(
                    p.file("Mail")
                            .contains(
                                    "kotlin".equals(language)
                                            ? "fun part(" + annotation + "data: ParcelDTO)"
                                            : "part(" + annotation + "ParcelDTO data)"),
                    p.file("Mail"));
        }
    }
}
