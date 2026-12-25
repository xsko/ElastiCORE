### Bug Fixes (2.x-compatible output - a declared search DTO)

#### The rule set `jpa-springboot` searches a declared search DTO of an `@dto` entity by the fields 2.x does
- What happened: an entity with `@dto` and a search DTO declared for it, `SaleSrchDTO @searchable(entity=Sale)`. The 2.x generator searches by the fields the search DTO declares and those of the entity with
  a `@search` of their own. The rule engine's 2.x-compatible output searched by every field of the entity, the key, relations and value objects included: other files than 2.x's.
- Now it writes the search DTO, its imports and the mapper's `toSpec` as 2.x does. The 3.0 code is unchanged: it searches by all of them, over every store.
- **When upgrading:** a project whose 2.x code the rule engine writes (the rule set `jpa-springboot`, or `elcore3` run by hand under `output = 'v2'`; the build of such a project runs the 2.x generator, whose files do
  not change), with such an entity and search DTO: a request that sends one of the other fields is no longer narrowed by it. Declare the field in the search DTO, or give it a `@search` on the entity.
- Checked: `SearchDtoFieldOrderTest`, which writes each model with both generators and compares the files (`@dto @expose`, `@dto`, `@dto @service`, an `@abstract` parent with `@dto`); `elcoreRulesCheck`'s
  comparison on a copy of the template with such a model: 1 DIFF before, none now; the template itself is as it was.
- Files: `SearchDtoBaseRules.java`, `MapperSpecRules.java`, `SpecFactory.java`; annotation guide 4.2 (en, ko).
