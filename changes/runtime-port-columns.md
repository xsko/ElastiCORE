### Bug Fixes (runtime - what a DBMS port reads)

#### A port reads Oracle's times and a long value, whatever runs it
- Was, `mode: mybatis` on Oracle: a port that answers a DTO or a map failed on a `TIMESTAMP` column, with or without a time zone:
  `Cannot convert value of type oracle.sql.TIMESTAMP to java.time.LocalDateTime`. A `DATE` column was read. MyBatis has no handler for the
  class Oracle's driver answers, and handed it on.
- Was, over JPA on Oracle: the same for a `TIMESTAMP WITH TIME ZONE` and a `TIMESTAMP WITH LOCAL TIME ZONE` column
  (`oracle.sql.TIMESTAMPTZ`), which Hibernate hands on so. A `TIMESTAMP` was read. Over JDBC alone, the same for the one `WITH LOCAL
  TIME ZONE`.
- Was, where a port answers `Map<String,Object>`: a `CLOB` or `BLOB` column was the driver's locator, not the text or the bytes, over JPA
  and over MyBatis, and a `DATETIMEOFFSET` of SQL Server's was the driver's `DateTimeOffset`.
- Now a port's row is read alike whatever runs it: a time of Oracle's is a `java.sql.Timestamp`, a long text a `String`, long bytes a
  `byte[]`, and a map holds no class of the driver's.
- **Upgrading:** nothing to generate again. Code that took the driver's class out of a map (`((Clob) row.get("report"))`) takes the text,
  the bytes or the `java.sql.Timestamp` itself.
- Checked: `ShopApi.aPortReadsTheDatesAndLongValuesOfEveryDatabase` (MyBatis) and `NativeRowCheck` (JPA) on H2, Oracle, PostgreSQL and SQL
  Server, `PortRowColumnsTest`, `PortColumnTest`, `DbTransactionGatewayValueTest`. The first two failed on Oracle before.
- Files: `PortRowColumns`, `PortRows`, `SqlPortGateway`, `DbTransactionGateway`, `JdbcDbmsGateway`, `DateTimes`, the port guide (en, ko).

#### The pet store searches its products with their category (`@fetchjoin`)
- The category's story is a `clob`, over which Oracle has no `DISTINCT`: the search the generator writes for such a row (3.1.0-rc6) is now
  run on Oracle, PostgreSQL and SQL Server.
