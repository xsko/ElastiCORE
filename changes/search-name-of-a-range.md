### Fixed (3.0 code - a search DTO with one property of two conditions)

#### A field called as an end of a range beside it is said, instead of a class that does not compile
- Why: `boughtAt: date @search(between)` asks by `boughtAtFrom` and `boughtAtTo`. A field `boughtAtFrom` in the same search
  DTO was written beside it, and the class declared the property twice. So did two conditions with one name,
  `@search(like, q)` and `@search(eq, q)`.
- After: a field the model wrote stops the build, and the message names both and what to write. An entity's field that the
  search DTO of an `@expose` entity takes in by itself is left out of the search, with a DSL warning; its DTO keeps it.
  JPA, MyBatis and MongoDB; Java and Kotlin; layered, ddd and hexagonal.
- Existing projects: a model that compiled generates what it did. The 2.x-compatible output is not touched.
- Checked: `GeneratedNamesTest`.
- Files: `SpecFactory`; annotation guide 3.3 (en, ko).

#### `@search(>=, since)` searches by `>=`
- Why: a condition written with an `=` (`>=`, `<=`, `!=`, `=`, `__=`) beside a name for its property was read as
  key=value. The comparison and the name were lost, and the field searched by equality under its own name, with a warning
  that `since` is no condition.
- After: the condition and the name are read as `@search(gte, since)` always was.
- Existing projects: a search DTO that writes it so has the property it names from now on, and compares as written. The
  2.x-compatible output reads it as 2.x does.
- Checked: `GeneratedNamesTest`.
- Files: `AbstractModelLoader`.
