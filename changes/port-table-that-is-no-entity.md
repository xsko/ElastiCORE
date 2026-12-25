### Bug Fixes (database ports - a table that is no entity)

#### A port's SQL reads any table
- Why: a `dbms` port runs its query as the database's SQL unless it says `nativeQuery: false`, by the port guide and by the runtime. The build took one that says nothing for JPQL, and asked for an entity called as
  the table: `SELECT * FROM orders`, the guide's first example, stopped it (`NOT FOUND TBL NAME: orders`), and so did `FROM purchase_order` beside an entity `PurchaseOrder`.
- Now such a query builds. One with `nativeQuery: false` names entities, and one that is not there is refused with its line as before.
- Checked: `PortTablesTest`, over JPA and MyBatis, Java and Kotlin.
- Files: `SqlQueryInfo`, `PortModelLoader`.
