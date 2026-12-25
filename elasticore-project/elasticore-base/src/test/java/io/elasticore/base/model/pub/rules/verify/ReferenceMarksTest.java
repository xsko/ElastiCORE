package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The marks of a relation to another root, where it is held by its identity (IdReferences). */
class ReferenceMarksTest {

    private static final String BUYER = String.join(
            "\n",
            "entity:",
            "  Buyer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "  Sale:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      name: string(9) @editable",
            "      buyer: Buyer @ManyToOne",
            "");

    /** A PUT changes the identity where the relation is @editable, and no request sets it where it is @behavior. */
    @Test
    void theIdentityHasTheMarksOfTheRelation() throws Exception {
        String write = "to.creation()::setBuyerId";
        int read;
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", BUYER)) {
            assertTrue(p.file("CrmMapper").contains(write), p.file("CrmMapper"));
            read = p.lines("CrmMapper.java", "to::setBuyerId").size();
        }
        String relation = "buyer: Buyer @ManyToOne";
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "", BUYER.replace(relation, relation + " @editable"))) {
            assertFalse(p.file("CrmMapper").contains(write), p.file("CrmMapper"));
            assertTrue(p.lines("CrmMapper.java", "to::setBuyerId").size() > read);
        }
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "", BUYER.replace(relation, relation + " @behavior"))) {
            // The entity's own to the DTO alone.
            assertFalse(p.file("CrmMapper").contains(write), p.file("CrmMapper"));
            assertEquals(read, p.lines("CrmMapper.java", "to::setBuyerId").size());
        }
    }
}
