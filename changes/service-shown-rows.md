### New Features (3.0 code - what a read shows of a row)

#### `shown` and `shownInList`: the last word on each row a read answers
- Why (issue 178): what a reader may see of a row often depends on the row - an anonymous post without its author, a members' post cut to its
  first lines, a hidden comment without its text. A mask per field cannot say it, and overriding `findById`, `findBySearch` and `listBySearch`
  left out `findAll()` without a word.
- Now every CoreService has `shown(row, dto)` and `shownInList(row, dto)`, for the extended service to override. `findById` answers what `shown`
  returns; each row of `findBySearch` (so of `POST /search`, `/export`, the GraphQL list and `findFirstBySearch`), `listBySearch` and `findAll`
  is what `shownInList` returns, which calls `shown` unless it is overridden. Where the search answers a DTO of its own (`@searchResult`) there
  is a second `shownInList` for it, which returns the DTO as it is. JPA, MyBatis, MongoDB; Java and Kotlin; layered, ddd and hexagonal.
- What a create, an update, a command, the sign-in and `GET /me` answer does not pass it, nor does a row nested in another entity's answer. What
  it hides can still be found by a search or a sort of that field, unless the search DTO or `searchCondition` keeps it out: the dev guide says so.
- **On regeneration** the CoreService of every entity with a service gains the methods and calls them where it called the mapper alone
  (`.map(row -> shownInList(row, ShopMapper.toDTO(row)))`). A project that does not override them answers what it answered.
- Upgrading: a service of your own with a method of one of these names is listed by `elcoreMigrationCheck` (the migration guide, "CoreService:
  searchCondition and shown").
- Checked: `elasticore-behavior` `OverriddenServiceTest` - a read, a search, an export, GraphQL and the answers of writes, as the row's
  owner and as the administrator, and a `@searchResult` search - on H2 in JPA and MyBatis, Java and Kotlin, layered and hexagonal; CI
  runs it on MongoDB too.
  `ServiceHooksTest`: every store, language and architecture.
- Files: the ten `*service.tmpl` of `v3/` and `kt/`, `ServiceHooks` (new), `JpaServiceFileRules`, `MyBatisServiceFileRules`,
  `MongoServiceFileRules`, `UpgradeNotes`, `UpgradeSection`, `RulesGenRunner`; dev and migration guides (en and ko).
