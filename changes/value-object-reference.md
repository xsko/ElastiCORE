### Improvements (3.0 code - value objects)

#### A reference in a value object is answered with its key and plain fields
- What: a value object may refer to an entity (`clerk: Clerk @ManyToOne` in `Place`). Where the DTO holds the value itself (ddd, hexagonal, MongoDB), `home.clerk` has the key and the
  plain fields of `Clerk`, those `Clerk`'s own API shows as they are; relations and lists are not among them, and of an entity with `@access` or `@owner` on its line it is the key alone.
- The value's class says it (`@JsonIncludeProperties`), so a read, a search, the export, a command's answer and a port that sends the value are alike. In GraphQL the reference has a type
  of its own, `PlaceClerk`, so `Clerk` may be served beside it.
- A reference that is read when it is asked for (`@fetch(lazy)`, or one the value takes over from an `@abstract` class, lazy in ddd and hexagonal) is read before the DTO is
  handed on, so it is answered with `spring.jpa.open-in-view: false` too. The entities that extend the same class keep theirs lazy.
- In layered JPA a value inside a row is answered with the row its reference names, not with the key alone. Where that row is hidden by a filter
  (`@jpa:SQLRestriction(...)`, `@jpa:Where(...)`), a lazy reference is answered with its key alone, as in 3.0, in a search as well (`HiddenRows`, new in the runtime): a key that is an
  enumeration, or that has several fields, too.
- A list of references in a value (`helpers: List<Clerk> @ManyToMany`) has its join table in the generated DDL, `store_helpers`.
- Such a model is no longer refused because of what `Clerk` guards; only a key no answer shows stops the build, and a key that is a relation itself is a DSL warning. A port that names an entity as its body or answer, where that entity guards
  a field, is a DSL warning.
- **When upgrading:** the next migration creates that join table; where Hibernate made it, take the statement out. A screen that reads another field of a reference in a value object needs the reference on the entity that holds the value (migration guide, 3.0 -> 3.1).
- Checked: `ReferenceInValueTest`, `ValueObjectColumnsTest`, `GraphQlSchemaWriterTest`; `elasticore-behavior` `ReferenceInValueTest`.
- Files: `ReferenceInValue`, `ValueObjectBoundaryRules`, `GuardMarks`, `PortBaseRules`, `GraphQlSchemaWriter`, `MapperBaseRules`, `Copies`, `JpaSchemaReader`; annotation guide, migration guide
