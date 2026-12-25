### Bug Fixes (3.0 code, ddd and hexagonal - a reference to another root)

#### `@editable` and `@behavior` on a relation hold for the identity it is held by
- Why: `buyer: Buyer @ManyToOne` is held as `buyerId`, which had the relation's `@updatable(false)`, `@access(admin)` and `@writeonly`, and not these two.
  With `@editable` a `PUT` that sent another `buyerId` was refused (422); with `@behavior` a create took the `buyerId` of the request, though
  the guide says that no request sets such a field.
- After: `@editable` opens `buyerId` to `PUT`; with `@behavior` only the root's own methods set it.
- **When upgrading**: a create of an entity whose relation is `@behavior` no longer takes the reference from the request. Take the word off where it should.
- Checked: `ReferenceMarksTest`; `elasticore-behavior` `InheritedFieldsTest` changes the issuer of a grant.
- Files: `IdReferences`; annotation and migration guides (en, ko).
