package ddd

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.graphql.tester.AutoConfigureHttpGraphQlTester
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.graphql.test.tester.HttpGraphQlTester
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/**
 * The views and the masks in Kotlin: Visitor says @jsonview on its meta line, and the phone in its value object is
 * masked. Every answer keeps to both, REST and GraphQL, with Spring Boot's own Jackson settings.
 */
@SpringBootTest(classes = [KotlinShopApp::class])
@AutoConfigureMockMvc
@AutoConfigureHttpGraphQlTester
class VisitorViewTest {

    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var json: ObjectMapper

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var graphql: HttpGraphQlTester

    private val visitors = "/api/v1/shop/visitor"

    private fun send(request: MockHttpServletRequestBuilder, body: String = ""): JsonNode {
        val response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().response
        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(200)
        return json.readTree(response.contentAsString)
    }

    private fun row(id: Long): Map<String, Any?> =
        jdbc.queryForMap("select * from shop_visitor where visitor_id = ?", id)

    @Test
    @DisplayName("no answer has the pin, each has the rest, and a request writes what its operation reads")
    fun theViewsHold() {
        val body = """{"name":"%s","pin":"%s","desk":"%s","contact":{"phone":"010-1234-5678","mail":"a@b.com"}}"""
        val made = send(post(visitors), body.format("kim", "1111", "d-1"))
        val id = made.path("visitorId").asLong()
        assertThat(row(id)).containsEntry("PIN", "1111").containsEntry("DESK", null)

        val updated = send(put(visitors), body.format("lee", "2222", "d-2").replaceFirst("{", "{\"visitorId\":$id,"))
        assertThat(row(id)).containsEntry("PIN", "1111").containsEntry("DESK", "d-2").containsEntry("NAME", "lee")

        val found = send(post("$visitors/search"), """{"visitorId":$id}""").path("content").get(0)
        for (answer in listOf(made, updated, send(get("$visitors/$id")), found)) {
            assertThat(answer.has("pin")).describedAs(answer.toString()).isFalse()
            assertThat(answer.path("name").asText()).isNotEmpty()
            assertThat(answer.path("contact").path("mail").asText()).isEqualTo("a@b.com")
            assertThat(answer.path("contact").path("phone").asText()).isEqualTo("010-****-5678")
        }

        // The read answer sent back: the masked phone keeps the stored one.
        val sent = send(get("$visitors/$id")) as ObjectNode
        (sent.path("contact") as ObjectNode).put("mail", "c@d.com")
        send(put(visitors), sent.toString())
        assertThat(row(id)).containsEntry("PHONE", "010-1234-5678").containsEntry("MAIL", "c@d.com")
    }

    @Test
    @DisplayName("GraphQL answers the masks too, of the DTO's own field and of the value object's")
    fun graphQlKeepsToTheSame() {
        val id = graphql.document(
            """mutation { createVisitor(input: {name: "kim", pin: "1111", desk: "d", contact: {phone: "010-1234-5678"}})
                { visitorId desk contact { phone } } }"""
        ).execute()
            .path("createVisitor.contact.phone").entity(String::class.java).isEqualTo("010-****-5678")
            .path("createVisitor.desk").valueIsNull()
            .path("createVisitor.visitorId").entity(Long::class.java).get()
        assertThat(row(id)).containsEntry("PIN", "1111").containsEntry("PHONE", "010-1234-5678")

        graphql.document("{ visitor(visitorId: $id) { pin } }").execute().errors()
            .satisfy { errors -> assertThat(errors).isNotEmpty() }

        // Agent.phone is encrypted in its column and masked in the DTO.
        graphql.document(
            """mutation { createAgent(input: {login: "ql${System.nanoTime() % 1000000}", secret: "secret-1",
                phone: "010-1234-5678"}) { agentId phone } }"""
        ).execute().path("createAgent.phone").entity(String::class.java).isEqualTo("010-****-5678")
    }
}
