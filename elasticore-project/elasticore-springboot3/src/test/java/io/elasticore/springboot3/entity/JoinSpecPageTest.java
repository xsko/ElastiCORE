package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.entity.fetched.FjItem;
import io.elasticore.springboot3.entity.fetched.FjOrder;
import io.elasticore.springboot3.entity.fetched.FjShop;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;

/** What a JoinSpec reads: an or that comes first, a page's total and its columns, and a fetch join's rows. */
@DisplayName("JoinSpec: or, pages and fetch joins")
class JoinSpecPageTest {

    private static final FieldInfo<FjOrder> ID = field(FjOrder.class, "id", Long.class);
    private static final FieldInfo<FjOrder> TITLE = field(FjOrder.class, "title", String.class);
    private static final FieldInfo<FjOrder> ITEMS = field(FjOrder.class, "items", FjItem.class);
    private static final FieldInfo<FjOrder> SHOP = field(FjOrder.class, "shop", FjShop.class);
    private static final FieldInfo<FjItem> ITEM_ID = field(FjItem.class, "id", Long.class);

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final FieldInfo<FjOrder> SHOP_NAME = new FieldInfo(FjShop.class, "name", String.class, null, SHOP);

    private static EntityDatabase database;

    private static <E> FieldInfo<E> field(Class<E> entity, String name, Class<?> type) {
        return new FieldInfo<>(entity, name, type, type, null);
    }

    /** A row of a page. */
    public static class Row {
        private Long id;
        private String title;
        private String shopName;
        private Long items;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getShopName() {
            return shopName;
        }

        public void setShopName(String shopName) {
            this.shopName = shopName;
        }

        public Long getItems() {
            return items;
        }

        public void setItems(Long items) {
            this.items = items;
        }
    }

    @BeforeAll
    static void orders() {
        database = new EntityDatabase("joinspec-page", "io.elasticore.springboot3.entity.fetched");
        FjShop shop = new FjShop();
        shop.id = 1L;
        shop.name = "Main";
        FjOrder two = order(1L, "red", shop);
        FjOrder one = order(2L, "red", shop);
        database.persist(shop, two, one, order(3L, "blue", null), order(4L, null, null), order(5L, null, null));
        database.persist(item(11L, two), item(12L, two), item(21L, one));
    }

    @AfterAll
    static void close() {
        database.close();
    }

    private static FjOrder order(Long id, String title, FjShop shop) {
        FjOrder order = new FjOrder();
        order.id = id;
        order.title = title;
        order.shop = shop;
        return order;
    }

    private static FjItem item(Long id, FjOrder order) {
        FjItem item = new FjItem();
        item.id = id;
        item.name = "item " + id;
        item.order = order;
        return item;
    }

    private static JoinSpec<FjOrder> spec() {
        return new JoinSpec<>(FjOrder.class);
    }

    private static SimpleJpaRepository<FjOrder, Long> repository(EntityManager em) {
        return new SimpleJpaRepository<>(FjOrder.class, em);
    }

    private static List<FjOrder> orders(Specification<FjOrder> spec) {
        return database.read(em -> repository(em).findAll(spec));
    }

    private static Page<Row> page(JoinSpec<FjOrder> spec, int size) {
        return database.read(em -> spec.findAll(em, Row.class, PageRequest.of(0, size)));
    }

    @Test
    @DisplayName("an or that comes first is a condition, not every row")
    void anOrThatComesFirst() {
        assertThat(orders(spec().or(TITLE.where(Op.EQ, "blue"))))
                .extracting(o -> o.id)
                .containsExactly(3L);
        assertThat(orders(spec().or(TITLE.where(Op.EQ, "blue")).or(ID.where(Op.EQ, 1L))))
                .extracting(o -> o.id)
                .containsExactlyInAnyOrder(1L, 3L);
        assertThat(orders(spec().or((Specification<FjOrder>) null))).hasSize(5);
    }

