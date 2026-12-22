### New Features (DDL - the tables as ChartDB diagrams)

#### `elcoreDdl --erd` writes the tables the DDL is written for as ChartDB diagrams, one for each database
- Why (issue 357): a model is easier to review as an ERD. The first converter (`feature/chartdb`) read the model a
  second time and worked out names, types and keys itself, so its diagram was not the database ElastiCORE generates:
  a table prefix before `@table` left out, no parent table of a JOINED hierarchy, no join, audit or outbox table,
  PostgreSQL enum and composite types the database does not have, and relationships against ChartDB's direction.
- Now: `./gradlew elcoreDdl --erd`, run on demand after `elcore3`, takes `elcoreDdl`'s path and, instead of the
  DDL, writes `build/elasticore/erd/{group}/{db}.json` for each database of each group (the project's by its name, a
  domain's with `ddl.separate: true` by the domain's) from the same `Schema` each `schema-{db}.sql` is written from
  (`ChartDbErd`, in `elasticore-base`), in that database's types (`Database.type`). The model is not read again: the
  tables, columns, keys and foreign keys are the DDL's. It follows `ddl {}` and each domain's `ddl` in env.yml with no
  setting of its own; a project that names no database gets one PostgreSQL diagram. Each domain is an area; a
  relationship's source is the table referenced and its target the table that holds the key, one relationship for
  each column of a key of several; a key that is its table's key or unique is one-to-one. No custom type is written.
  The same schema gives the same file.
- Placement: the tables of each domain are set out in columns inside its area, and a table of no domain (Envers'
  revision table) under the areas. Keeping a layout arranged in ChartDB is left to a later change.
- Unchanged: a build that does not run it writes no diagram and passes nothing of it to the generator; the
  domains of the tables are worked out only for a diagram -
  `elcoreRulesCheck -Pstrict` and `elcoreTreeCheck` are as they were, and no generated source changes. `--erd`
  writes no DDL and no migration. No DSL word is added, and there is no diagram-to-model import, no sidecar file and
  no verify task: the diagram is an output.
- No code of ChartDB's (AGPL-3.0) is used: the colours and the type ids are data tables (`ChartDbLayout`,
  `ChartDbTypes`), taken from the first converter's lists. The numbering of the elements, the key order of the JSON
  and the automatic placement follow that converter's `ChartDbIo.diagram`, `Json.write` and `Layout`, by the author of
  issue 357.
- Checked: `ChartDbErdTest` writes hand-built schemas (columns and types for the four databases, indexes,
  cardinality, numbering, placement, the JSON). `DdlErdTest` runs the option's path: nothing without it; a diagram per
  database of each group and no DDL, with JPA and MyBatis domains, a domain left out and one with a database of its
  own; PostgreSQL when no database is named; the directory and name.
  `SampleErdTest` draws each sample with a committed `schema-postgresql.sql` - the pet store, elasticore-template (its
  committed 2.x code), elasticore-template-ddd and elasticore-template-kt: a diagram for each of the four databases,
  with the tables of each committed `schema-{db}.sql`, and the PostgreSQL one with its columns in order and its
  foreign keys, each from the table referenced to the table that holds the key - and the MyBatis pet store, with the
  tables and columns of its migrations' `schema-state.json`. `ElastiCorePluginTest` checks the option's settings and
  that a run without it gets none of them.
- Files: `ChartDbErd`, `ChartDbLayout`, `ChartDbTypes`, `ChartDbJson` (new), `DdlConfig`, `DdlRun`, `RulesGenRunner`,
  `ElcoreDdlTask` (new), `ElastiCorePlugin`, the env guide's section 9-1 (en, ko), `SampleErdTest`, `ChartDbErdTest`, `DdlErdTest`,
  `ElastiCorePluginTest`.
