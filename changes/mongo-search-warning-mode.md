### Bug Fixes (v3 MongoDB search warnings)

#### The search warnings under MongoDB name mode: mongo
- Why: MongoDB reads its search conditions through the same rules as MyBatis (`MyBatisSearchRules`), so a `@search`
  on a `@formula` field said `a @formula field is not searched under mode: mybatis - it is not a column of the table`
  under `mode: mongo`. `@search(words: ...)` said `under mode: mybatis` too, and a search on one element of a
  collection said `not written for MyBatis`.
- After: the generator tells the rules which mode they read for (`MyBatisSearchRules.MODE`, set for the MongoDB run),
  and the three warnings name it: `under mode: mongo - it is not a value of the document`, `under mode: mongo`,
  `not written for MongoDB`. Under MyBatis they read as before.
- Compatibility: warning text only. No generated file changes.
- Checked: `MongoGenerationTest.whatTheSearchSaysUnderMongoNamesMongo` failed before the fix (`under mode: mybatis`)
  and passes after; `SchemaInfoGenerationTest.theSearchAsEachModeAppliesIt` now expects the mode it runs under.
- Files: `MyBatisSearchRules.java`, `RulesGenRunner.java`, `MongoGenerationTest.java`, `SchemaInfoGenerationTest.java`
