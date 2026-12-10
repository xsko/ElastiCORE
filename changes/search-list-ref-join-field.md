### Bug Fixes (mapper - a list searched by equality through `@ref(a.b)`)

#### `productName: List<String> @ref(lines.productName) @search(eq)` compares the item with `productName` of the joined line
- Why: a search DTO's list field searched by `eq` carries one value (`productNameItem`) and is joined. Through a
  dotted `@ref`, every generator joined the relation `lines` and compared the joined `OrderLine` itself with the
  value, `criteriaBuilder.equal(join, productNameItem)`, leaving `.productName` out. It compiled in Java and Kotlin
  and failed when a request used it: the query compared an entity with a text. 2.x writes the same line, so the
  2.x generator is fixed with the rule engine and both stay the same.
- Before: `Join<PurchaseOrder, String> join = root.join("lines"); return criteriaBuilder.equal(join, productNameItem);`
- After: `return criteriaBuilder.equal(join.get("productName"), productNameItem);` - in the 2.x generator (`elcore`),
  the 2.x-compatible output and the 3.0 Java code; Kotlin writes `join.get<Any>("productName")`.
- Not changed: a list without `@ref`, or with a one-part `@ref(tags)` that names the collection joined, compares the
  item with the joined element as before; `in` through `@ref(a.b)` and a single value through it read
  `r.get("a").get("b")` without a join, as before. A model without such a field generates what it did.
- Checked: `MapperSpecTest.eqCondition_onAListThroughARef_comparesTheReferencedField` and
  `SearchInValueListTest.anEqualityOnAListThroughARefComparesTheReferencedField` (the 2.x generator, the
  2.x-compatible output - the same `toSpec` -, the 3.0 layered and hexagonal Java code and the Kotlin code) fail
  without the change; `MapperSpecTest.throughARef_inAndASingleValueKeepTheirPath` guards what does not change. The generated lambdas, before and after, run against H2 with
  Hibernate 6.6.53 (a throwaway test, not committed): through `lines` (`@OneToMany`) and through a `@ManyToOne`
  `customer` (`@ref(customer.name)`), the old one threw `SemanticException: Cannot compare left expression of type
  'OrderLine' with right expression of type 'java.lang.String'` (`'Customer'` for the relation); the new one finds
  exactly the orders with such a line, or of such a customer.
  `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `MapperSpecRules`, `MapperSrcPublisher`, `MapperSpecTest`, `SearchInValueListTest`, the annotation guide
  (section 3.5, English and Korean).
