### Bug Fixes (DSL warnings - `@invariant`)

#### An `@invariant` whose condition cannot be read is a DSL warning, not a promise left out without a word
- Why: the condition grammar of `@invariant` reads one field against a number (`total >= 0`, `items.size > 0`),
  `field notNull` and `field notEmpty`. A condition outside it - a typo such as `stock >> 0`, or two fields compared,
  `startDate <= endDate` - was left out of the `XxxInvariants` listener, and nothing said so: the build passed, the
  generated file had no trace of it, and `elcoreValidate -Pstrict` counted 0 DSL warnings, so a rule the model
  declares was checked by nothing. Found by building a project on 3.1.0-rc2 with `@invariant(stock >> 0, '...')`
  beside a readable `@invariant(stock >= 0, '...')`: the second was generated, the first was not, without a line in
  the output. The class comment said the run tells it in the generated source; no code did. The annotation guide
  said "dropped silently", and its box "Where to use it?" gave two fields compared (`startDate <= endDate`,
  `discount <= totalAmount`) as what `@invariant` is for - a reader following it wrote a rule that was never checked.
- Now: under ddd and hexagonal, for Java and Kotlin, each declaration of a root that the grammar does not read is said
  once:
  `UiOrder: @invariant(startDate <= endDate, 'two fields') cannot be read, so nothing checks it. A condition is one
  field against a number (total >= 0, lines.size > 0), 'field notNull' or 'field notEmpty'; a rule over two fields
  (startDate <= endDate) goes in the behaviour class or a domain service (annotation guide, "Condition syntax").`
  The build goes on as before - one typo does not stop a domain generating - and, being a DSL warning,
  `elcoreValidate -Pstrict` fails on it. The guide's box now says what the grammar reads and that a rule over several
  fields goes in the behaviour class or a domain service; "Condition syntax" shows the warning.
- Unchanged: generated code. The TypeScript client's `violations()` is not where it is said: it is a courtesy check,
  and the server's listener is what keeps the promise. Layered, where `@invariant` is not generated (as the guide
  says), says nothing new.
- Checked: `UnreadInvariantTest` - a typo and two fields compared are said once each in Java and in Kotlin, a readable
  one is not said and is still in `UiOrderInvariants.java`, a root with only readable ones says nothing, and
  `elcoreValidate -Pstrict` ends with 1 on it and 0 without `-Pstrict`. Its first two tests failed before the change.
  `ConditionComparisonTest`, `ContractTestsTest`, `MessageLabelsGenerationTest`, `MyBatisGenerationTest`,
  `ShopModelTest`, `GuideCoverageTest`. The samples' `@invariant`s are all readable (`price > 0`, `items.size > 0`).
- Files: `DddInvariantRules`, `UnreadInvariantTest`, annotation guide (en, ko).
