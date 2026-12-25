### Bug Fixes (repository and port queries)

#### A query of no table is read
- What happened: `query: "SELECT 1"` or `query: "select nextval('order_no')"`, in `repository:` or in a database port, ended the generation with `IndexOutOfBoundsException: Index 0 out of bounds for length 0` and no word of the query. The
  2.x generator, whose loader it is, as well.
- Now it is read like any other; it only has no entity to take a parameter's type from.
- Checked: `FieldKindsTest.aQueryOfNoTable`.
- Files: `SqlQueryInfo.java`.
