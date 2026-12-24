### Bug Fixes (generated DDL - a relation to a key of several columns)

#### The foreign key has all the columns of the key
- Why: `owner: Clerk @ManyToOne`, where `Clerk` has the key `area` and `no`, got `FOREIGN KEY (owner_area) REFERENCES clerk (area)`. H2, PostgreSQL, Oracle and SQL Server
  take no key on a part of another, so the script stopped there.
- Now it is one foreign key over all of them, `FOREIGN KEY (owner_area, owner_no) REFERENCES clerk (area, no)`; a value object embedded twice has one in each place, named by its
  columns.
- **When upgrading:** the next migration drops the old key and adds the right one. Where you took the old line out of a migration by hand, take its `DROP CONSTRAINT` out of
  the next one too. A relation to a key of one column is what it was.
- Checked: `ValueObjectColumnsTest`; the script run on H2 and rows stored through it; the migration of a 3.0.261221 project.
- Files: `JpaSchemaReader`
