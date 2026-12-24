package ddd

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import java.util.UUID

/**
 * The members a request sends with their root, over HTTP and JPA in Kotlin (shop: Quote): each entry changes the
 * root's own member it names and is a new one otherwise, whatever key it sends - another quote's line is not reached.
 */
@SpringBootTest(
    classes = [KotlinShopApp::class],
    properties = [
        // The generated schema: Hibernate's own names a column type of Product that H2 does not have.
        "spring.datasource.url=jdbc:h2:mem:kt-quotes;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:db/schema-h2.sql",
    ],
)
@AutoConfigureMockMvc
class QuoteMembersTest {

    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var json: ObjectMapper

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private val quotes = "/api/v1/shop/quote"

    private fun create(path: String, body: String): JsonNode = ok(send(post(path), body))

    private fun update(body: String): MockHttpServletResponse = send(put(quotes), body)

    private fun send(request: org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder, body: String) =
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().response

    private fun ok(response: MockHttpServletResponse): JsonNode {
        assertThat(response.status).`as`(response.contentAsString).isEqualTo(200)
        return json.readTree(response.contentAsString)
    }

    private fun product(price: Int): String {
        val sku = UUID.randomUUID().toString().substring(0, 12)
        return create("/api/v1/shop/product", """{"name":"p $sku","sku":"$sku","price":$price}""").path("productId").asText()
    }

    private fun line(product: String, quantity: Int) =
        """{"productId":"$product","quantity":$quantity,"phone":"010-1234-567$quantity"}"""

    private fun quote(vararg lines: String, rest: String = ""): Long =
        create(quotes, """{"title":"t","lines":[${lines.joinToString(",")}]$rest}""").path("quoteId").asLong()

    private fun lines(quote: Long): List<Map<String, Any?>> =
        jdbc.queryForList("select * from shop_quote_line where quote_quote_id = ? order by line_id", quote)

    private fun labels(quote: Long): List<Map<String, Any?>> =
        jdbc.queryForList("select label_no, text from shop_quote_label where quote_quote_id = ? order by label_no", quote)

    private fun List<Map<String, Any?>>.of(column: String): List<Any?> = map { it[column] }

    @Test
    @DisplayName("an entry with the key of another quote's line does not reach that line")
    fun anothersLineIsNotReached() {
        val p = product(10)
        val mine = quote(line(p, 1))
        val theirs = quote(line(p, 2))
        val before = lines(theirs)
        val taken = before[0]["LINE_ID"]

        ok(update("""{"quoteId":$mine,"lines":[{"lineId":$taken,"productId":"$p","quantity":7}]}"""))
        assertThat(lines(theirs)).isEqualTo(before)
        assertThat(lines(mine).of("QUANTITY")).containsExactly(7)
        assertThat(lines(mine)[0]["LINE_ID"]).isNotEqualTo(taken)

        val created = quote("""{"lineId":$taken,"productId":"$p","quantity":8}""")
        assertThat(lines(theirs)).isEqualTo(before)
        assertThat(lines(created).of("QUANTITY")).containsExactly(8)
    }

    @Test
    @DisplayName("a quote read, its title changed and sent back whole keeps what no request carries")
    fun whatARequestCannotCarryIsKept() {
        val p = product(10)
        val id = quote(line(p, 1), line(p, 2))
        jdbc.update("update shop_quote_line set checked_at = timestamp '2026-01-02 03:04:05' where quote_quote_id = ?", id)
        val before = lines(id)
        jdbc.update("update shop_products set price = 99 where product_id = ?", p)

        val read = ok(mvc.perform(get("$quotes/$id")).andReturn().response) as ObjectNode
        assertThat(read.path("lines").findValuesAsText("phone")).containsExactly("010-****-5671", "010-****-5672")
        ok(update(read.put("title", "changed").toString()))
        assertThat(lines(id)).isEqualTo(before)
    }

    @Test
    @DisplayName("lines are changed in place, taken out and added; an empty list and one line too many are refused")
    fun linesComeAndGo() {
        val p = product(10)
        val id = quote(line(p, 1), line(p, 2))
        val (first, second) = lines(id).of("LINE_ID")

        ok(update("""{"quoteId":$id,"lines":[{"lineId":$second,"quantity":22},{"lineId":$first,"phone":"010-9999-0000"}]}"""))
        assertThat(lines(id).of("LINE_ID")).containsExactly(first, second)
        assertThat(lines(id).of("QUANTITY")).containsExactly(1, 22)
        assertThat(lines(id).of("PHONE")).containsExactly("010-9999-0000", "010-1234-5672")

        // Pointed at another product, a line takes that one's price.
        val dear = product(500)
        ok(update("""{"quoteId":$id,"lines":[{"lineId":$second,"productId":"$dear"},${line(p, 3)}]}"""))
        assertThat(lines(id).of("QUANTITY")).containsExactly(22, 3)
        assertThat(lines(id).of("PRICE").map { (it as Number).toInt() }).containsExactly(500, 10)
        assertThat(lines(id)[0]["LINE_ID"]).isEqualTo(second)

        assertThat(update("""{"quoteId":$id,"lines":[]}""").status).isEqualTo(422)
        val five = listOf("""{"lineId":$second}""", line(p, 1), line(p, 2), line(p, 3), line(p, 4)).joinToString(",")
        assertThat(update("""{"quoteId":$id,"lines":[$five]}""").status).isEqualTo(422)
        assertThat(update("""{"quoteId":$id,"lines":[{"lineId":$second},{"quantity":1}]}""").status).isEqualTo(400)
        assertThat(lines(id)).hasSize(2)
    }

