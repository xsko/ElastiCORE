### Bug Fixes (JPA - the DDL of a list of an enumeration)

#### The table of `List<Status>` stores what the application writes
- Why: for `marks: List<Status>`, where `Status` has `@db(code)`, the generated DDL made the value column a number (`code TINYINT`, `SMALLINT` on
  PostgreSQL and SQL Server) and the application stored the code. With `ddl-auto=validate` it did not start (`found [tinyint], but expecting
  [varchar(255)]`), without it every save of a row with such a value failed, or, for a code that is a whole number, one above 127. The
  enumeration's converter is applied by itself (`@Converter(autoApply = true)`), and the DDL looked for a `@Convert` on the field, which a
  list does not have. A single enumeration was right.
- Now the column is what the converter stores: the code's text with its length, `code VARCHAR(5)`, or a whole number, `code INTEGER`. A list
  stored by its name (`@jpa:Enumerated(STRING)`) or by its ordinal keeps the column it had. On the four databases, in Java and Kotlin, with
  annotations and `mapping: xml`.
- The entity says the length of a text code too, `@Column(name = "code", length = 5)`: where Hibernate makes the tables a new one has it.

#### Two lists had no table at all
- In Kotlin the DDL had no table for a list of an enumeration: it did not read `List<@JvmSuppressWildcards Status>`, the type written since a
  Kotlin entity with such a list compiles, and said nothing.
- In Java and Kotlin it had none for a list inside a value object (`Lid: entity @embeddable` with `seals: List<Status>`). Hibernate refused to start:
  `missing table [lid_seals]`.
- **When upgrading**, with `ddl { migration = 'flyway' }`: the next build creates the missing tables, and writes the change of the column's type into
  the migration as a comment to review (`-- ALTER TABLE sale_marks ALTER COLUMN code SET DATA TYPE VARCHAR(5);`). Remove the comment marks. It does not
  run by itself, since a list whose enumeration has just been given a code looks the same, and has ordinals in its rows; and Oracle changes
  the type of an empty column alone. A table you made by hand for one of the lists is made again by the migration: take that statement out.
- MyBatis stops the build for a list of values, as before.
- Checked: `CodeListColumnTest` compares the column with Hibernate's for each way an enumeration is stored, in a list and in a value object's, on
  the four databases, and fails without the change. Such a project was started on H2 with `ddl-auto=validate` on the generated DDL, and
  a row with each list saved. `elasticore-behavior` `CodeListTest` writes, reads and changes them over HTTP.
- Files: `JpaSchemaReader`, `JpaEntityBaseRules`; migration guide.
