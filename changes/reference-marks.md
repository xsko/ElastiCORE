### Bug Fixes (3.0 code, ddd and hexagonal - a reference to another root)

#### `@editable` and `@behavior` on a relation hold for the identity it is held by
- Why: `buyer: Buyer @ManyToOne` is held as `buyerId`, which had the relation's `@updatable(false)`, `@access(admin)` and `@writeonly`, and not these two.
  With `@editable` a `PUT` that sent another `buyerId` was refused (422); with `@behavior` a create took the `buyerId` of the request, though
  the guide says that no request sets such a field.
- After: `@editable` opens `buyerId` to `PUT`; with `@behavior` only the root's own methods set it.
- **When upgrading**: a create of an entity whose relation is `@behavior` no longer takes the reference from the request. Take the word off where it should.
- Checked: `ReferenceMarksTest`; `elasticore-behavior` `InheritedFieldsTest` changes the issuer of a grant.
- Files: `IdReferences`; annotation and migration guides (en, ko).

#### `@nn` and `@required` on a reference held by its id are its key's, over JPA
- Why: `desk: Desk @nn` is held as `deskId`, whose field said nothing of it: a create without the desk reached the database and was refused there.
- After: they say what `desk: Desk!` does. The column is `NOT NULL`, as it was, and a create without a `deskId` is a 400. Over MyBatis and MongoDB
  the build goes on saying to write the `!`.
- Checked: `TwoFieldsOneColumnTest`, `UnreadWordsTest`.
- Files: `IdReferences`, `TwoFieldsOneColumn`.
