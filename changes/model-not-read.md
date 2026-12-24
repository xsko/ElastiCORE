### Bug Fixes (model loading - a model that cannot be read)

#### A model that cannot be read is said with its file, its line and what to write
- Why: `entity:` written as a YAML list, a field without a type, a number for a line, a section with nothing under it - each ended in the
  stack trace of a loader's `ClassCastException` or `NullPointerException`, which named no file. Of 94 malformed models tried, 64 ended so. A
  YAML error named the file, with a stack trace and the parser's state before the reason.
- Now: `* LOAD ERROR: src/main/resources/blueprint/shop/model/club.yml:6: Club.name has no type - write its type and marks on one line, name:
  string(30)`. Every such place of a file is said, and as for a YAML error the build stops, the other files are generated and nothing is
  removed. The line is `file` and `line` in `validate.json`. `schema.yml`, `semantic_model.yml` and `context-map.md`, which are of the whole
  model, stay as they were; a YAML error left them without what the file declares.
- A YAML error says what it means in a blueprint, at the line it is on: a tab, a name without a colon, an indent that fits no line, a second
  `": "`, a quote or a bracket left open, a mark before the type.
- An entity or a DTO that extends itself, by way of its parents, is said (`it extends itself (Club -> Pub -> Club)`), where a
  `StackOverflowError` came.
- `env.yml` too: no `elasticore:` section, no `config:`, a text or a list for one of them, a package that is no text. `blueprint/env.yml` with
  only comments gives nothing, where it stopped the build.
- The 2.x generator says the same words and ends as before, with 1. An application that loads a model itself (`DslLoader`) gets an exception
  with them.

#### What was refused without a reason builds
- An entity whose name is one letter, used as a type (`up: A @ManyToOne`): `type info is not normal. [A]`.
- A section with nothing under it (`dto:` with its entries commented out) declares nothing, as `enumeration:` did.
- A constant with one value that is a number (`LOW: 1`): it is the text of the line, so `01` stays `01`.

#### What was left out without a word is a DSL warning
- `commands:` or `states:` that is no map, a move with nothing after it, an enumeration with nothing under it, `methods:` of a repository that
  is no list, and what follows a line `---`. By the 3.0 generator; the 2.x one, which fails on any DSL warning, takes them as before.
- An enumeration without `fields:` stopped with a `NullPointerException`, in both generators. It is refused with the reason. The DSL
  guide's example with two lifecycles had two of them.
- **When upgrading**: nothing that built stops building. `elcoreValidate -Pstrict` fails on the new warnings. A script that looks for `LOAD
  ERROR <file>` in the output finds `<file>:<line>: LOAD ERROR` there.
- Checked: the 94 models and 26 `env.yml` files, before and after: no stack trace is left, and each that built still does.
  `ModelNotReadTest` (new), `GenerationExitTest` (the 2.x generator), `LoadErrorFailsTest`.
- Files: `DslShape`, `YamlProblem`, `NotReadException` (new), `YamlFileMainModelLoader`, `FileBasedModelLoader`, `RootEnv`, `DslLocations`,
  `PortModelLoader`, `RepositoryModelLoader`, `TypeInfo`, `ModelExtractor`, `RulesGenRunner`, `DslLoader`; the DSL and dev guides (en, ko).
