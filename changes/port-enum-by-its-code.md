### Bug Fixes (database ports - an enumeration in the SQL)

#### A port writes and compares an enumeration by its code
- Why: the SQL of a `dbms` port has the parameter `p: Status` as `:p`, and the column holds the code of `@db(code)`. Nothing applied the code there. Over JPA Hibernate bound the place
  of the constant, 0, 1, 2; over MyBatis its name, `TWO`. **An `UPDATE` or `INSERT` through such a port stored that value, and answered that a row was written.** A condition found nothing,
  or the database refused the comparison. Over MyBatis a method whose only parameter is an enumeration or a date failed on every call, and so did a list in `IN (:ps)`; in Kotlin a list of an
  enumeration or of `decimal` was bound as null over JPA.
- Now the code is bound, for a parameter, for each value of a list, and for a property of an object, over JPA, MyBatis and the JDBC runtime. A result that is a number is read as the code where the code is a
  number; it was taken for the place. An enumeration without `@db` is bound as before: its place over JPA, its name over MyBatis. JPQL (`nativeQuery: false`) is as it was.
- `list<decimal>` as a port's parameter compiles: it was written `List<decimal>`.
- **When upgrading, look at the rows** if a port of yours has an `UPDATE` or `INSERT` with an enumeration kept by `@db(...)`, in 3.0 and in 3.1 until now. The new code reads such a row no better than the old:
  a read of it answers 500. For `Status`, `OPEN: OPN` and `SHUT: SHT`, these are the rows, and what repairs them:
  ```sql
  SELECT * FROM item WHERE status NOT IN ('OPN', 'SHT');
  UPDATE item SET status = 'OPN' WHERE status = '0';      -- over JPA: the place of the constant, from 0
  UPDATE item SET status = 'SHT' WHERE status = '1';
  UPDATE item SET status = 'OPN' WHERE status = 'OPEN';   -- over MyBatis: its name
  UPDATE item SET status = 'SHT' WHERE status = 'SHUT';
  ```
  Where a place is a code too, the row does not show it, and only what the application knows of it helps: a code that is a boolean (over JPA the second constant was stored as `true`, whatever its code), or codes like
  1 and 2.
- Checked: `EnumParameterTest` on H2 with Hibernate and without it, `EnumCodeTypesTest`, `elasticore-behavior` `PortEnumTest`. The rows were written by an application of 3.1.0-rc5, repaired with these statements and read by
  the new code, over JPA and MyBatis.
- Files: `SqlPortGateway`, `DbTransactionGateway`, `JdbcDbmsGateway`, `DbmsServiceProxyFactory`, `EnumCodes` (new), `MyBatisPortRules`, `PortSpec`, `SpecFactory`; port and migration guides.
