### Bug Fixes (v3 contract tests - found during #409)

#### A member sent with a new row carries a row of each entity it refers to, required or not
- Why: a contract test builds a valid row from what its DTO requires; a reference is filled with a row the test
  creates (`createdId(ITEM, newItem(), "itemId")`) only when it is required. An order line's item is optional in the
  model (`item: Item @ManyToOne`), so the pet store's generated order was sent with `lines: [{quantity: 1}]`, and its
  service - which copies the line's unit cost from the item - refused it: `Item null does not exist`. Every PurchaseOrder
  case that needs a stored order was skipped (`elasticore-sample-petstore-mybatis` with `testCode: contract`).
- After: the lines of a collection sent with a new row (the members) carry a created row for each reference they have,
  required or not, where the API creates that entity. A reference to an entity the API does not create, or one whose
  row cannot be built, is left out as before - it never makes the row unbuildable. The row's own optional references
  are unchanged: only a member's reference is what the member is about.
- And: a row the test makes for another entity now passes that entity's own `@invariant` promises, as the tested
  entity's row already did (DDD and hexagonal, where the service checks them). The template-ddd order lines now carry
  a product, and `Product @invariant(price > 0)` refused the `price: 0` its `@min(0)` alone gave (422
  `invariant.Product.price-gt-0`).
- Compatibility: generated contract tests only (`testCode: contract`). No application code changes. A project's
  contract tests now create a row for a member's optional reference; where the application refuses a row made that
  way, the project's `new<Entity>Row()` in its support class decides how the row is made (issue 358). The samples'
  generated `OrderContractTest` (`elasticore-template-ddd`, `elasticore-template-ddd-mybatis`; build outputs, not in
  the repository) change: their order lines carry a created product.
- Checked: `ContractTestsTest.aMembersReferenceIsSentARowOfTheTests` failed before the fix (`lines`, `list(obj("quantity",
  num("1")))`) and passes after, under JPA and MyBatis, Java and Kotlin; a reference to an entity without an API and
  the row's own optional reference stay out; under hexagonal the product made for the line has a price above 0. The
  full `ContractTestsTest` passes (82). `elcore3` on eight sample modules before and after: only the generated
  `PurchaseOrderContractTest` (pet store MyBatis, `testCode: contract` turned on for the run) and the two `shop`
  `OrderContractTest` differ, each by the created row and its builder. Over HTTP, the pet store MyBatis
  `PurchaseOrderContractTest` went from 2 passed / 27 skipped to 25 passed / 4 skipped (the four left are the `ship`
  cases the sample's own rule refuses: no delivery country); template-ddd `OrderContractTest` 8/8 and
  template-ddd-mybatis 6/6 pass (before the `@invariant` part, 4 and 3 of them failed on the product's price).
- Files: `ContractTestSource.java`, `ContractTestsTest.java`
