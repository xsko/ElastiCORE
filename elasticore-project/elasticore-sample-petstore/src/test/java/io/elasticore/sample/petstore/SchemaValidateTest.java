package io.elasticore.sample.petstore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The schema the generator wrote (db/schema-h2.sql, elasticore { ddl }) is
 * the one Hibernate maps: the tables are made from it rather than by
 * ddl-auto, and Hibernate starts with ddl-auto=validate - which fails on a
 * missing table, column or sequence, or a column of another type. Then the
 * shop works on it: the catalog is read and the demo accounts were written.
 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:petstore-validate;DB_CLOSE_DELAY=-1",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.jpa.defer-datasource-initialization=false",
            "spring.sql.init.mode=always",
            "spring.sql.init.schema-locations=classpath:db/schema-h2.sql",
            "spring.sql.init.data-locations=classpath:data.sql"
        })
@AutoConfigureMockMvc
@org.springframework.context.annotation.Import({
    IntegrityKindCheck.class,
    LikeSearchCheck.class,
    WordsSearchCheck.class,
    GroupBySummaryCheck.class,
    EnumKeyRowsCheck.class,
    EnumKeyCheck.class,
    PagedNativeQueryCheck.class,
    NativeRowCheck.class
})
class SchemaValidateTest {

    @Autowired MockMvc mvc;
    @Autowired IntegrityKindCheck integrity;
    @Autowired LikeSearchCheck like;
    @Autowired WordsSearchCheck words;
    @Autowired GroupBySummaryCheck summary;
    @Autowired EnumKeyRowsCheck enumKeys;
    @Autowired PagedNativeQueryCheck paged;
    @Autowired NativeRowCheck nativeRow;

    @Autowired
    EnumKeyCheck keyed;

    /** Rows keyed by a constant are made, read one and several at a time, asked by the constant, referred to and deleted. */
    @Test
    void rowsKeyedByAConstant() {
        keyed.liveByTheirCodes();
    }

    /** The rows keyed by an enumeration's number, as before 3.1, take its code by the statements the build says. */
    @Test
    void rowsKeyedByANumberTakeTheirCodes() {
        enumKeys.takeTheirCodes();
        enumKeys.takeCodesOfEveryType();
    }

    /** A summary per customer from one grouped query: conditional counts and a sum, a having, an order by alias (issue 529). */
    @Test
    void aGroupedQuerySummarizesEachCustomersOrders() {
        summary.summarizesEachCustomersOrders();
    }

    /** An average of whole numbers keeps its fraction (issue 529). */
    @Test
    void aGroupedAverageOfWholeNumbersKeepsItsFraction() {
        summary.averagesWholeNumbersWithTheirFraction();
    }

    /** The SUM of an INT column past Integer.MAX_VALUE is a Long (issue 529). */
    @Test
    void aSumOfWholeNumbersPastIntegerMaxValueIsALong() {
        summary.sumsWholeNumbersPastIntegerMaxValue();
    }

    /** A page of the application's own SQL, and the count the build wrote for it. */
    @Test
    void aPagedNativeQueryIsCounted() {
        paged.answersEachPageAndTheCount();
    }

    /** What the build warns of in such a query is what this database refuses. */
    @Test
    void whatTheBuildWarnsOfInAPagedQueryIsRefused() {
        paged.whatTheBuildWarnsOfIsRefused();
    }

    /** One search box over several fields (issue 182). */
    @Test
    void aWordsSearchFindsEveryWordInAnyField() throws Exception {
        words.findsEveryWordInAnyField(mvc);
    }

    /** A date, a moment and a long value of SQL of the application's own. */
    @Test
    void aRowOfTheApplicationsOwnSqlIsRead() throws Exception {
        nativeRow.isReadByAPort();
    }

    /** CHECK, UNIQUE and FOREIGN KEY each answered as their kind (issue 167). */
    @Test
    void eachIntegrityRuleIsAnsweredAsItsKind() {
        integrity.eachRuleIsAnsweredAsItsKind();
    }

    /** A % or _ in a like search is a character (issue 159). */
    @Test
    void aLikeSearchFindsTheValueAsWritten() throws Exception {
        like.searchesTheValueAsWritten(mvc);
    }

    @Test
    void hibernateValidatesTheGeneratedSchemaAndTheShopRunsOnIt() throws Exception {
        mvc.perform(post("/api/petstore/category/search").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(5)));
        mvc.perform(post("/api/petstore/customer/signin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"user\",\"password\":\"user\"}"))
                .andExpect(status().isOk());
    }
}
