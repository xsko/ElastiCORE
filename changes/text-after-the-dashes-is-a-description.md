### Changes (DSL - the text after `--`)

#### Nothing in the text after `--` is read any more: it is a description, whatever it holds
- Why: the DSL guide says the text is taken as written. A text with an `@` was not: the rest of the line was read for annotations, in 2.x and up to 3.1.0-rc5. So `note: string(60) -- not @readonly` was read-only,
  `meta: entity -- not @expose` had a REST API, and an address in a text (`-- ask admin@acme.com`) cost the field its label.
- Now the 3.0 code reads the annotations before the `--` alone, on every line: of an entity, a DTO, an enumeration, a port, a method, a parameter. The text is the label as it is written, an `@` in it too.
- Most such texts only point at an annotation: `slug: string(80)! -- part of the address (unique by the @Index of the entity)`. The word was read on the field, where it makes no index, so all it did was to cost the field its label:
  the API's description, the comment of the entity's field and of the search DTO said `slug`. They have the text now, and the build names the line once.
- A word of the DSL in such a text did something until now, so the build says each line, with what is no longer so:
  `[shop] Item meta: the text after -- is a description: @expose in it is not read (it was until 3.1.0-rc5), so Item has no REST API by it. If it is meant, write it before the --, else without the @`.
  An `@` that is no word of the DSL is text, and nothing is said.
- A `--` inside the brackets of an annotation is part of its value and begins no text: `@pattern("^[a-z --]+$") -- a slug`. That was so only where an `@` came after it. `@default("a -- b")` alone on a line was cut inside the quotes: the field had
  no default, and its label was `b")`. It has its default now, and the label it has without a text.
- An application that loads DSL files of its own (`DslLoader`) reads the text as the build does: as a description, and as 2.x did where the nearest `env.yml` above the file that says `publisher.rules` names `jpa-springboot`. It read annotations in
  it before, and such a text gave no description (`field.getDescription()`). A file without such an `env.yml`, one from a URL, and a project that says `output = 'v2'` in its build alone are read as the 3.0 code reads them.
- **When upgrading:** what such a word did is gone from the code: an API, a guard, a column. `elcoreMigrationCheck` lists the lines under "The text after -- is a description" and counts them, for a project 2.x generated too; a Kotlin project has them from
  the build. Write the annotation before the `--` where it is meant, those that guard or hide first. `elcoreValidate -Pstrict` fails on the warning. The code 2.x generates (`output = 'v2'`, or a domain whose rules are `jpa-springboot`) reads the text as it did.
- Checked: `LineTextTest`: every kind of line, Java and Kotlin, three stores; the 2.x generator and a domain that keeps the 2.x code; the TypeScript client; both reports; the same file through the build and through `DslLoader`, by path and by classpath. Some 50 texts on every kind of line, generated with and without the `@`:
  the same code but for the label.
- Files: `LineText.java` (new), `AbstractModelLoader.java`, `DataTransferModelLoader.java`, `EnumerationModelLoader.java`, `PortModelLoader.java`, `RepositoryModelLoader.java`, `DslLoader.java`, `RulesGenRunner.java`, `UpgradeSection.java`,
  `MigrationPreview.java`; DSL guide 2 and migration guide (en and ko).
