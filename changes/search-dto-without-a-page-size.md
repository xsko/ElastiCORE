### Bug Fixes (search - a declared search DTO without `pageSize`)

#### `OrderSrchDTO: @searchable(entity=Order)` compiles
- What happened: the service of an entity with `@expose` or `@service` pages its search (`searchDTO.getPageable()`), and a search DTO of your own that said no `pageSize` had no such method: `cannot find symbol`, in every store, architecture and language.
- Now it has the page size of the entity's `@expose(30)` or `@expose(pageSize=30, ...)`, else 20, as the search DTO the build derives itself.
- A search DTO of another name (`OrderFindDTO`), which the entity's service does not search by, has no page as before. The code 2.x generates does not change.
- When upgrading: such a project did not compile.
- Checked: `FieldKindsTest.aDeclaredSearchDtoWithoutAPageSize`; `elasticore-behavior` `KindsTest.aKeyOfAnEnumeration` searches by one over HTTP, in every combination.
- Files: `SpecFactory.java`; DSL guide 4 (en and ko).
