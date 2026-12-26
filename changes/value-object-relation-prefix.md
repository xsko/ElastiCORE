### Bug Fixes (value objects - a relation behind a prefix, and a required field above an optional value)

#### A relation in a value object has the column the DDL gives it
- Why: `home: Place @embedded(home)`, where `Place` has `clerk: Clerk @ManyToOne`, was one column in the generated DDL and another in the mapping:
  the override named an `@AttributeOverride` for the relation, which JPA ignores, so Hibernate read `clerk_clerk_id` and the DDL had `home_clerk`.
  On that DDL the application did not start; with a value embedded twice it started on no schema (`Column 'clerk_clerk_id' is duplicated`).
- Now the holder says `@AssociationOverride(name = "clerk", joinColumns = @JoinColumn(name = "home_clerk"))`, by its path for a value inside a
  value, with all columns of a key of several, and `orm.xml` the same (`<association-override>`). The names in the DDL are what they were.

#### A required field of an `@abstract` class above an optional value refuses no row
- Why: `Frame: entity @abstract` with `code: string(5)!` above `Place: entity @embeddable @extend(Frame)`, held optionally: the DDL left the
  column nullable, as it does for the value's own `!` fields, and the class said `nullable = false`, so Hibernate refused a row without the value
  (400 `required`).
- Now the holder overrides the column, as it does under a prefix. The column of an entity that extends the same class stays NOT NULL.
- A required reference in a value (`clerk: Clerk! @ManyToOne`) to an entity with a row filter (`@jpa:SQLRestriction(...)`, `@jpa:Where(...)`, its own or a parent's): that there is a row is said by the column of its key, and a row that names a hidden one
  is read and keeps its key (the class lines entry). Under ddd and hexagonal in Kotlin it keeps its `@JoinColumn(nullable = false)`, in an optional value, taken over from an `@abstract` class, and behind a prefix: such a row is a 404 and keeps its key,
  as in 3.0. A row without the value is stored and read everywhere, as in 3.0 too: the generated DDL leaves the column nullable.
  To a key of several fields a required relation without a key beside it says `optional = false` instead: one `@JoinColumn` is one column,
  and Hibernate did not start with it. With `mapping: xml` it says so for any key: on Spring Boot 4 Hibernate did not start with a
  `<join-column>` in a value embedded with a prefix.
- **When upgrading:** with the generated DDL nothing changes, but that such an application starts. Where Hibernate made the tables, `ddl-auto: update` adds
  `home_clerk`, empty, beside `clerk_clerk_id`: rename the column first, and take the NOT NULL off (migration guide, "Value objects: inherited fields
  and prefixed columns").
- Checked: `ValueObjectColumnsTest`; on H2 with the generated DDL and with Hibernate's own, over HTTP: a relation, a required one, one with `@column` and one joined
  on a field (`@joinBy`), embedded plainly, with a prefix, twice and one value further in, to a key of one column and of two; layered and hexagonal Java,
  layered Kotlin, and `mapping: xml`. References to an entity with a row filter: over HTTP in layered, ddd and hexagonal Java and with
  `mapping: xml`, a hidden row, a visible one and a row without the value, against 3.1.0-rc5; not run in Kotlin.
  By every kind of key (`KeyKindsTest.KEYS`): `ListTablesOnHibernateTest` starts each on the generated DDL.
- Files: `EntitySpec`, `SpecFactory`, `RulesGenRunner`, `JpaEntityBaseRules`, `JpaSchemaReader`, `OrmMapping`, `ValuePart`
