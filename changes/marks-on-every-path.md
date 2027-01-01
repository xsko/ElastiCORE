### Bug Fixes (v3 - marks and levels)

#### `@password`, `@writeonly`, `@owner` and `@access` hold on every way to a value
- Why: a mark was looked up under one name. A DTO made from several things, a path of a `@ref` and a relation joined on a marked
  field reach the same value by another one.
- A DTO with `@searchResult` or `@searchable` takes the marks of the entity it answers for, whatever else it is made from
  (`@extend`, `@template`). One with several entities in its `@template` takes those of each.
- A DTO field that reads through a `@writeonly` relation or value object is `@writeonly`, as one that reads a `@writeonly` field is.
- The key of a relation joined (`@joinBy`) on the `@owner` field or on an `@access(admin)` field is that field's to say: for anyone
  but the administrator a create leaves it out and an update keeps what is stored.
- The key of a relation joined on the row's own key is written only into a row that has no key yet.
- Who may do an operation is asked before the row is read, in a get, an update, a delete and a command: 401 or 403 whether the row is
  there or not.
- **Upgrading:** a caller who may delete only their own rows gets a 404 from `POST /delete` for a row that is not there, where it
  was a 200; so does code of your own that calls the service's `deleteById`. Whoever may delete any row gets the 200 as before.
- Checked: `GuardedPathsTest` over HTTP in the twelve combinations of `elasticore-behavior`, `GuardedPathsModelTest`. The 2.x output is unchanged (rules check 158 / 0 / 2, tree check 0 / 0 / 0).
- Files: `GuardMarks`, `SpecFactory`, `ServiceAccessRules`, `ServiceStateRules`, `DddCommandRules`, `MapperBaseRules`, the service
  templates, the annotation guide (en, ko).
