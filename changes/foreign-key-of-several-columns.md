### Bug Fixes (generated DDL - a relation to a key of several columns)

#### The foreign key has all the columns of the key
- Why: `owner: Clerk @ManyToOne`, where `Clerk` has the key `area` and `no`, got `FOREIGN KEY (owner_area) REFERENCES clerk (area)`. H2, PostgreSQL, Oracle and SQL Server
  take no key on a part of another, so the script stopped there.
- Now it is one foreign key over all of them, `FOREIGN KEY (owner_area, owner_no) REFERENCES clerk (area, no)`; a value object embedded twice has one in each place, named by its
  columns.
- A value object's relation to such a key names each column as the class does, also where a part of the key is an enumeration or a relation: the override said `home_cell_null`, and the application did not start.
- **When upgrading:** the next migration adds the right key. It drops no old one: a database has none, for each refuses a key that points at a part of another. A relation to a key of
  one column is what it was.
- Checked: `ValueObjectColumnsTest`; the script run on H2 and rows stored through it; the migration of a 3.0.261221 project.
- Files: `JpaSchemaReader`
