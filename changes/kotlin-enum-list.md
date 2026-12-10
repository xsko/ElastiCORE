### Bug Fixes (v3 Kotlin JPA entity - a list of an enumeration)

#### A Kotlin JPA entity with a list of an enumeration compiles and boots
- Why: `tags: List<OrderStatus>` is an element collection over JPA (`JpaEntityBaseRules.enumList`). Its `@CollectionTable`
  was a line written in Java's form, `joinColumns = @JoinColumn(name = "map_seq")`, and `compileKotlin` failed (`An
  annotation can't be used as the annotations argument`, `Expecting an element`). Written as Kotlin writes it, the entity
  compiled and Hibernate refused to start: Kotlin writes the field of a `List<OrderStatus>` property as
  `java.util.List<? extends OrderStatus>` (`javap -v`: `Signature: Ljava/util/List<+L...OrderStatus;>;`), and Hibernate
  maps no wildcard - "Collection 'Order.tags' is declared with a raw type and has an explicit 'targetEntity'".
- After (Kotlin over JPA): `@CollectionTable(name = "order_tags", joinColumns = [JoinColumn(name = "map_seq")])` and
  `var tags: List<@JvmSuppressWildcards OrderStatus>? = null`, whose field is `java.util.List<OrderStatus>`. The property
  is still a `List`: the mapper and code that assign one are unchanged. Java, and the Kotlin entities over MyBatis and
  MongoDB (which take the jakarta annotations off), are written as before.
- Checked: `KotlinEntityFileTest.enumList_joinColumnsIsAKotlinArray` (fails before: `joinColumns = @JoinColumn`),
  `enumList_outsideJpaIsAsBefore`; `JpaEntityGapCoverageTest` keeps the Java line. A throwaway Kotlin project with a plain
  `tags: List<OrderStatus>` (mapped both ways by the DTO mapper) and `tags2: List<OrderStatus> @dtype(List<String>)
  @search(in)` over JPA, and a plain one over MongoDB: `compileKotlin` failed before and passes, the JPA field is
  `java.util.List<OrderStatus>`, a `@DataJpaTest` stores the list and finds the row by `{"tags2":["O"]}`, and the MongoDB
  entity is byte-identical to the one before.
- Files: `JpaEntityBaseRules.java`, `KotlinEntityFileTest.java`.
