### Bug Fixes (v3 Java search DTO over JPA - a field of the entity's own with `@dtype`)

#### A Java search DTO declares the model's type for what the mapper's `toSpec` compares, as 2.x
- Why: `status: OrderStatus @dtype(String) @search(eq)` on an `@expose` entity. The 3.0 search DTO declared the `@dtype`
  (`private String status;`, rule `srchdto-type`), while the mapper's `toSpec` reads every property it compares with the
  model's type (`OrderStatus status = searchDTO.getStatus();`, `MapperSpecRules`), as 2.x's search DTO declares it
  (`SearchDtoSrcFilePublisher`). The Java mapper did not compile - `incompatible types: String cannot be converted to
  OrderStatus` - for an explicit condition, for the equality `@expose` derives, for `@search(in)` and for an enumeration of
  another domain.
- After (the 3.0 Java code over JPA): the search DTO declares the model's type for a property `toSpec` compares -
  `private OrderStatus status;`, with its import (another domain's enumeration too); a range's two ends the same. A client
  sends the enumeration's JSON form, which for an enumeration with a code column is its code (`"O"`), the stored value.
  Only properties whose Java mapper did not compile change. Unchanged: a bare `@search`, which `toSpec` hands to
  `setSpec(sp, name, String)` and which keeps `String`; an emptiness check; a plain property; a field a search DTO written
  in the DSL declares itself (issue 483); a `@dtype` `toSpec` already took (the model's type written in full, or its
  primitive - `int` for `Integer`); MyBatis and MongoDB, which read the property as declared and compiled; the TypeScript
  client; the 2.x-compatible output. The Kotlin code keeps the `@dtype` too: its `toSpec` reads the property into an
  untyped local that `equal` and `in` take whatever its type, so it compiled and searched, and its requests keep their
  types. The search DTO an entity gets holds its non-base fields as its own items (`declaredInDto`), so a search DTO
  marked `@autogen` is read as the entity's. The #483 fragment (`child-dto-inherited-dtype.md`) says so for the Java code.
- Checked: `SearchDtoTest.ownFieldWithADtoType_keepsTheModelTypeToSpecReads` (fails before: `private String status;`),
  `ownFieldWithADtoType_autoConditionKeepsTheDtoType`, `ownFieldWithADtoType_mybatisMongoAndTypeScriptKeepTheDtoType`,
  `ownFieldWithADtoType_kotlinKeepsTheDtoType`, `ownFieldWithADtoTypeToSpecTakes_keepsIt`,
  `declaredFieldWithADtoType_takesTheDtoType`, `MapperSpecTest.ownFieldWithADtoType_searchDtoDeclaresWhatToSpecReads`. A
  throwaway layered project (a JPA, a MyBatis and a MongoDB domain): `compileJava` had 4 errors and has none, a
  `@DataJpaTest` found the row by `{"status":"O"}`; the Kotlin search DTOs keep `String`.
- Files: `SearchDtoBaseRules.java`, `SearchDtoTest.java`, `MapperSpecTest.java`, `changes/child-dto-inherited-dtype.md`.
