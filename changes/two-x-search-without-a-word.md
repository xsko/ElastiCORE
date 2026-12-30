### Bug Fixes (2.x generator - search)

#### A bare `@search` on what is no text compiles
- Why: on an enumeration, a number or a date it was a pattern of a text (`setSpec(sp, "state", searchDTO.getState())`), which
  takes a String.
- Now: an equality, or `in` for a list, as in the 3.0 code. Every other line is written as it was: what changes did not compile.
- Checked: `TwoXMongoTest` (new: the 2.x generator over MongoDB), `ValuePartSearchTest`; `elcoreRulesCheck` 158/0/2 and
  `elcoreTreeCheck` 0/0/0.
- Files: `MapperSrcPublisher`, `MapperSpecRules`.
