### Bug Fixes (the login of a `@signin` entity)

#### A login that is taken is refused before the row is written, and over MyBatis it has its unique index too
- Why: the annotation guide says that the login is unique, and that signing up with an existing one answers 409. Over JPA the `@login` column is unique; over MyBatis the DDL had no index
  for it, and over MongoDB the document had none, so a second row was stored. Nobody signs in with a login two rows have.
- Now a create, and an update that changes the login, look first: a login that exists answers 409 `already-exists`, in every store, architecture and language, with or without the index.
- The index is for two requests at the same moment. `db/schema-{db}.sql` and `db/<domain>-schema.sql` of a MyBatis domain have `CREATE UNIQUE INDEX uk_customer_login ON customer (login)`,
  by the name the naming dictionary gives the column where there is one. A login that is `@unique` already, the key, or has a unique `@index` of its own keeps that one.
- Over MongoDB the document has the index where the model says `@unique`, as before. Without it the build says what to write, and gives the query that finds the documents that share a login: with two of
  them MongoDB does not make the index, and an application with `spring.data.mongodb.auto-index-creation=true` would not start. It is a DSL warning, so `-Pstrict` stops on it.
- **When upgrading**: with `ddl { migration }` the next migration has the index of a table that is there to review, commented out, below the `SELECT` for logins that are there twice, and
  the build says so once. It fails while two rows share a login. Give one of them another login or remove it, and take the comment marks off. Migration guide, "Smaller changes".
- A change of a migration that waits for review has its notes in the file, as one that runs.
- Checked: `SignInLoginIndexTest`, `SchemaDiffTest`; `elasticore-behavior` `SignInTest` over every store; a project of 3.1.0-rc5 with two rows of one login, generated again and run on its old
  table: a third sign-up 409, both rows 401, everybody else as before (JPA and MyBatis, layered and hexagonal).
- Files: `ServiceAccessRules`, `MyBatisTables`, `SchemaDiff`, `Table`, `DdlRun`; annotation, env and migration guides (en, ko).
