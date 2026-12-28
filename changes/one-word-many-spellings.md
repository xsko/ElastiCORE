### Bug Fixes (every store, layered, ddd, hexagonal)

#### Every spelling of a DSL word does what the word does
- Why: some words have more than one spelling (`@id` and `@pk`, `@joinBy` and `@joinField`, `@search` and `@s`), and some rules asked for one of them. A
  field with another spelling was read by one part of the generated code and not by the next: the entity had the key, and the DTO of a relation to it
  did not.
- Now the loader of the 3.0 code gives a field the first spelling beside the one it has, for `@id`, `@search`, `@dtype`, `@joinBy`, `@readonly` and
  `@writeonly`; and the semantic model takes `@description` as `@desc`. The table of where a word is read says so where a rule reads another spelling
  there (`@s` on a relation, `@dto` on a command field), and the code 2.x generates does not change.
- Not the same: `@nn` and `@required` on a relation held by its id over MyBatis and MongoDB, and `@db` over MongoDB. The build says both.
- **When upgrading:** a model that has only first spellings generates what it did. One with another spelling gets the code the first spelling
  generates, in every Java mode:
  - `@pk`: the key of the relation in the DTOs, the search DTOs and the mapper of what points to the entity; `@jsonview(auto)`; the factory
  - `@joinField`: `@onDelete` and `@count` of the relation go by the field it names
  - `@dtoType`, `@dto` on a field: the mapper
  - `@s`, `@srch`, `@filter` on a relation in ddd and hexagonal: the search
  - `@description`: the semantic model
- Checked: `OneWordManySpellingsTest` (new): the model of elasticore-behavior and one with every such word, generated once for each spelling, file by
  file, Java; `SilentWords` in its modes.
- Not run: an application with the other spellings over HTTP, and the generated Java of the MyBatis and MongoDB modes compiled.
