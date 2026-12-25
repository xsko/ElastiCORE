### Bug Fixes (DSL warnings - `@searchFlag`)

#### A `@searchFlag` of an `@abstract` class is no longer said to be left out where the entities that extend it have it
- What happened: `buyer: Buyer @ManyToOne @searchFlag(noBuyer, isNull)` in an `@abstract` class: the search DTO of each entity that extends it has `noBuyer`, and the build still warned
  `Handed.buyer: @searchFlag(noBuyer, isNull) is left out - Handed has no search DTO`.
- Now nothing is said of the class itself, which nobody searches. An entity that extends it and has no search DTO is named, as it was. The generated files are the same.
- Checked: `SearchFlagGenerationTest`, JPA, MyBatis and MongoDB.
- Files: `RulesGenRunner.java`.
