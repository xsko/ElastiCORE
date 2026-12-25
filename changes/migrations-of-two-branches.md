### Bug Fixes (migrations - a merge of two branches, and a key to a renamed entity)

#### Two branches that each wrote a migration
- Why: the env guide and the message of a `schema-state.json` with merge markers said to take the state of the later branch and to build again. That state does
  not have the change of the other branch, so the build wrote it a second time: `ADD COLUMN memo` once more, for a database that has the column.
- Now both say what works: keep the migrations of both, delete the state, and build once with `-PddlBaseline`. The state starts from the merged model, which
  the migrations of both together make, and the next change is a migration as before. As after any baseline, a foreign key or index made before the merge that a
  later model drops waits for review; its name is the one in the database.
- Checked: `DdlMigrationTest.twoBranchesGoOnFromTheModelOfBoth` merges two histories so and runs all of it on H2, over JPA and MyBatis.

#### A key to an entity that is called otherwise waits for its rows
- Why: `Club` renamed to `Team` is a new, empty table and the old one to review. The key of another entity's rows was made to point at the new one in the same
  migration, `ALTER TABLE fan ADD CONSTRAINT fk_fan_club ... REFERENCES team`, which fails with the first row that has a club.
- Now that statement waits for review with the `DROP TABLE`, and says why: `team is new and empty: move the rows there first`. The key to the old table is dropped
  as before, so that the application can store new rows. A key from a new column, or from a new table, is made as before.
- Checked: `DdlMigrationTest.aKeyToATableThatIsNewAndEmptyWaits`, with rows on H2.
- Files: `SchemaDiff`, `DdlRun`; env guide.
