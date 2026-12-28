package ddd

import io.elasticore.blueprint.domain.shop.entity.Category
import jakarta.persistence.EntityManagerFactory
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Hibernate
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate

/**
 * A reference is read when it is asked for, as in the Java code. Hibernate makes a proxy of an entity whose class and
 * getters are open, and this module has no all-open plugin: the generated code says it.
 */
@SpringBootTest(
    classes = [KotlinShopApp::class],
    properties = [
        "spring.datasource.url=jdbc:h2:mem:kt-lazy;DB_CLOSE_DELAY=-1",
        "spring.jpa.properties.hibernate.generate_statistics=true",
    ],
)
class LazyReferencesTest {

    @Autowired lateinit var factory: EntityManagerFactory
    @Autowired lateinit var tx: TransactionTemplate

    private val sessions by lazy { factory.unwrap(SessionFactoryImplementor::class.java) }

    @Test
    @DisplayName("Hibernate makes a proxy of every generated entity")
    fun everyEntityHasAProxy() {
        val seen = mutableListOf<String>()
        val without = mutableListOf<String>()
        sessions.mappingMetamodel.forEachEntityDescriptor {
            if (!it.entityName.startsWith("io.elasticore.blueprint.domain.shop.entity.")) return@forEachEntityDescriptor
            seen += it.entityName
            if (it.representationStrategy.proxyFactory == null) without += it.entityName
        }
        assertThat(seen.size).isGreaterThan(8)
        assertThat(without).isEmpty()
    }

    @Test
    @DisplayName("a list of rows that refer to others is one statement, and a reference is read with the first question to it")
    fun oneStatement() {
        val ids = tx.execute {
            val em = org.springframework.orm.jpa.EntityManagerFactoryUtils.getTransactionalEntityManager(factory)!!
            (1..5).map { n ->
                val parent = Category().apply { name = "parent $n" }
                em.persist(parent)
                val child = Category().apply { name = "child $n"; parentCategoryCatId = parent.catId }
                em.persist(child)
                child.catId!!
            }
        }!!
        sessions.statistics.clear()
        tx.executeWithoutResult {
            val em = org.springframework.orm.jpa.EntityManagerFactoryUtils.getTransactionalEntityManager(factory)!!
            val children = em.createQuery("select c from Category c where c.catId in :ids order by c.catId", Category::class.java)
                .setParameter("ids", ids).resultList
            assertThat(children).hasSize(5)
            assertThat(sessions.statistics.prepareStatementCount).isEqualTo(1)

            val parent = children[0].parentCategory!!
            assertThat(Hibernate.isInitialized(parent)).isFalse()
            assertThat(parent.name).isEqualTo("parent 1")
            assertThat(parent.isBeingRemoved()).`as`("a function asks the row, too").isFalse()
            assertThat(sessions.statistics.prepareStatementCount).isEqualTo(2)
        }
    }
}
