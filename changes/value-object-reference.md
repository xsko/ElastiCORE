### Improvements (3.0 code - value objects)

#### A reference in a value object is answered with its key and plain fields
- What: a value object may refer to an entity (`clerk: Clerk @ManyToOne` in `Place`). Where the DTO holds the value itself (ddd, hexagonal, MongoDB), `home.clerk` has the key and the
  plain fields of `Clerk`, those `Clerk`'s own API shows as they are; relations and lists are not among them, and of an entity with `@access` or `@owner` on its line it is the key alone.
- The value's class says it (`@JsonIncludeProperties`), so a read, a search, the export, a command's answer and a port that sends the value are alike. In GraphQL the reference has a type
  of its own, `PlaceClerk`, so `Clerk` may be served beside it.
- Such a model is no longer refused because of what `Clerk` guards; only a key no answer shows stops the build. A port that names an entity as its body or answer, where that entity guards
  a field, is a DSL warning.
- **When upgrading:** a screen that reads another field of a reference in a value object needs the reference on the entity that holds the value (migration guide, 3.0 -> 3.1).
- Checked: `ReferenceInValueTest`, `GraphQlSchemaWriterTest`; `elasticore-behavior` `ReferenceInValueTest`.
- Files: `ReferenceInValue`, `ValueObjectBoundaryRules`, `GuardMarks`, `PortBaseRules`, `GraphQlSchemaWriter`; annotation guide, migration guide
