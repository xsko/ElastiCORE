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

#### Nothing in the semantic model names a column the export leaves out
- Why: `customerId: long @writeonly` beside `customer: Customer` left the column out of the fields and still wrote the relationship on it, and
  Ossie refuses a document that names a field its dataset does not have. The same with `@password` and `@encrypt`; only `@sensitive` was
  looked at. With `@joinBy`, or `@column` on the reference, the column came back as a field: a value marked as never read was offered.
- Now a reference that joins on such a column is not exported as a relationship and its column is no field, whichever mark leaves it out, and
  the build says `[ossie] Ticket.customer joins on customer_id, which is @writeonly - the relationship is not exported.`
- A reference marked `@sensitive` left out its join column in the layered code only. The ddd and hexagonal code gives a reference a field for
  its identity (`customerId`), and that field was exported. It is left out now, as the guide says, and a metric over it is refused.
- `@nooutput`, the other name of `@writeonly`, was exported. It is left out too, and a metric over it is refused.
- A reference or an embedded value marked `@writeonly` is in `omitted_columns` by its columns (`customer_customer_id`); it was by the
  field's name, so a unique key over the column stayed. A key marked so (`@id @writeonly`) is no `primary_key`, and a reference to it is
  not exported, nor its join column.
- A reference with `@column` beside a field that has its identity's name and a column of its own (`product: Product @column(product_ref)`
  and `productCode: string(20) @column(own_code)`) joined on a column that was no field either. The join column is a field now.
- With a naming dictionary (`elasticore { naming { } }`) all of these are the dictionary's names, in its letter case.
- **When upgrading**: such a column or relationship is gone from `semantic_model.yml`. To keep it, take the mark off. A model without
  these marks on a reference, its identity or a key, and without `@nooutput`, is exported as it was.
- Checked: `OssieLeftOutColumnsTest` (new): every mark, `@joinBy`, another case, an embedded value, a marked reference and a marked key, in
  the layered and the hexagonal code, each document read for a name that is no field or is left out. Documents of these cases pass
  `validation/validate.py` of apache/ossie main; the layered one failed with seven errors before. `PhysicalNamesTest`: under a dictionary
  the columns exported, left out and joined on are those of the DDL, no more and no fewer.
- Files: `OssieSemanticModelExporter`; the rule guide (en, ko).
