### Bug Fixes (JPA - the DDL of a hierarchy)

#### An entity between two others has no `dtype` in its table
- Why: with `Vessel: @jpa:Inheritance(strategy = InheritanceType.JOINED)`, `Ferry: @extend(Vessel)` and `Speeder: @extend(Ferry)`, the generated DDL gave `ferry` a column
  `dtype VARCHAR(31) NOT NULL`. Hibernate has none there and writes none, so the application started, a `Vessel` was stored, and a `Ferry` or a `Speeder` was not: `NULL not
  allowed for column "DTYPE"`. `TABLE_PER_CLASS` had it too. The strategy was read off the class itself, and the one in the middle has no `@Inheritance`: it was taken for the
  start of a hierarchy in one table.
- Now the strategy and the discriminator are those of the entity the hierarchy starts with. The audit tables of `@audited` entities are right with them.
- **When upgrading**, with `ddl { migration = 'flyway' }`: the next build writes `ALTER TABLE ferry DROP COLUMN dtype;` as a statement that runs, not one to review: no row could be stored
  past the column, so it holds nothing. If you dropped it, or made it empty, in a migration of your own, take the statement out. Without migrations, drop the column yourself. Run on a history and the rows of 3.1.0-rc5:
  its rows stay, and one of each level is stored after it.
- `@jpa:DiscriminatorColumn(name = "kind")` on the entity a `JOINED` hierarchy starts with: Hibernate has the column in that entity's table, and the DDL had none
  (`missing column [kind]`); nor for an entity in one table that nothing extends yet. One said to be a number there (`discriminatorType = DiscriminatorType.INTEGER`) is `INTEGER`, where the DDL had a
  text and the application did not start. A field with `@discriminator` was right, and is as it was.
- `@audited` under `TABLE_PER_CLASS`: the audit table of an entity that extends another has the columns of those above it too, as Envers writes them. The application did not start.
- Also: the start of a hierarchy in one table has its `dtype` where only a plain `@abstract` entity stands between it and the entities below. It had none, and the application did not start with
  `ddl-auto=validate`.
- Checked: `HierarchyDdlTest`, one to four levels under each strategy, the script run on H2 with the rows Hibernate writes, and the migration of a history that has the column.
  `elasticore-behavior` `HierarchyTest` stores and reads a row of each of four levels under each strategy, on the generated DDL with `ddl-auto: validate`.
- Files: `JpaSchemaReader`, `Table`, `SchemaDiff`.
