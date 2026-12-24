### DSL warnings (every mode, and the 2.x generator)

#### A DSL warning says the file and the line it points at
- Why (issue 527): a warning named the domain, the entity and the field (`[shop] Order.status: ...`), so the blueprint was searched
  by hand to fix it.
- Now the place is in front of the text: `src/main/resources/blueprint/shop/order.yml:42: [shop] Order.status: ...`. The path is
  relative to the project - a module's folder comes first in a multi-module build - in the `path:line` form terminals and IDEs link.
  The text after it is what it was. The same for what the model check refuses (the build stops on it), the notices of DSL that is no
  longer read or is deprecated, and what the Ossie export says of `metrics:` and fields. The 2.x generator says it too.
- Placed: field, `meta:`, `states:`, `commands:`, `enumeration:`, `metrics:`, `port:`, `repository:` and `dto:` lines, and a setting
  of a domain's `env.yml` or of `blueprint/env.yml`. A generated DTO's field is at the entity's line, an inherited one at the parent's.
- A wrong line is worse than none: a warning about more than one line, about a name two declarations have, or that quotes an
  annotation the line does not have, has no location. A file YAML cannot parse (`LOAD ERROR`) is said as before, with the parser's
  line in the text.
- `build/elasticore/validate.md` lists the DSL warnings (it only counted them), and a finding of `validate.json` about one line has
  `file` and `line` beside its `message`. The format's `version` is still 1.
- The files are read a second time, for their lines, only in a run that has a warning to place. What is loaded and generated does not change.
- **When upgrading:** a script that looks for a line starting with `[domain]` in the output looks behind `file.yml:12: `, or reads
  `validate.json`, whose `message` is the text alone.

#### A word ElastiCORE does not read is said with the version that reads
- Why: `@x is not an annotation ElastiCORE reads` gave a word of a newer release a typo guess.
- Now it ends with `(this is ElastiCORE 3.1.0; a word of a newer release needs that release)`.
- Checked: `DslLocationsTest` (each section, comments, texts over several lines, CRLF, quoted keys, several files and modules, names
  declared twice), `DslWarningLocationTest` (the runs for JPA, MyBatis and MongoDB, Java and Kotlin, and the 2.x generator),
  `ValidateTest`.
- Files: `DslLocations` (new), `ConsoleLog`, `ModelCheck`, `AnnotationWords`, `AbstractModelLoader`, `YamlFileMainModelLoader`,
  `ModelExtractor`, `RulesGenRunner`, `ValidateJson`, `OssieSemanticModelExporter`; annotation, DSL, rule and migration guides.
