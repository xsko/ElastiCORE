### Bug Fixes (3.0 code - `@owner` and `@restExclude`)

#### A visitor's create of a row keyed by its owner answers 401
- Why: where `@owner` names the key and the request gives the key (`memberId: string(20) @id` with `@owner(memberId) @access(create=public)`), whoever
  is signed in makes the row of their own. A visitor has no identity to key it by, and the line that says so (`Sign in to create Profile`) was
  never written: the generator compared two objects that are never the same one. The key was then empty, and the answer was 500 over JPA and 400
  (`A required value is missing.`) over MyBatis. No row was stored. Found by K-CHANHO in #553.
- Now the service refuses it with 401 `not-signed-in`, in Java and Kotlin, in every architecture, over JPA, MyBatis and MongoDB. The generated contract
  tests expect that answer already.
- An entity whose key the database gives, or whose owner is another field, generates what it did.
- Checked: `OwnerKeyTest`; `AccessTest.aVisitorMakesNoRowKeyedByItsOwner` of `elasticore-behavior`, over HTTP in every combination.
- Files: `ServiceAccessRules`.

#### `/schema/info` names no search of another domain that `@restExclude(search)` takes away
- Why: a reference to an entity of another domain says where it is picked from (`"search": "/api/common/office/search"`). It asked
  `@expose(methods)` alone, so with `@restExclude(search)` on that entity it named a path that answers 404 or 405. An entity of the same domain was right. Found by K-CHANHO in
  #247.
- Checked: `SchemaInfoGenerationTest.aSearchAnotherDomainDoesNotServeIsNotNamed`.
- Files: `RulesGenRunner`.
