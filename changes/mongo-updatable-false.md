### Bug Fixes (MongoDB - `@updatable(false)`; Java, Kotlin; layered, ddd, hexagonal)

#### Over MongoDB every update keeps an `@updatable(false)` field of the document
- Why: JPA and MyBatis leave the column out of the UPDATE. A document is written whole, so what a request said of the field was stored over it.
- Now `update(dto)`, `batchUpdate(...)` and `updateBySpecification(dto, search)` keep the stored value, or that there is none, whatever the request says. A
  field of a value object or of a member is not kept: the build says so and where to write the word.
- **When upgrading:** code that relied on an update to write such a field over MongoDB sets it on the entity, in `beforeSave` or a command.
- Checked: `OverriddenServiceTest` and `EveryMarkTest` of the behaviour applications, called over JPA, MyBatis and MongoDB.
- Files: `MaskedFields`, `JpaServiceFileRules`, `MongoServiceFileRules`.
