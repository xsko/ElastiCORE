package io.elasticore.springboot3.graphql;

import io.elasticore.springboot3.graphql.fixture.DeclaredSearch;
import io.elasticore.springboot3.graphql.fixture.InheritedSearch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue 483: the search DTO of an entity that inherits a relation and an embedded value holds them with the
 * model's types, an entity and an embeddable, while its DTO holds their DTOs. The input types of both would be
 * named BadgeInput and SpotInput, and the schema step refused the build. A search-input property whose input
 * type would clash is left out, and said; one that clashes with nothing is written as before.
 */
class GraphQlSearchInputTest {

    private static final List<Class<?>> INHERITED =
            Collections.<Class<?>>singletonList(InheritedSearch.ClientGraphQlController.class);

    @Test
    void aSearchInputLeavesOutWhatWouldClashAndSaysSo() throws Exception {
        PrintStream out = System.out;
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        Map<String, String> files;
        try {
            System.setOut(new PrintStream(said, true, "UTF-8"));
            files = GraphQlSchemaWriter.schemas(INHERITED);
        } finally {
            System.setOut(out);
        }

        String crm = files.get("crm");
        assertThat(crm)
                .contains("clients(search: ClientSrchInput): [Client]")
                .contains("input ClientSrchInput {\n  name: String\n}")
                // The DTO's inputs are the DTOs' own, as before.
                .contains("input ClientInput {\n  clientId: Long\n  badge: BadgeInput\n  spot: SpotInput\n}")
                .contains("input BadgeInput {\n  badgeId: String\n  title: String\n}")
                .contains("input SpotInput {\n  city: String\n}");
        assertThat(new String(said.toByteArray(), StandardCharsets.UTF_8))
                .contains("[elcoreGraphQl] ClientSrchDTO.badge is not in the GraphQL search input: its input type would"
                        + " clash with BadgeInput of " + InheritedSearch.BadgeDTO.class.getName())
                .contains("ClientSrchDTO.spot is not in the GraphQL search input")
                .contains("ClientSrchDTO.badges is not in the GraphQL search input")
                .doesNotContain("ClientSrchDTO.name");
    }

    @Test
    void theSchemaBuilds(@TempDir File resources) throws Exception {
        assertThat(GraphQlSchemaWriter.write(resources, INHERITED)).isEmpty();
    }

    /** A relation a declared search DTO keeps under @search, whose input name no other class takes: as before. */
    @Test
    void aSearchInputKeepsWhatClashesWithNothing() {
        Map<String, String> files = GraphQlSchemaWriter.schemas(
                Collections.<Class<?>>singletonList(DeclaredSearch.OrderGraphQlController.class));

        assertThat(files.get("sales"))
                .contains("orders(search: OrderSrchInput): [Order]")
                .contains("\ninput OrderSrchInput {\n  note: String\n  customer: CustomerInput\n}\n")
                .contains("\ninput CustomerInput {\n  customerId: String\n  name: String\n}\n")
                .contains("\ninput OrderInput {\n  orderId: Long\n  customerId: String\n}\n");
    }
}
