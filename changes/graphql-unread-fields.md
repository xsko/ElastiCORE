### Improvements (GraphQL)

#### A field no request sets is in no input type
- Why: a `@view(read)` field stood in the GraphQL input types beside those a mutation stores. What was sent in it was not stored, and nothing said so; a `@readonly` field was left out already.
- Now the input types leave it out, a member's and a value object's DTO included. An input whose fields are all of that kind keeps them, for GraphQL asks for one at least.
- **When upgrading:** a mutation that names such a field is refused by the schema. Take it out of the query, and out of a row that is read and sent back (migration guide, 3.0 -> 3.1).
- Checked: `GraphQlSchemaWriterTest`; the schema of every mark in every place, layered and hexagonal, JPA and MyBatis.
- Files: `GraphQlSchemaWriter`, `RequestView`; annotation guide, migration guide
