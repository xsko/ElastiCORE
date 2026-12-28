### Bug Fixes (3.0 code - a field whose second letter is upper case)

#### What a field's line says holds for a name like `xCode` or `URL` as well
- Why: Jackson 2 (Spring Boot 3) names a property by its accessor: `getXCode` is `xcode`, `getURL` is `url`. The field `xCode` and its accessor are two properties to it
  until the field gives that name. In Kotlin a field with `@json(code)` was in the JSON as `code` and as `xcode`.
- Now such a field of a DTO, or of a value object a DTO holds itself, gives the name it has in the JSON: `@JsonProperty("xcode")`. In Kotlin the
  annotation is on the getter and the setter too, and a Java value object, which has no setter for Lombok to copy it to, has the getter written out with it.
- The generated contract tests send the field by that name.
- **When upgrading**: a DTO or a value object on Spring Boot 3 with such a field changes once. Its name in the JSON does not. Spring Boot 4 (Jackson 3) goes by the field: `xCode`, nothing is written
  there.
- Checked: `OneJsonAnnotationTest`; `elasticore-behavior` `CapitalNamesTest` over HTTP, on the row and in a value object: created, read, searched and sent back.
- Files: `FieldAccess`, `ValueObjectBoundaryRules`.

#### GraphQL has such a field by its own name
- Why: the schema took the name of the bean's property, `XCode`, and did not find the field with it. A value object with fields of such names alone stopped `elcoreGraphQl`
  (`has no property a GraphQL input ... can be made of`); beside others they were in no input.
- Now the field is `xCode` in the types and the inputs, as in the DSL, and what its line says is said of it there.
- **When upgrading** from a release candidate of 3.1: a query that asks for `XCode` asks for `xCode`.
- Checked: `GraphQlSchemaWriterTest`, `CapitalNamesTest`.
- Files: `GraphQlSchemaWriter`.
