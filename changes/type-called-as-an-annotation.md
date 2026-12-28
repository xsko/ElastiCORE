### Fixed (3.0 code - a type of the model called as an annotation of the generated code)

#### A value object called `Size` compiles beside the `@Size` of a text
- Why: some annotations are written as fixed lines (`@Size(max=9)`, `@Getter(AccessLevel.NONE)`), and their import took
  the name from the model's own type: no class that had both compiled.
- After: where the model has a type of that name, such a line has the annotation in full, as the others had already.
- Existing projects: a model without such a type generates what it did. The 2.x-compatible output is not touched.
- Checked: `GeneratedNamesTest`.
- Files: `AnnoCode`, `SourceCode`.

### Internal

#### `GrpcClientDeadlineTest` waits for the call to reach the server
- Why: on a busy machine it stopped the server before the client had reached it, and failed once in CI.
