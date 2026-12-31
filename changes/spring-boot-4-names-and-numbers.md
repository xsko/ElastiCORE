### Spring Boot 4: a renamed field and a BigInteger over MongoDB

#### A field with `@json(name)` was answered under two names
- Where: Spring Boot 4 only, a field whose second letter is upper-case (`xNamed`) and that has `@json(anotherName)`: in Kotlin in
  every DTO and value object, in Java in a value object that the API holds itself (`ddd`, `hexagonal`).
- Was: the answer had the value as `anotherName` and as `XNamed`. Jackson 3 joins a field and its getter by the field's
  name, but not where an annotation renames it.
- Now: the annotations are on the accessors too, as they are on Spring Boot 3, and the answer has the one name.

#### A `biginteger` field could not be stored in MongoDB
- Where: `mode: mongo` on Spring Boot 4, in every language and architecture.
- Was: `Can't find a codec for ... java.math.BigInteger` on the first write. Spring Data MongoDB 5 has no default for the type.
- Now: the field says `@Field(targetType = FieldType.STRING)`, which is how Spring Boot 3 stores it, so documents written
  there are read as they are.

- For existing projects: generate again. The code for Spring Boot 3 and the 2.x output are the same as before.
- Checked: `OneJsonAnnotationTest`, `MongoBigIntegerTest`; the behaviour applications of every store, language and
  architecture on Spring Boot 4.2.1 (`-PbehaviorBoot=4`), which the nightly CI run now does.
- Files: `FieldAccess`, `ValueObjectBoundaryRules`, `MongoDocs`, `MongoEntityFileRules`, `behavior.gradle`, `ci.yml`
