### Bug Fixes (documents - what they say of a field)

#### The OpenAPI document, GET /schema/info, the TypeScript client and the semantic model say what the application does
- Why: each had a rule of its own for what a request may set and what an answer shows, so they said different things of the same field: `@snapshot` was read-only to a form and taken by a layered service, a `@notblank` field was
  asked for by one document and not by the next, a version was a field to fill in, a `@password` was read-only nowhere and shown nowhere without a word.
- A value of a related row (`productName: string(20) @ref(product.name)`) stays read-only in `GET /schema/info` and in the TypeScript client, so a screen has no
  input for it. The OpenAPI document says read-only of it only where nothing sent for it is stored: layered JPA writes it with an update.
- Now all four ask the same two questions, and the answers are what the generated mapper and services do (`FieldAccess`): may the request of a create or of an update set the field, and may an answer show it.
- **GET /schema/info** (`schemaInfo: model`): `writeOnly: true` and `version: true` where it is so. `required` is what a create must carry: `@notblank` too, and not a field with a `@default`. A field in no request and in no
  answer (`@jsonignore`) is not listed, also without `schemaInfo`.
- **OpenAPI**: `accessMode` for everything no request sets (audit fields, a lifecycle's state, a value read through a relation), `hidden` for a field in no JSON; the version is described as what an update sends back.
  An enumeration with `@json(code)` is listed with its codes; the document had the constants' names, which the API refuses. In Kotlin a required property is not nullable any more, and one that holds a DTO keeps its
  description. A field a request has and no answer shows is under the name it has in the JSON (`@writeonly @json("pin_code")`: it stood there as `pinCode`, which no request
  may send), and is write-only also where a class takes it over from the one above.
- **TypeScript**: `XxxFields` has `writeOnly` and `version`, and nothing of a field in no request and no answer; the interface keeps such a field as an optional one. `validateXxx` asks for a `@notblank` field, by the server's
  code `NotBlank`. The client of a layered MyBatis or MongoDB server has the value objects of its DTOs (`address?: Address`): it had left them out, so a page could neither send nor read one.
- **Semantic model**: the columns of a value with `@jsonignore`, or with a `@view` without `read`, are in `omitted_columns`, as those of `@writeonly` are.
- **When upgrading:** a page that names a `@jsonignore` field in `XxxFields` no longer compiles: the field had no value there. A metric over a column that is now in `omitted_columns` is refused, as one over a `@writeonly` column
  is. A generated OpenAPI client gets the codes of an enumeration as its values, and other types in Kotlin's documents. The 2.x-compatible output does not change.
- Checked: `DocumentsAgreeTest` generates every mark, alone and with each other one, required or not, in a row and in a value object, and compares the four: JPA, MyBatis and MongoDB, layered, ddd and hexagonal, Java and
  Kotlin. Over HTTP on H2 each field was sent in a create and in an update and read back, and compared with `/v3/api-docs` and `/schema/info`: JPA and MyBatis, layered and hexagonal, Java and Kotlin, and Kotlin
  on Spring Boot 4. `elasticore-behavior` `EveryMarkTest` does so in every combination. `DocumentedAsSentTest` on both Boot versions.
- Files: `FieldAccess`, `FieldFacts`, `SchemaCatalog`, `DtoBaseRules`, `DtoDefaults`, `TypeScriptDtoFileRules`, `RulesGenRunner`, `OssieSemanticModelExporter`, `DTOUtils`; `DocumentedAsSent`,
  `ElastiCoreOpenApiAutoConfiguration` (new, runtime libraries); env, annotation and rule guides (en, ko)
