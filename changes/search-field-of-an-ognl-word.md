### Bug Fixes (MyBatis - a searched field called `in`, `not`, `gt` ...)

#### A searched field may be called by a word of OGNL
- What happened: the search read the field as `<if test="s.in != null">`, and `in` is a word of OGNL, the language MyBatis reads its tests in. The code compiled, and every search of that entity, with the
  field or without, ended with a `BuilderException`. `mode: mybatis`, Java and Kotlin, each architecture; the words are `in`, `not`, `or`, `and`, `eq`, `neq`, `lt`, `lte`, `gt`, `gte`, `shl`, `shr`, `ushr`, `xor`, `band`, `bor`.
- Now it is `s['in']` for these words, in a test, a bind and a list. Any other field is read as it was.
- When upgrading: nothing. A search of such an entity did not run.
- Checked: `FieldKindsTest.aSearchedFieldCalledAsOgnlSays`; `elasticore-behavior` `KindsTest.namesOfTheGeneratedCode` finds a row by a field `gt`, in every combination.
- Files: `MyBatisMapperRules.java`.
