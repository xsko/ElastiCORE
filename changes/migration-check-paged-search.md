### Improvements (moving a 2.x project - a search that turns from a List into a Page)

#### `elcoreMigrationCheck` lists the calls of a `findBySearch` that becomes a `Page`, and the guide says it
- Why (issue 570): 2.x writes `findBySearch` of an entity with neither `@expose` nor `@service` with a `List`, and its controller's
  `search` with an array. For the move such an entity takes `@expose` or `@service`, and both then answer a `Page` - as 2.x itself does
  for an entity with one of them. A call that needs a `List` does not compile, but a loop or `.stream()` does and sees the first page
  only. Neither the migration guide nor the check said it.
- Now the check compares the services and controllers on disk with what the build writes. Where a `List` becomes a `Page` it lists, under
  "Also", the lines of your code that use `findBySearch` of that service, and the controller whose `search` answers a page object. Lines
  that 2.x generated are left out. It compares files of the same name, so a move from 2.x's Java to Kotlin is not listed. What is
  generated does not change.
- The migration guide (en and ko) has a row for it in "2.x code: what to fix when you move from it": `listBySearch(searchDTO)` returns the
  `List`.
- Checked: `PagedSearchesTest` (eight tests) and `MigrationCheckTest.aSearchThatTurnsFromAListIntoAPageIsSaid`, on a project the 2.x
  generator writes. In a project of its own on Spring Boot 3.5.9, moved from `output = 'v2'` to `'v3'`, the check named both calls and the
  controller before the build.
- Files: `PagedSearches` (new), `RulesGenRunner`; migration guide.
