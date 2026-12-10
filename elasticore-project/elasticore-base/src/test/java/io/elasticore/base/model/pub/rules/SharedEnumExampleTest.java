package io.elasticore.base.model.pub.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A field typed with another domain's enum documents itself like one of its own domain's. */
public class SharedEnumExampleTest {

    private static EnumSpec indicator(String label) {
        return new EnumSpec("Indicator").constant("YES", "Y", label).constant("NO", "N", "NO")
                .pkg("enumeration", "com.acme.common.enums");
    }

    @Test
    public void aSharedEnumGivesTheFieldItsExample() {
        EntitySpec menu = new EntitySpec("MenuDTO").domain("account", "Account")
                .pkg("dto", "com.acme.account.dto")
                .field("isFavoritable", "Indicator");
        menu.documentEnum(indicator("YES"));
        String out = RuleCatalog.standard().engineFor("jpa-springboot")
                .templateSet(SourceCode.TemplateSet.COMPATIBLE).run(menu, "dto").render();
        assertTrue(out.contains("example=\"YES: Y YES | NO: N NO\""), out);
    }

    /** env.yml enumInputByName: the 3.0 code's example says the names are read too; 2.x's stays as it was. */
    @Test
    public void anEnumReadByNameSaysSoInTheExample() {
        for (SourceCode.TemplateSet set :
                new SourceCode.TemplateSet[] {SourceCode.TemplateSet.V3, SourceCode.TemplateSet.COMPATIBLE}) {
            EntitySpec menu = new EntitySpec("MenuDTO")
                    .domain("account", "Account")
                    .pkg("dto", "com.acme.account.dto")
                    .field("isFavoritable", "Indicator");
            EnumSpec indicator = indicator("YES")
                    .addField(field("code"))
                    .addField(field("label"))
                    .jsonField("code")
                    .inputByName(true);
            menu.documentEnum(indicator);
            String out = RuleCatalog.standard()
                    .engineFor("jpa-springboot")
                    .templateSet(set)
                    .run(menu, "dto")
                    .render();
            boolean v3 = set == SourceCode.TemplateSet.V3;
            assertEquals(v3, out.contains("example=\"Y: YES | N: NO (the constant names are read too)\""), out);
            assertEquals(!v3, out.contains("example=\"Y: YES | N: NO\""), out);
        }
    }

    private static io.elasticore.base.model.entity.Field field(String name) {
        return new io.elasticore.base.model.loader.module.AbstractModelLoader() {
            io.elasticore.base.model.entity.Field parse() {
                return parseFieldLine(name, "string(10)", null);
            }
        }.parse();
    }

    @Test
    public void theDomainsOwnEnumWinsASharedName() {
        EntitySpec menu = new EntitySpec("MenuDTO").domain("account", "Account");
        menu.documentEnum(indicator("mine"));
        menu.documentEnum(indicator("theirs"));
        assertEquals("mine", menu.enumSpec("Indicator").constants().get(0).values().get(1));
        assertFalse(menu.isKnownEnum("Indicator"), "documenting an enum does not make it the domain's own");
    }
}
