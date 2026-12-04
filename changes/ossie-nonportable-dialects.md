### Fixes (Apache Ossie export)

#### A subquery `@formula` is exported under `nonportable_dialects`, the key Ossie renamed `dialects` to
- Why: apache/ossie #817 (merged 2026-12-01) renamed an expression's `dialects` list to `nonportable_dialects`, with no
  alias. The validator on Ossie's main now refuses the old key ("Additional properties are not allowed ('dialects' was
  unexpected)"), so the export of a model with a subquery `@formula` failed validation. Other expressions (the
  top-level `sql`) were not affected, and neither were the committed sample exports, which have no subquery formula.
- After: the one `ANSI_SQL` entry of a subquery `@formula` is written as
  `expression: {nonportable_dialects: [{dialect: ANSI_SQL, expression: "..."}]}`. The entry itself is unchanged.
  The rule guide (en, ko) shows the new key and says when it changed.
- Compatibility: the Ossie export of a model with a subquery `@formula` changes one key. No generated code changes.
- Checked:
  - `OssieFormulaDialectTest` asserts the new key and that the old one is gone; `OssieExportTest`, the guide tests and
    the pet store `MetricsTest` pass.
  - Against Apache Ossie main (f426089, 2026-12-03): the pet store export with a subquery `@formula` field in the
    exporter's form passes `validate.py`; the same field under `dialects` fails with the error above.
- Files: `OssieSemanticModelExporter.java`, `OssieFormulaDialectTest.java`, `MetricsTest.java`,
  `elasticore-rule-guide.md` (en, ko)