    @Test
    @DisplayName("a key the request gives: the quote's own label is changed, one another has is 409 and nothing is written")
    fun aGivenKey() {
        val t = UUID.randomUUID().toString().substring(0, 6)
        val p = product(10)
        val mine = quote(line(p, 1), rest = ""","labels":[{"labelNo":"$t-1","text":"a"}]""")
        val theirs = quote(line(p, 1), rest = ""","labels":[{"labelNo":"$t-2","text":"b"}]""")
        val others = labels(theirs)

        assertThat(update("""{"quoteId":$mine,"labels":[{"labelNo":"$t-1","text":"x"},{"labelNo":"$t-2","text":"x"}]}""").status)
            .isEqualTo(409)
        assertThat(labels(theirs)).isEqualTo(others)
        assertThat(labels(mine).of("TEXT")).containsExactly("a")
        assertThat(send(post(quotes), """{"lines":[${line(p, 1)}],"labels":[{"labelNo":"$t-2","text":"x"}]}""").status).isEqualTo(409)
        assertThat(labels(theirs)).isEqualTo(others)

        ok(update("""{"quoteId":$mine,"labels":[{"labelNo":"$t-3","text":"c"},{"labelNo":"$t-1","text":"changed"}]}"""))
        assertThat(labels(mine).of("TEXT")).containsExactly("changed", "c")
        ok(update("""{"quoteId":$mine,"labels":[]}"""))
        assertThat(labels(mine)).isEmpty()
    }

    @Test
    @DisplayName("a member's own list goes by the same rules: a checklist's steps keep who did them")
    fun membersOfAMember() {
        val checklists = "/api/v1/shop/checklist"
        val with = { step: String ->
            create(checklists, """{"title":"t","groups":[{"name":"g","steps":[{"name":"$step"}]}]}""").path("checklistId").asLong()
        }
        val mine = with("wash")
        val theirs = with("dry")
        jdbc.update("update shop_checklist_step set done_by = 'kim'")
        val steps = { checklist: Long ->
            jdbc.queryForList(
                "select s.* from shop_checklist_step s join shop_checklist_group g on s.group_id = g.group_id" +
                    " where g.checklist_checklist_id = ? order by s.step_id", checklist)
        }
        val others = steps(theirs)
        val wash = steps(mine)[0]

        ok(send(put(checklists), """{"checklistId":$mine,"groups":[{"groupId":${wash["GROUP_ID"]},"steps":[""" +
            """{"stepId":${others[0]["STEP_ID"]},"name":"taken"},{"stepId":${wash["STEP_ID"]},"name":"rinse"}]}]}"""))
        assertThat(steps(theirs)).isEqualTo(others)
        assertThat(steps(mine).of("NAME")).containsExactly("rinse", "taken")
        assertThat(steps(mine).of("DONE_BY")).containsExactly("kim", null)
        assertThat(steps(mine)[0]["STEP_ID"]).isEqualTo(wash["STEP_ID"])
    }

    @Test
    @DisplayName("a second reference to a line names one of the quote's own, and is no way to write one")
    fun theMainLineIsALineOfTheQuote() {
        val p = product(10)
        val mine = quote(line(p, 1))
        val theirs = quote(line(p, 2))
        val others = lines(theirs)
        val main: () -> Long? = {
            jdbc.queryForObject("select main_line_line_id from shop_quote where quote_id = ?", Long::class.javaObjectType, mine)
        }

        assertThat(update("""{"quoteId":$mine,"mainLineLineId":${others[0]["LINE_ID"]}}""").status).isEqualTo(404)
        assertThat(main()).isNull()
        val own = lines(mine)[0]["LINE_ID"]
        ok(update("""{"quoteId":$mine,"mainLineLineId":$own}"""))
        assertThat(main()).isEqualTo(own)
        ok(update("""{"quoteId":$mine,"mainLine":{"lineId":${others[0]["LINE_ID"]},"quantity":9}}"""))
        assertThat(lines(theirs)).isEqualTo(others)
        assertThat(lines(mine).of("QUANTITY")).containsExactly(1)
    }
}