    @Test
    @DisplayName("a distinct page's total is its distinct rows, a row of NULL among them")
    void theTotalOfADistinctPage() {
        database.statements.clear();
        Page<Row> page = page(spec().distinct().select(TITLE).orderByAsc(TITLE), 2);
        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getTotalElements()).as("red, blue and NULL").isEqualTo(3);
        // SQL Server refuses an ORDER BY in a derived table.
        assertThat(database.statements)
                .filteredOn(sql -> sql.contains("count("))
                .singleElement()
                .asString()
                .doesNotContain("order by");

        Page<Row> wide = page(spec().distinct().leftJoin(SHOP).select(TITLE).select(SHOP_NAME, "shopName"), 2);
        assertThat(wide.getTotalElements())
                .as("two columns: red of Main, blue of none, none of none")
                .isEqualTo(3);
    }

    @Test
    @DisplayName("count(em) counts the rows the spec answers")
    void countCountsTheRows() {
        assertThat(database.<Long>read(em -> spec().distinct()
                        .where(TITLE.where(Op.EQ, "red"))
                        .select(TITLE)
                        .count(em)))
                .isEqualTo(1L);
        assertThat(database.<Long>read(em -> spec().distinct().leftJoin(ITEMS).count(em)))
                .as("nothing selected: the orders themselves")
                .isEqualTo(5L);
        assertThat(database.<Long>read(em -> spec().select(TITLE).count(em))).isEqualTo(5L);
    }

    @Test
    @DisplayName("a page has the columns of selectSubquery")
    void aPageHasTheSubqueryColumns() {
        Page<Row> page = page(
                spec().select(ID)
                        .selectSubquery("items", SubQuery.count(FjItem.class).where(ITEM_ID.where(Op.GTE, 12L)))
                        .orderByAsc(ID),
                2);
        assertThat(page.getContent()).extracting(Row::getId).containsExactly(1L, 2L);
        assertThat(page.getContent()).extracting(Row::getItems).containsExactly(2L, 2L);
        assertThat(page.getTotalElements()).isEqualTo(5);

        Page<Row> distinct =
                page(spec().distinct().select(TITLE).selectSubquery("items", SubQuery.count(FjItem.class)), 2);
        assertThat(distinct.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("a page of nothing selected is refused, as findAllAsMap refuses it")
    void aPageOfNothingSelected() {
        assertThatThrownBy(() -> page(spec(), 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("select()");
    }

    @Test
    @DisplayName("a fetch join reads each item once, through one join")
    void aFetchJoinReadsEachItemOnce() {
        database.statements.clear();
        List<FjOrder> read =
                orders(spec().fetchJoin(ITEMS).where(ID.where(Op.EQ, 1L)).orderByAsc(ID));
        assertThat(read).hasSize(1);
        assertThat(read.get(0).items).extracting(i -> i.id).containsExactlyInAnyOrder(11L, 12L);
        // The order's shop is an eager reference, read by a statement of its own.
        assertThat(database.statements)
                .filteredOn(sql -> sql.contains("FjItem"))
                .singleElement()
                .satisfies(sql -> assertThat(sql.toLowerCase().split(" join ", -1))
                        .as(sql)
                        .hasSize(2));
    }

    @Test
    @DisplayName("a join made a fetch join keeps its kind")
    void aJoinMadeAFetchJoin() {
        assertThat(orders(spec().join(SHOP).fetchJoin(SHOP)))
                .extracting(o -> o.shop.name)
                .containsExactly("Main", "Main");
        assertThat(orders(spec().fetchJoin(SHOP))).hasSize(5);
    }

    @Test
    @DisplayName("a repository's count, exists and page take a spec with a fetch join")
    void countAndExistsTakeAFetchJoin() {
        JoinSpec<FjOrder> spec = spec().fetchJoin(SHOP).where(TITLE.where(Op.EQ, "red"));
        assertThat(database.<Long>read(em -> repository(em).count(spec))).isEqualTo(2L);
        assertThat(database.<Page<FjOrder>>read(em -> repository(em).findAll(spec, PageRequest.of(0, 1)))
                        .getTotalElements())
                .isEqualTo(2);
        assertThat(database.<Boolean>read(em -> repository(em).exists(spec))).isTrue();
    }
}
