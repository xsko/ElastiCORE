package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Collections;
import java.util.List;

/**
 * The comparison behind the "constructor out of date" warning compares what a
 * line passes to the core service, not how the line is written - a user who
 * adds a class body or reformats must not be told their file is stale.
 */
public class ConstructorDriftTest {

    @Test
    public void javaSuperCallsCompareByArguments() {
        assertEquals(
                Collections.singletonList("repository,query,entityManager"),
                java("    S() {\n        super(repository, query, entityManager);\n    }"));
        assertEquals(Collections.singletonList("helper"), java("    S() { super( helper ); }"));
    }

    private static List<String> java(String body) {
        return ClassHead.of("class S extends OrderCoreService {\n" + body + "\n}\n", "S", false).handed;
    }

    @Test
    public void kotlinSupertypeListsCompareByArguments() {
        String generated = "class S(\n) : OrderCoreService(repository, query, entityManager), io.x.OrderUseCase";
        List<String> handed = ClassHead.of(generated, "S", true).handed;
        assertEquals(Collections.singletonList("repository,query,entityManager"), handed);
        assertEquals(handed, ClassHead.of(generated + " {\n    fun a() = 1\n}", "S", true).handed);
    }

    @Test
    public void otherLinesAreNotConstructorCalls() {
        assertEquals(
                Collections.emptyList(),
                java("    private OrderUseCase orderService;\n    Object a() { return super.findAll(); }"));
    }
}
