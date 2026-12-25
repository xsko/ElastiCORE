### Bug Fixes (3.0 code - a repository method by name over an `@encrypt` field)

#### The build says that such a method finds nothing
- Why: `findByPhone`, declared in `repository.yml` over `phone: string(20) @encrypt`, was generated without a word, over JPA and MyBatis. The value is stored
  as another text each time it is written, so the condition holds for no row. On H2, with the row there: `findByPhone` answered an empty list,
  `existsByPhone` false, `countByPhone` 0, and `deleteByPhone` deleted nothing. A check for a duplicate that asks `existsByPhone` lets every
  one through.
- Now it is a DSL warning with the file and the line: `repository.yml:12: [shop] repository Member.existsByPhone: phone is encrypted, stored as another
  text each time it is written - the method is always false; use the search (findBySearch), which reads its blind index`. For `find`, `exists`, `count` and
  `delete`, for a condition and for `OrderBy`, for a field of the entity's own, an inherited one, one of a value object or of a joined row, in Java and
  Kotlin. Not for `IsNull` and `IsNotNull`, which work, nor for a method with a `query` of its own. What is generated does not change; a build with `-Pstrict`
  stops on the warning.
- The way out is the search: `@search(eq)` on the field and `findBySearch`. Such a method does not read the blind index.
- Checked: `EncryptedMethodsTest`, over JPA and MyBatis, Java and Kotlin; the methods run on H2 over both.
- Files: `EncryptedMethods` (new), `MyBatisQueries`, `RulesGenRunner`; annotation, DSL and migration guides.
