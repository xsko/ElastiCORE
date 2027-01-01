### Bug Fixes (runtime - what a DBMS port reads)

#### A port reads Oracle's times and a long value, whatever runs it
- Was, `mode: mybatis` on Oracle: a port that answers a DTO or a map failed on a `TIMESTAMP` column, with or without a time zone:
  `Cannot convert value of type oracle.sql.TIMESTAMP to java.time.LocalDateTime`. A `DATE` column was read. MyBatis has no handler for the
  class Oracle's driver answers, and handed it on.
- Was, where a port answers `Map<String,Object>`, over JPA and over MyBatis: a `CLOB` or `BLOB` column was the driver's locator, not the
  text or the bytes.
- Now a port's row is read over MyBatis as it is over JDBC: a time of Oracle's is a `java.sql.Timestamp`, a long text a `String`, long bytes
  a `byte[]`. A `TIMESTAMP WITH LOCAL TIME ZONE` is read over JDBC too, where it was not.
- **Upgrading:** nothing to generate again. Code that took the locator out of a map (`((Clob) row.get("report"))`) takes the text itself.
- Checked: `ShopApi.aPortReadsTheDatesAndLongValuesOfEveryDatabase` (MyBatis) and `NativeRowCheck` (JPA) on H2, Oracle, PostgreSQL and SQL
  Server, `PortRowColumnsTest`, `PortColumnTest`, `DbTransactionGatewayValueTest`. The first failed on Oracle and on H2 before.
- Files: `PortRowColumns`, `PortRows`, `SqlPortGateway`, `JdbcDbmsGateway`, the port guide (en, ko).

#### The pet store searches its products with their category (`@fetchjoin`)
- The category's story is a `clob`, over which Oracle has no `DISTINCT`: the search the generator writes for such a row (3.1.0-rc6) is now
  run on Oracle, PostgreSQL and SQL Server.
