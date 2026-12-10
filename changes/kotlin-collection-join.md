### Bug Fixes (v3 Kotlin mapper - a search on a collection)

#### The Kotlin `toSpec` names both of `Join`'s types when it joins a collection
- Why: a list searched with `@search(in)` or `@search(eq)` joins the collection. The Kotlin mapper wrote
  `val join = root.join<String>("tags")`; `From.join` has two type parameters, and `compileKotlin` failed
  (`None of the following functions can be called with the arguments supplied`). Java infers them from the declaration
  (`Join<Order, String> join = root.join("tags");`).
- After (Kotlin): `root.join<Order, String>("tags")` - the entity and the element type as Kotlin names it
  (`root.join<Article, Int>("scores")` for `List<Integer>`). Java is written as before.
- Checked: `MapperSpecTest.collectionJoin_kotlinNamesBothTypes` (fails before: `root.join<Tag>("tags")`); the Java join tests
  are unchanged. A throwaway Kotlin JPA project with `tags: List<OrderStatus> @dtype(List<String>) @search(in)`:
  `compileKotlin` failed before and passes, and a `@DataJpaTest` finds the row by `{"tags":["O"]}`.
- Files: `MapperSpecRules.java`, `MapperSpecTest.java`.
