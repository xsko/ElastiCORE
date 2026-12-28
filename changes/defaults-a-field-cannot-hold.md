### Fixed (3.0 code - `@default`)

#### A default the field cannot hold is said at its line
- Why: `state: Status @default(Status.OM)`, `many: int @default(few)`, `day: date @default(2026-01-31)` and a default on a
  relation were written into the class as they are, and it did not compile. Nothing was said of them.
- After: the build stops at the line and says what the field takes: the constants of the enumeration, a number, true or
  false, `now` or an expression. An expression of the language (`Integer.MAX_VALUE`, `java.time.LocalDate.of(2026, 1, 31)`)
  is written as before.
- A field a DTO copies from another domain's entity, whose enumeration of the name is another one in the DTO's domain, has
  no default any more: it named a constant that is not there. The build says so of the field already.
- A quote in a text (`@default(it is "so")`), and a dollar in Kotlin, is written so that the literal holds it.
- A sum of numbers (`int @default(60*24)`), `null` and `1_000.5` are written as they are. `Long.MAX_VALUE` and `1e3` do not
  get an `L` or a `.0` after them any more, which did not compile.
- A date or a time of a DTO starts empty whatever its default says, as before; the build says so now.
- Existing projects: a default that compiled is written as it was. The 2.x-compatible output is not touched.
- Checked: `DefaultChecksTest`.
- Files: `DefaultChecks` (new), `DefaultValueLiteral`, `RulesGenRunner`; annotation guide `@default` (en, ko).
