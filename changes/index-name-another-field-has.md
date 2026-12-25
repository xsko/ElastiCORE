### Bug Fixes (`@Index` beside an enumeration's `@column`)

#### An index is on the column it names
- Why: an `@Index` that names an enumeration by its field or by the column it had until 3.1 is on the column of `@column` now, unless another field has that name for its column. That was
  asked of `grade_code` alone: with `level: string(24) @column(gradeCode)` and `gradeCode: Role @column(level)`, `@Index(columnList="gradeCode")` was on `level`, the
  enumeration's column, and `columnList="grade_code"` on the other. Now both are on `grade_code`.
- Also: `sideCode: Role @column(SIDECODE)` with `@Index(columnList="sideCode")` was an index on `side_code`, which is no column. It is on `sidecode`.
- Checked: `NamedColumnsTest.theOldNameSpelledAsAProperty`, over JPA and MyBatis.
- Files: `NamedColumns`.
