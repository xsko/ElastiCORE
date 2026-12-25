### Bug Fixes (MyBatis, MongoDB - the login of a `@signin` entity)

#### The login of a `@signin` entity has its unique index over MyBatis and MongoDB too, as over JPA
- Why: the annotation guide says that the login is unique. Over JPA the `@login` column is; over MyBatis the DDL had no index for it, and over
  MongoDB the document had none.
- Now `db/schema-{db}.sql`, `db/<domain>-schema.sql` and the migrations of a MyBatis domain have `CREATE UNIQUE INDEX uk_customer_login ON customer (login)`,
  by the name the naming dictionary gives the column where there is one. The document has `@Indexed(unique = true, sparse = true)`, made with
  `spring.data.mongodb.auto-index-creation=true`. A login that is `@unique` already, the key, or has a unique `@index` of its own keeps that one.
- A login that is taken answers 409, as over JPA.
- **When upgrading**: with `ddl { migration }` the next build writes a migration that makes the index. It fails where two rows share a login; look
  first with `SELECT login FROM customer GROUP BY login HAVING COUNT(login) > 1`, which the migration has above it as a comment. Give each of
  them a login of its own, or remove the rows nobody uses.
- Checked: `SignInLoginIndexTest`; `elasticore-behavior` `SignInTest` signs up twice with one login, over every store.
- Files: `MyBatisTables`, `MongoEntityFileRules`, `ServiceAccessRules`; annotation and migration guides (en, ko).
