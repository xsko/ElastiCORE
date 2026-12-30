### Bug Fixes (runtime - DBMS ports)

#### A `ref:` method and a jar taken apart: the SQL of a port is found on every call
- Why: `ref:` was followed on the call that read the YAML and on no later one, so `findOrdersPaged ... ref: findOrders`
  failed with a `NullPointerException` the second time, and the first time where another method of the file ran before.
  An application started from an extracted jar (`java -Djarmode=tools -jar app.jar extract`, `installDist`) failed on every
  call of every DBMS port, because no directory is on its class path.
- Now: a `ref:` is followed each time it is asked, a chain of them too. Without a directory the SQL is read from the jar,
  once. A name the YAML does not have is refused with the id.
- Checked: `SqlSourceTest`, red before, on Boot 3 and Boot 4.
- Files: `SqlPortGateway`.

#### A batch is one transaction without JPA too, and a write reaches the data source it names
- Why: without JPA a batch of three rows whose third failed left two in the table. Under JPA a write on
  `@datasource("order")` threw `TransactionRequiredException`, and a name no data source has (`@datasource("oder")`) ran the
  SQL on the default database without a word.
- Now: a batch commits or rolls back whole. A write on another data source runs in a transaction of that one, or joins the
  one the caller opened on it. An unknown name is refused with the names there are where there are several, and warned of
  once where there is one database.
- When upgrading: a wrong `@datasource` name that was never noticed stops the call now. A write on a second data source
  commits by itself: it is not rolled back with the caller's transaction on the first one.
- Checked: `PortTransactionTest`, red before.
- Files: `SqlPortGateway`, `DbTransactionGateway`, `JdbcDbmsGateway`.

#### The SQL text is read as SQL
- Why: a colon in a quoted text or a comment (`'HH24:MI:SS'`, `'09:00'`) was taken for a named parameter, and Hibernate
  refused the call. With several arguments an empty text kept a line marked `/* if:name */`, while an object with the same
  value dropped it. A condition with a typo was false and its line went away without a word.
- Now: quoted texts and comments hold no parameters. An empty text drops the line in both cases, as the guide says. A
  condition that cannot be read still leaves its line out, and a warning names it once; a value that was not given
  (`input.age > 18` with no age) is false as before and is not warned of. A parameter the input has no getter for is bound as
  NULL, with one warning in place of a stack trace on each call.
- When upgrading: `find(status: "", name: "Kim")` gives the rows of every status, where it gave none.
- Checked: `PortSqlTest`, red before.
- Files: `SqlPortGateway`.

#### JPQL ports (`nativeQuery: false`) page, write and answer an entity
- Why: the count of a page and every INSERT, UPDATE and DELETE went to the database as SQL, and `SELECT u FROM User u`
  failed on a column without a name.
- Now: they run as JPQL. A port whose return type is the entity gets the entity. Any other column without an alias is
  refused with a message that says to name each one.
- The count of a JPQL page needs Hibernate 6.5 or later (Spring Boot 3.3).
- Checked: `PortSqlTest`, `PortTransactionTest`, red before.
- Files: `DbTransactionGateway`, `SqlPortGateway`.

#### Dates and times are read as the declared type, whatever the driver answers
- Why: Hibernate 7 answers a `TIMESTAMP` column as `LocalDateTime`, so a DSL `timestamp` that a port read on Boot 3 was
  refused on Boot 4. A date column that comes as a `Timestamp`, and a column with a time zone, were refused on both. A
  native repository query that answers a DTO had the same gaps, and could not read an enumeration stored by its code.
- Now: the date and time types a driver answers are converted into each other where they mean one moment or one day, in the
  time zone of the application as JDBC does. A number is no date, and a time of day is no moment: those are refused as before.
- Checked: `DateTimesTest`, `TupleMapperTest`, red before. Not run: Oracle and SQL Server; the type the SQL Server driver
  answers is stood in for by a class of the same name.
- Files: `DateTimes` (new), `SqlPortGateway`, `TupleMapper`.

#### A field a DTO inherits is filled from the row
- Why: a row filled the fields the DTO's own class declares. One it inherits (`OrderRowDTO extends BaseRowDTO`) stayed null,
  in the generated MyBatis adapters too, with no word of it.
- Now: the fields of the classes above are filled as its own are; a field of the DTO's own class comes first where both have
  the name. A constant is no field.
- When upgrading: an inherited field that was null has the value of its column. An input object that inherits `page` and `size`
  gives the page with them.
- Checked: `PortSqlTest`, `ReflectUtilsTest`, red before.
- Files: `ReflectUtils` (read by `SqlPortGateway` and `PortRows`).

#### The first calls at the same time fill every field of a DTO
- Why: the fields of a class were published before they were read, so a second thread could answer rows with null fields
  in the moment after a start.
- Checked: `ReflectUtilsTest`, red before.
- Files: `ReflectUtils`.
