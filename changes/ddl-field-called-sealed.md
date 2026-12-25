### Bug Fixes (DDL - a field called `sealed` or `permits`)

#### The table of an entity with a field called `sealed` or `permits` is in the DDL
- What happened: `sealed: boolean` compiles in Java, and the reader that takes the tables from the generated classes refused the file: `'sealed' cannot be used as an identifier as it is a keyword`. In a layered project the
  table was missing from `db/schema-{db}.sql` and the migrations, and the build ended with 0; under ddd and hexagonal it stopped with that message. JPA, Java.
- Now the reader takes whatever Java there is, a `sealed interface` of your own too.
- When upgrading: the DDL and the next migration of such a project gain the table, with a `CREATE TABLE` where the database may have it from elsewhere (`ddl-auto`, by hand): look at the migration before it runs.
- Checked: `JpaSchemaReaderTest.aFieldCalledByAWordOfTheNewerJava`.
- Files: `JpaSchemaReader.java`.
