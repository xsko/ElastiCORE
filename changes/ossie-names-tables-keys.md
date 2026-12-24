### Bug Fixes (Apache Ossie export - names, `@rollup`, keys, `elcoreValidate`)

#### A name YAML reads as something else is quoted, in the semantic model and in `schema.yml`
- Why: a column named `no` was written `- name: no`, which a reader of YAML 1.1 takes for a boolean, and Ossie's validator refused the
  whole document (`False is not of type 'string'`). So were `on`, `yes`, `off`, `y`, `n`, `null`, `true`, wherever the name stood: a field, a
  key, the source, a dataset (an entity `On`), a relationship, the model.
- Now a name is written without quotes only when it reads back as the same text (`YamlText`). A model name that starts with a digit gets
  quotes too.
- In an expression `on` and `null` are no columns to SQL either, and `2024` is a number: such a column is in double quotes there,
  `sql: "\"on\""`. A column in Hibernate's backquotes (`@column("`order`")`) is written the same way.
- `schema.yml` had the same fault, and a worse one: a label that holds `": "` made the whole file unreadable. The file of the 3.0 code
  quotes what does not read back as it is written. The 2.x generator's file is as it was.

#### A `@rollup` entity is a dataset over the table its rows are in
- Why: `Heavy` with `@extend(Base) @rollup(type=H)` was a dataset over a table `heavy`, which no database has: its rows are in `base`.
- Now `source: base`, with the columns it had, and which rows are its own said as every other row filter is (the spec has none for a
  dataset): `row_filter: "dtype = 'H'"` in the extension, `(rows only where: dtype = 'H')` in the description, `dataset_row_filter: true` on
  its metrics. With an entity that extends it, `dtype IN ('H', 'Huge')`; with a `@jpa:SQLRestriction` of its own, both.
- The column is `dtype`, that of the `@discriminator` field, or that of `@jpa:DiscriminatorColumn`; the value that of the generated
  `@DiscriminatorValue`. Where it cannot be told, the build says so. `JOINED` and `TABLE_PER_CLASS` keep a table for each entity.
- `schema.yml` of the 3.0 code names that table too.

#### A key that holds a reference is exported whole
- Why: `bill: Bill @id @ManyToOne` with `seq: int @id` was `primary_key: [seq]`, which says two lines of two bills are one row. An enum in a
  key was left out the same way.
- Now `primary_key: [bill_bill_id, seq]`, the key the DDL has. A relationship to such an entity joined on `seq` alone; it is left out with a
  warning, and so is a key that holds a reference to it, whose columns are not known here.

#### `elcoreValidate` checks the semantic model as it checks the other generated files
- Why: the export did not run in the check. `-Pstrict` passed a model the build warned of (`[ossie] ...`), and nobody was told of a
  `semantic_model.yml` that was edited or left behind.
- Now its warnings are DSL warnings of the check, in the report and `validate.json` with file and line, and the file is up to date or not.
- **When upgrading**: with `ossie-export`, `elcoreValidate` fails on a `semantic_model.yml` that is not what the DSL exports now - run `elcore3`
  and commit it - and with `-Pstrict` on a warning of the export. A document changes only where one of the names, a `@rollup` entity or such
  a key is in the model. The generated code, the DDL and a project without `ossie-export` are as they were, `schema.yml` but for the names.
- Checked: `validation/validate.py` of apache/ossie main (b683d15) refused the document of a model with all of those names and passes it now;
  the documents of a hierarchy and of such a key pass. `OssieTablesTest` (new) reads each document as YAML 1.1, in the layered and the
  hexagonal code, with what the generated DDL and Hibernate name the tables and the discriminator. `SchemaColumnsTest`, `ValidateTest`.
- Not done: over MongoDB the export is as it was. The generated DDL leaves the reference's columns out of a table that points at an entity
  whose key holds a reference (it says so).
- Files: `OssieSemanticModelExporter`, `OssieSql`, `OssieMetrics`, `EntityTable` (new), `YamlText` (new), `SchemaCodePublisher`,
  `RulesGenRunner`; the rule and migration guides (en, ko).
