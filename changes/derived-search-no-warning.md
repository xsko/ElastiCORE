### Bug Fixes (v3 MyBatis and MongoDB search - issue 408)

#### A search condition `@expose` derived, and the mode cannot apply, is left out without a warning
- Why: `@expose` gives every field without a `@search` a derived condition (text by pattern, dates by range,
  everything else by equality), as does any search DTO for the fields it inherits from an `@expose` one. Under `mode: mybatis` a `@formula` field then warned `a @formula field is not
  searched`, and a blob warned `is a large value ... searched by text only`. Under `mode: mongo` a `@formula` field
  and a collection of values warned the same way. The developer wrote no search on these fields, so the warning asked
  for nothing they could do, and `elcoreValidate -Pstrict` failed on it (`elasticore-template-mybatis`,
  `elasticore-template-ddd-mybatis`).
- After: a derived condition the mode cannot apply is left out silently. A `@search` the developer wrote on such a
  field keeps its warning. The search lines `MyBatisSearchRules` hands to the mapper rules mark a derived condition
  with a fifth word, `derived`; `MyBatisMapperRules` reads it for the large-value warning, and both mapper rules drop
  it before they write anything.
- Compatibility: no generated file changes - these conditions were already left out of the mapper XML and the
  MongoDB Criteria. There are only fewer warnings.
- Checked: `MyBatisGenerationTest.aConditionExposeDerivedThatMyBatisCannotApplyIsLeftOutSilently` and
  `MongoGenerationTest.aConditionExposeDerivedThatMongoCannotApplyIsLeftOutSilently` failed before the fix and pass
  after; `MyBatisGenerationTest.aWrittenSearchMyBatisCannotApplyStillWarns` and the written half of the MongoDB test
  keep the warnings. The generated files of `elasticore-template-mybatis` (69), `elasticore-template-ddd-mybatis`
  (203) and `elasticore-sample-petstore-mybatis` (103) are byte-identical before and after.
- Files: `MyBatisSearchRules.java`, `MyBatisMapperRules.java`, `MongoRepositoryRules.java`,
  `MyBatisGenerationTest.java`, `MongoGenerationTest.java`
