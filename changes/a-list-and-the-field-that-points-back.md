### Bug Fixes (relations)

#### A list whose entity points back needs no `mappedBy`
- Why: `lines: List<Line>` without `mappedBy`, where `Line` has a field of the type of the owner, was two relations
  to JPA: the column of `Line`, and a table of pairs beside it. The rows written with the one were not in the other.
- Now: the first such field of the item is read as `mappedBy`, and the build says which. A list that keeps its table of pairs
  says so with `@jpa:JoinTable`, and `@ManyToMany` stays one. MyBatis, which refused the shape, reads it too.
- When upgrading a project with such a list over JPA: the migration has a DROP of the table of pairs, set apart for review.
  Where the table has rows, copy them into the column of the item first.
- `@onDelete(setNull)` on a required reference stops the build with the reason, however it is said to be required (`Post!`,
  `@required`, `@nn`, `@notnull`): the column takes no NULL.
- Checked: `LostWithoutAWordTest`, red before; the behaviour applications.
- Files: `BackReferences` (new), `RulesGenRunner`, `MyBatisSql`.
