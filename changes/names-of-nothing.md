### Bug Fixes (DSL - a name that names nothing)

#### `repository: order:` beside the entity `Order` is said, with the nearest name
- Why: a name of the model was looked up and, when nothing had it, left at that. The queries of `repository: order:` or `Ordr:` were written
  nowhere; a relation with `@joinBy(custmerId)` got a column of its own; `@OneToMany(mappedBy="ordr")` was written as it stood;
  a DTO of `@template(Ordr)` had the fields of its own alone.
- Now each is a DSL warning in the 3.0 code: `src/main/resources/blueprint/shop/model/order.yml:41: [shop] repository order: no entity has the name -
  did you mean Order?; its queries are written nowhere`. An entity of another domain is named with it: its queries stand there.
- Looked up: the entries of `repository:`, `@aggregate`, `@rollup(entity=)`, `@OneToMany(mappedBy=)`, `@joinBy`, `@fk`, the field at the end of
  `@ref` and `@snapshot`, `@template`, `@searchResult`, a field with `@search` of a declared search DTO, and the field an enumeration's `@db` and
  `@json` name. `methods:` under a DTO is said too: they are an entity's. A field's type, `@extend`, `@searchable`, `@owner` and `@sort` were said.
- Not looked up: a name with a dot or a domain in front of it (`com.acme.Order`, `shop:Order`).
- **When upgrading**: the generated code is the same. `elcoreValidate -Pstrict` fails where such a name stands.
- Checked: `UnresolvedNamesTest` (new); 86 projects, none of which gets one of these warnings.
- Files: `UnresolvedNames` (new), `RulesGenRunner`, `DslKeys`; the DSL guide (en, ko).
