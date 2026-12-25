package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A text no answer shows in full - masked, left out of the JSON, without the read view, taken out of the DTO - is not
 * searched by a pattern nobody asked for: the search derived for it is an equality, under the property it had. What
 * {@code @search} says is what the developer asked for, and a text an answer shows searches as before.
 */
public class HiddenValueSearchTest {

    private static final String MASK =
            "    annotations:\n      mask: \"@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)\"\n";

    private static String fields(String key) {
        return String.join(
                "\n",
                "    fields:",
                "      " + key + ": long @id @sequence",
                "      name:    string(50)",
                "      phone:   string(20) @env:mask",
                "      ignored: string(20) @jsonignore",
                "      viewed:  string(20) @view(cu)",
                "      dropped: string(20)",
                "      bare:    string(20) @env:mask @search",
                "      like:    string(20) @env:mask @search(like)",
                "");
    }

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Contact:",
            "    meta: entity @root @editable @expose(20) @table(contacts)",
            fields("contactId"),
            // The same through the loader's own conditions, which an entity's @dto brings.
            "  Lead:",
            "    meta: entity @root @editable @expose(20) @dto @jsonview",
            fields("leadId"),
            // One parent's field, masked in the DTO of one child alone.
            "  Base:",
            "    meta: entity @abstract",
            "    fields:",
            "      tel: string(20)",
            "  Shown:",
            "    meta: entity @root @editable @expose(20) @extend(Base)",
            "    fields:",
            "      shownId: long @id @sequence",
            "  Masked:",
            "    meta: entity @root @editable @expose(20) @extend(Base)",
            "    fields:",
            "      maskedId: long @id @sequence",
            "  ShownToo:",
            "    meta: entity @root @editable @expose(20) @extend(Base)",
            "    fields:",
            "      shownTooId: long @id @sequence",
            // The search answers with a DTO that leaves the memo out, a read with one that has it.
            "  Post:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      postId: long @id @sequence",
            "      memo:   string(50)",
            "      secret: string(50) @jsonignore",
            "dto:",
            "  ContactDTO:",
            "    meta: dto @template(Contact)",
            "    fields:",
            "      dropped: --",
            "  MaskedDTO:",
            "    meta: dto @template(Masked)",
            "    fields:",
            "      tel: string(20) @env:mask",
            "  PostRowDTO:",
            "    meta: dto @searchResult(entity=Post)",
            "    fields:",
            "      memo: --",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mybatis",
        "hexagonal,kotlin,mybatis",
        "ddd,java,mongo",
        "hexagonal,java,mongo",
        "hexagonal,kotlin,mongo",
        "layered,kotlin,mongo"
    })
    public void whatNoAnswerShowsIsSearchedByTheWholeValueAlone(String architecture, String language, String mode)
            throws Exception {
        try (GuardedModel m = new GuardedModel().domain("shop", mode, MASK, MODEL)) {
            m.generated(architecture, language);
            Map<String, String> contact = new LinkedHashMap<String, String>();
            contact.put("name", "pattern");
            contact.put("phone", "whole");
            contact.put("ignored", "whole");
            // Without @jsonview a @view says nothing: the value is answered.
            contact.put("viewed", "pattern");
            contact.put("dropped", "whole");
            contact.put("bare", "pattern");
            contact.put("like", "contains");
            assertEquals(contact, searches(m, mode, "Contact", contact.keySet()));

            Map<String, String> lead = new LinkedHashMap<String, String>(contact);
            lead.put("viewed", "whole");
            lead.put("dropped", "pattern");
            assertEquals(lead, searches(m, mode, "Lead", lead.keySet()));

            List<String> tel = Arrays.asList("tel");
            assertEquals("{tel=pattern}", searches(m, mode, "Shown", tel).toString());
            assertEquals("{tel=whole}", searches(m, mode, "Masked", tel).toString());
            assertEquals("{tel=pattern}", searches(m, mode, "ShownToo", tel).toString());

            assertEquals(
                    "{memo=pattern, secret=whole}",
                    searches(m, mode, "Post", Arrays.asList("memo", "secret")).toString());
            // The property is there as it was, and its description says what it does.
            String dto = m.file("ContactSrchDTO");
            assertTrue(m.names("ContactSrchDTO").containsAll(contact.keySet()), dto);
            assertTrue(dto.contains("Field equals value. field:phone"), dto);
        }
    }

    /** How the generated query compares each property: the whole value, a pattern when it has a %, or a part of it. */
    private static Map<String, String> searches(GuardedModel m, String mode, String entity, Iterable<String> properties)
            throws Exception {
        String code;
        if ("mybatis".equals(mode)) {
            code = m.named(entity + "Repository.xml");
        } else if ("mongo".equals(mode)) {
            code = m.file(entity + "Repository");
        } else {
            String mapper = m.file("ShopMapper");
            int from = mapper.indexOf("toSpec(" + entity + "SrchDTO");
            if (from < 0) from = mapper.indexOf("toSpec(searchDTO: " + entity + "SrchDTO");
            assertTrue(from >= 0, mapper);
            code = mapper.substring(from, mapper.indexOf("return sp", from));
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String p : properties) out.put(p, how(code, mode, p));
        return out;
    }

    private static String how(String code, String mode, String p) {
        String cap = Character.toUpperCase(p.charAt(0)) + p.substring(1);
        if ("mybatis".equals(mode)) {
            String line = line(code, "<if test=\"[^\"]*\\bs\\." + p + "\\b");
            if (line.contains("startsWith('%')")) return "pattern";
            return line.contains("LIKE") ? "contains" : line.contains("= #{s." + p) ? "whole" : line;
        }
        if ("mongo".equals(mode)) {
            String line = line(code, "Criteria\\.where\\(\"" + p + "\"\\)");
            if (line.contains("MongoText.like(")) return "pattern";
            return line.contains("MongoText.match(")
                    ? "contains"
                    : line.contains(".is(") || line.contains("`is`(") ? "whole" : line;
        }
        if (Pattern.compile("setSpec\\(sp, \"" + p + "\", searchDTO[!?]*\\.(get" + cap + "\\(\\)|" + p + "\\b)")
                .matcher(code)
                .find()) {
            return "pattern";
        }
        String line = line(code, "\"" + p + "\"\\)");
        return line.contains("like(") ? "contains" : line.contains(".equal(") ? "whole" : line;
    }

    private static String line(String code, String pattern) {
        for (String l : code.split("\n")) {
            Matcher m = Pattern.compile(pattern).matcher(l);
            if (m.find()) return l.trim();
        }
        return "no line has " + pattern;
    }
}
