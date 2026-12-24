### Bug Fixes (3.0 code - an entity's description)

#### An entity's description reaches the OpenAPI tag and the semantic model
- Why (issue 569): an entity is described with `desc:` or after ` | ` on its meta line (`-- Repair order | One row for each repair`).
  The 3.0 code read neither: the controller's `@Tag` and the dataset in the semantic model had the label or nothing.
- Now the controller's `@Tag` description is the entity's, and the dataset's `description` is the label, then ` - ` and the description.
  `desc:` wins where both are there; a text of several lines is written on one. Java and Kotlin, every architecture and store.
- **On regeneration** the `@Tag` line of a described entity's controller and its dataset change. An entity without a description
  generates what it did. The code 2.x generates is unchanged; a semantic model written beside it has the description too.

#### An entity with a description and no label is named by the build
- Why: a name written under `desc:` is not the label, so the TypeScript client had no `XxxMeta` for the entity and a screen no title.
  Nothing said so.
- Now one line for each domain, in the notes at the end of the run: `[elcore3] crm: DescOnly - a description (desc:) and no label. The
  label, the title on a screen, goes after -- on the meta line: DescOnly: meta: entity ... -- <label>`. It is a note, not a DSL
  warning: `elcoreValidate -Pstrict` does not fail on it.
- The DSL guide (en and ko) says what the text on the `meta:` line and `desc:` do.
- Checked: `DescribedEntityTest` (five tests: the three spellings, quotes, a backslash, a dollar and two lines, Java and Kotlin, the
  semantic model, the note). The issue's model, generated with 3.1.0-rc5 and with the change, compiles on Spring Boot 4.1.2.
- Not covered: a field's text after ` | ` is still not in the semantic model, and `blueprint/schema.yml` has `desc:` only.
- Files: `MetaInfo.describedAs`, `EntitySpec`, `SpecFactory`, `ControllerBaseRules`, `RuleText`, `OssieSemanticModelExporter`,
  `RulesGenRunner`, `v3/control.tmpl`, `kt/control.tmpl`; DSL guide.
