### Bug Fixes (moving to the 3.0 code - the 2.x code of a 3.x release)

#### A project whose 2.x code a 3.x release wrote moves as one 2.x generated
- Why: `output = 'v2'` of a 3.x release writes the code 2.x writes, stamped with its own version (`//ecd:..._V3.1`). When such a project changed to `output = 'v3'`,
  the stamp was taken for the 3.0 code's. A generated file with an edit was left as the 2.x code (`SKIP(user-modified)`, `still stamped`), where the same project
  from 2.2 has its edit merged into the 3.0 file; and `elcoreMigrationCheck` listed what 3.1 changes from 3.0 instead of what the first 3.0 build does.
- Now, while the project has no merge base (`.elasticore/generated-base.zip`), the comment above a class says which code it is: the 2.x code and the 3.0 code word it
  differently, and have in every release. The 2.x code is read as the base of the edited files, and the check reports the first 3.0 build.
- With no `output` set at all, such a project is no longer rewritten without a word: the build stops and asks for `output = 'v2'` or `'v3'`, as it does for code 2.x wrote.
- **When upgrading**: nothing to do for a project that has not moved. One that moved with 3.1.0-rc5 or earlier may still have edited files that start with `//ecd:` and
  hold the 2.x code: delete each, build, and put your edit back.
- Checked: a project written by 3.1.0-rc5's 2.x generator and the same one by 2.2.260703, each with a method added to a generated service: both are merged now, with the
  same statuses and the same report. `GeneratedMergeTest`, `MigrationCheckTest` and `DefaultGenerationTest`, where the 3.0 code stamped without merging is not taken for 2.x's.
- Files: `RulesGenRunner`, `GeneratedCache`; migration guide.
