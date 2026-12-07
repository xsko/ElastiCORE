### Bug Fixes (DSL warnings - an annotation without its closing bracket)

#### An annotation whose `(` is not closed is a DSL warning that names the field
- Why (issue 449): `name: string(50)! @length(min=2 -- name` gave no warning and exit code 0, and the DTO got
  `@Size(max=50)` - the minimum was gone. The brackets of an annotation are optional to the loader, so with no `)` that
  closes them the bare `@length` was read and the text after its `(` skipped.
- Now: while the 3.0 rule engine loads the model (`elcore3`, `elcoreValidate`, `elcoreRulesCheck`), an annotation on
  an entity or DTO field line, or on an entity or DTO `meta:` line, whose `(` the loader could not close is a DSL
  warning, said once: `[shop] Product.name: @length( is not closed - its arguments are not read`. Being a DSL
  warning, `elcoreValidate -Pstrict` fails on it. The check is the loader's own reading: it is said exactly when the
  arguments were not read, so a `(` or `)` inside a quoted value the loader reads (`@pattern("^(A|B)[0-9]+$")`, issue
  267) is not said.
- Unchanged: generated output - the check only stores a warning. The 2.x generator (annotation processor, `elcore`)
  does not say it: it fails the build on any DSL warning, and a project that built there yesterday must build today.
- Checked: `UnclosedAnnotationWarningTest` - an unclosed bracket on a field, a `meta:` line and a DTO field is said
  once each, the quoted brackets of other lines are not; `elcoreValidate -Pstrict` fails on it and passes once the
  brackets are closed. Both failed before the change. `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `AbstractModelLoader`, `EntityModelLoader`, `DataTransferModelLoader`, `UnclosedAnnotationWarningTest`.
