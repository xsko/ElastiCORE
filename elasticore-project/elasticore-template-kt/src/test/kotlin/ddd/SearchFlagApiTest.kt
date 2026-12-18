package ddd

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.util.UUID

/**
 * `@searchFlag` over JPA, in Kotlin: the category's `topLevel` (isNull on its parent, a many-to-one whose key the
 * row holds) and `childless` (isEmpty on its sub-categories) - true asks the condition, false its pair, absent
 * nothing.
 */
@SpringBootTest(classes = [KotlinShopApp::class])
@AutoConfigureMockMvc
class SearchFlagApiTest {

    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var json: ObjectMapper

    private val categories = "/api/v1/shop/category"

    private fun create(body: String): Long {
        val response = mvc.perform(post(categories).contentType(MediaType.APPLICATION_JSON).content(body))
            .andReturn().response
        assertThat(response.status).`as`(response.contentAsString).isEqualTo(200)
        return json.readTree(response.contentAsString).path("catId").asLong()
    }

    /** The names of the categories the search finds. */
    private fun found(search: String): List<String> {
        val response = mvc.perform(post("$categories/search").contentType(MediaType.APPLICATION_JSON).content(search))
            .andReturn().response
        assertThat(response.status).`as`(response.contentAsString).isEqualTo(200)
        // Each row's own name: a row also carries its parent and sub-categories, with names of their own.
        return json.readTree(response.contentAsString).path("content").map { it.path("name").asText() }
    }

    @Test
    @DisplayName("topLevel and childless: true asks the condition, false its pair, absent nothing")
    fun eachFlagAsksTrueFalseOrNothing() {
        val tag = "flag" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
        val root = create("""{"name":"$tag root"}""")
        val mid = create("""{"name":"$tag mid","parentCategoryCatId":$root}""")
        create("""{"name":"$tag leaf","parentCategoryCatId":$mid}""")
        create("""{"name":"$tag alone"}""")
        val name = """"name":"$tag""""

        assertThat(found("{$name}")).containsExactlyInAnyOrder("$tag root", "$tag mid", "$tag leaf", "$tag alone")

        assertThat(found("""{$name,"topLevel":true}""")).containsExactlyInAnyOrder("$tag root", "$tag alone")
        assertThat(found("""{$name,"topLevel":false}""")).containsExactlyInAnyOrder("$tag mid", "$tag leaf")

        assertThat(found("""{$name,"childless":true}""")).containsExactlyInAnyOrder("$tag leaf", "$tag alone")
        assertThat(found("""{$name,"childless":false}""")).containsExactlyInAnyOrder("$tag root", "$tag mid")

        // Two flags together, by AND.
        assertThat(found("""{$name,"topLevel":true,"childless":true}""")).containsExactly("$tag alone")
        assertThat(found("""{$name,"topLevel":false,"childless":false}""")).containsExactly("$tag mid")
    }
}
