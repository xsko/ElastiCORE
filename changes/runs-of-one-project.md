### Bug Fixes (generator - runs and migrations)

#### One run after another, or beside another
- Two builds of one project at once run one after the other. They wrote the same files and lost the base of the merge.
- The version of a migration is after the last one there, whatever the clock says. A machine with its clock behind wrote one
  Flyway stops at.
- An edited file that is not in UTF-8 is left as it is, and the run says so and fails. Its letters were replaced.
- An entity renamed by its case alone (`Bomitem` to `BomItem`) keeps its class and the edits, on Windows and macOS.
- A change of a source within the second of the last run is seen, where the file system keeps whole seconds (issue 609).
- `-Pdomain=workshop` is that domain alone, not `shop` too, whose name is in it. A name that is no domain stops the run with the
  names there are.
- The copy of an address taken out of `resource:` is not read. `elcoreValidate` and `elcoreMigrationCheck` write no copy.
- Names do not depend on the language of the machine: under Turkish, `ITEM` became `\u0131tem`.
- Checked: `RunsOfOneProjectTest`, red before.

#### Tables and columns
- An entity whose source does not parse is not a table taken out: no migration is written, and the run says which file to correct.
- SQL Server: a change of whether a column takes NULL does not carry a narrower type with it.
- The root of a MyBatis domain keeps its table whichever domain is generated last.
- The diagram (`elcoreDdl --erd`) has the outbox table of a MyBatis domain.
- `--squash` keeps the comments of the columns.
- Checked: `LostWithoutAWordTest`, `RunsOfOneProjectTest`, `MigrationSquashTest`, red before.
- Files: `RunLock` (new), `RulesGenRunner`, `DdlRun`, `MovedFiles`, `MigrationSquash`, `SchemaDiff`, `JpaSchemaReader`.
