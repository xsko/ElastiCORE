### Bug Fixes (value objects - dates and times in the API)

#### A datetime of a value object has the form of the row's own
- Why: an entity's `startAt: datetime` is `2026-12-25 10:11:12` in the JSON. The same type in a value object was `2026-12-25T10:11:12` where the DTO holds the value itself (ddd, hexagonal,
  MyBatis, MongoDB), and `2026-12-25 10:11:12` where it holds the value's DTO (layered JPA): two forms in one answer, and a request in the row's form was refused.
- Now the value class says the format its DTO has, `@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")`, and a `date` with a `@format` says that one.
- **When upgrading:** in those modes a client that reads or sends a datetime of a value object changes from the `T` form to the one with a space; the `T` form is refused (400). A plain `date` is what it was.
- Checked: `ValueObjectRulesTest`; over HTTP on H2, a value alone and inside another, JPA and MyBatis, Java and Kotlin; `elasticore-behavior` `ValueObjectPartsTest`.
- Files: `ValueObjectBoundaryRules`
