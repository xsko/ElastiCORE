### Bug Fixes (DSL - words and settings)

#### A value that is none of its words is said, and a word is read in any case
- Why: `jsonview`, `outbox`, `archTest`, `mapping`, `httpPort`, `@jsonview(...)`, `@abstract(...)`, `@updatable(...)`
  and others take one of a few words. Another word was read as the default without a line in the build, and `FALSE` or
  `Entity` was not read as `false` or `entity`.
- Now: the build names the setting or the annotation, what was written and the words it takes. The words of a `meta:` line are
  read in any case. `enable: "false"`, in quotes, turns a domain off as `false` does.
- Now: `@env:name` is read where no blank stands before it (`string(20)@env:phone`), and an annotation the generator has no use
  for as it stands is said: `@timeout(5000)`, which names none of connect, read, write and response, `@index(state)` without a
  `columnList`, a port without methods, a field name that is no name.
- When upgrading: a build can print warnings for lines that were passed over before. The 2.x generator reads the lines as it did.
- Checked: `LostWithoutAWordTest`, red before.
- Files: `AnnotationValues` (new), `DslKeys`, `AbstractModelLoader`, the loaders of entities, DTOs, enumerations and ports.
