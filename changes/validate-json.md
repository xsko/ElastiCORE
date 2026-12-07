### New Features (elcoreValidate - a report for tools)

#### `elcoreValidate` writes `build/elasticore/validate.json` next to `validate.md`
- Why (issue 400): `validate.md` is written for a person. CI annotations, an IDE, the agent kit's hooks or the live
  model's check had to parse its prose, or the console, to learn what failed.
- Now: the same findings, one JSON object each, from the same lists `validate.md` is written from - nothing is
  computed again. Top level: `version` (1), `result` (`PASSED` / `FAILED`, as the exit code), `strict`,
  `generationFailed`, `reasons` (the reasons `validate.md` gives), `counts` and `findings`. A finding has `kind`
  (`modelCheckFailure`, `stale`, `noLongerProduced`, `migration`, `conflict`, `dslWarning`, `edited`, `notChecked`,
  `removedDsl`, `note`), then `file` (relative to the project) or `message` (the text the build prints), `fails` (it
  fails this run) and `strictFails` (it fails a run with `-Pstrict`). DSL warnings are listed with their text - in
  `validate.md` they are only counted - so the unknown-annotation warning (issue 399) and the unclosed-bracket
  warning (issue 449) reach a tool as they are printed. The format is versioned: within version 1 a field or a kind
  may be added; one renamed, removed or given another meaning raises it. A run that stops before it reports leaves no
  earlier `validate.json`, as it leaves no earlier `validate.md`.
- Unchanged: `validate.md`, byte for byte (the pet store's `-Pstrict` report compared against main), the console
  lines, the exit code, and every generated file. No code per warning and no YAML line yet: warnings are sentences
  raised in many places; a `code` and a `line` can be added within version 1 later.
- Checked: `ValidateTest` - a clean project (version 1, `PASSED`, no finding, every count 0, `validate.md` as
  before), a DSL warning and an unclosed bracket (findings with the console's text, `fails` only with `-Pstrict`,
  `validate.md` as before), a stale file and files no longer produced (findings with their paths, the same as
  `validate.md`'s), and a run that stops removing an earlier `validate.json`; all four failed before the change.
  `elcoreValidate` on the pet store sample, with and without `-Pstrict`.
- Files: `ValidateJson` (new), `RulesGenRunner`, `ElastiCorePlugin` (the task description), `ValidateTest`, rule guide
  (en, ko).
