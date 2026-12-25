### Bug Fixes (MyBatis - the schema of a `@OneToOne`)

#### The key column of a `@OneToOne` is unique over MyBatis too
- Why: the DDL of a JPA domain has a unique index on the key column of a one-to-one, as Hibernate makes one. A MyBatis domain's had none, so two rows
  could hold the same one.
- Now `db/schema-{db}.sql`, `db/<domain>-schema.sql` and the migrations have `CREATE UNIQUE INDEX uk_customer_vip_profile_profile_id ON customer
  (vip_profile_profile_id)`, by the name the JPA schema gives it; SQL Server's leaves out the rows without one. The column of `@joinBy` and the
  identity a ddd or hexagonal reference is held by are the same. An `@Index(unique=true)` of your own on the column keeps its name, and no second one is made.
- **When upgrading**: with `ddl { migration }` the next build writes a migration that makes the index. It fails where two rows share a key; look first with
  `SELECT vip_profile_profile_id FROM customer GROUP BY vip_profile_profile_id HAVING COUNT(vip_profile_profile_id) > 1`. The
  migration has that query above the index as a comment, as above every unique index it makes on a table that is there. A second row with a
  key in use is answered 409. A relation several rows may share is `@ManyToOne`. A project that writes its own schema is not changed.
- Checked: `MyBatisGenerationTest.theKeyOfAOneToOneIsUniqueAsUnderJpa` compares the unique indexes of the same model over JPA and MyBatis, layered and
  hexagonal; `elasticore-behavior` `NamedColumnsTest.oneDeskOnePupil` sends the second row over HTTP.
- Not covered: MongoDB makes no index for the key of a one-to-one; the env guide says so.
- Files: `MyBatisTables`; env and migration guides.
