### Bug Fixes (generation - the files it writes into the blueprint)

#### Generation writes the guides, their index, `schema.yml` and the Ossie semantic model only when their content changes
- Why: every `elcore3` (and `elcore`) run wrote the guides it copies into `src/main/resources/blueprint/`,
  `elasticore-guide-index.md`, `blueprint/schema.yml` and, with the Ossie export on, `blueprint/semantic_model.yml`
  again, with the same bytes. A file written again gets a new modification time, which is what a file watcher goes
  by: under `gradle -t` with `bootRun`, the `elcore3` that `bootRun` runs at start rewrote these files and the
  watcher ran one more build in which every task was up to date, and an IDE re-read the files after every build
  (issue 450).
- After: each of these files is written only when its bytes differ from the file on disk; otherwise it is left as it
  is, modification time included. A guide that changed - a new ElastiCORE version, another language, a copy edited by
  hand - is written as before, and so is a `schema.yml` or `semantic_model.yml` whose model changed. One helper,
  `FileWrites.writeIfChanged`, compares the new bytes with the file on disk for all four.
- Not changed: the content of any file. A guide that differs is now written in place rather than replaced
  (`Files.write` instead of `Files.copy(..., REPLACE_EXISTING)`), as `schema.yml` and `semantic_model.yml` already
  were: a read-only copy is reported with the existing warning instead of being replaced, and a copy that is a
  symbolic link is written through to its target.
- Checked: `GuideDeployerTest.theSameGuidesAreNotWrittenAgain` (the guides from the jar) and
  `aGuideThatChangedIsCopiedAgain` (from a checkout), `SchemaFileTest.writtenOnlyWhenItChanges` and
  `OssieSemanticModelFileTest.writtenOnlyWhenItChanges` (all four fail before the change,
  `expected: <2001-01-01T00:00:00Z> but was: <...>`): the files' modification times are set to 2001-01-01, and a
  second run with the same input leaves them so; a changed guide is written again with the index while the other
  guides are not, and a changed schema or semantic model is written. Two runs of `elcore3` on
  `elasticore-template-ddd` write the same `semantic_model.yml`, byte for byte the committed one. `GuideIndexTest`
  and the other Ossie tests pass.
- Files: `FileWrites.java` (new), `GuideDeployer.java`, `GuideIndex.java` (`writeTo`), `SchemaCodePublisher.java`
  (`writeSchemaFile`), `OssieSemanticModelExporter.java` (`write`), `GuideDeployerTest`, `SchemaFileTest`,
  `OssieSemanticModelFileTest` (new).
