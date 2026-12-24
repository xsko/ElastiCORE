### Features (Apache Ossie export - `AGG(dataset.metric)`, one-to-one)

#### A metric over two entities reads each dataset's metric by name
- Why (issue 348): a metric of the model may read a dataset's metric by name since apache/ossie #703. The export repeated the whole
  expression of each metric it is made of, so a definition stood in the document twice.
- Now, with `rules = ['ossie-export']`, `ordersPerCustomer: orderCount / customerCount` is in `semantic_model.yml` as
  `CAST(AGG(PurchaseOrder.orderCount) AS DECIMAL(38, 10)) / NULLIF(AGG(Customer.customerCount), 0)`.
- Written out in full as before, because Ossie allows `AGG` nowhere else over a table: a metric made of its own dataset's metrics
  (`averageOrder`), one made of another metric of the model, and one made of a metric its dataset refused. So is an expression the portable
  language cannot say (an entity named by a word of a query, `Update`), which goes out as an `ANSI_SQL` entry: no database has `AGG`.
- **When upgrading**: the same numbers and the same names. A tool that reads the SQL text of a metric over two entities has to take `AGG`. No
  DSL change; a metric over one entity, the generated application and a project without `ossie-export` are as they were.
- Not done: the `where` of a metric stays `CASE WHEN` inside the aggregate and is not the `FILTER (WHERE ...)` the spec also has
  (apache/ossie #382), because SQL Server does not take `FILTER`.

#### A one-to-one reference says so in the semantic model
- Why: a relationship may declare its cardinality since apache/ossie #794. Without one it is many to one, which a `@OneToOne` is not.
- Now the relationship of a `@OneToOne` reference has `cardinality: OneToOne`, and its join column is in the dataset's `unique_keys` unless a
  key says it already. Every other relationship is `ManyToOne`, the spec's default, and is written as before, with no line for it.
- The other upstream change the issue waits for, `dialects` renamed to `nonportable_dialects` (apache/ossie #817), is in 3.1.0-rc1 already.
- Checked: the exports of the pet store and the three samples pass `validation/validate.py` of apache/ossie main (b683d15) with no warning, and so
  do documents generated for the cases above. `MetricsTest` runs every exported metric of the pet store on H2, `ordersPerCustomer` among them
  with each `AGG` as a query on its own table, and compares it with the value counted from the entities. `everyMetricRunsOnTheDatabase` runs it
  on PostgreSQL, Oracle and SQL Server in CI. In the ddd sample the database has a unique index on every `OneToOne` join column.
  `OssieMetricScopeTest`, `OssieCardinalityTest` (new).
- Not covered: under MyBatis the generated DDL has no unique index for a `@OneToOne` reference, so there the model's word is all that says it.
- Files: `OssieMetrics`, `OssieSemanticModelExporter`; the pet store's `metrics.yml` (`ordersPerCustomer`, new) and its guide page; the
  samples' `semantic_model.yml`; the DSL and rule guides (en, ko).
