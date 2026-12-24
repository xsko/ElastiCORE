### New Features (3.0 code - a condition of the application's own on every search)

#### `searchCondition`: one method of the extended service narrows the page, the list, the count, the export, and the delete and update by a search
- Why (issue 394): "published posts only", "not those of members I blocked", "my posts" are rules the server decides for every search. An
  override of `findBySearch` had to build the query again, and to repeat the `@access` check and the owner's narrowing, which are private to
  the CoreService - in each method it overrode.
- Now every CoreService has `searchCondition(searchDTO)`, which returns null. The extended service overrides it and returns the store's own
  type: a JPA `Specification`, a MongoDB `Criteria`, or - over MyBatis - a `Map` whose values the mapper's XML reads as `c.name` in
  `<sql id="searchCondition">`, a fragment the build writes empty. Java and Kotlin; layered, ddd and hexagonal.
- It is asked after the `@access` check and before any query, so it may refuse (401, 403, 400), and it is ANDed to what the search asks for and
  the caller may see: an `OR` in it does not reach another owner's rows. It holds in `findBySearch` (`POST /search`, `/export`, GraphQL,
  `findFirstBySearch`), `listBySearch`, `countBySearch`, `delete(searchDTO)` and `updateBySpecification(dto, searchDTO)`. It is not asked by
  `findById`, `findAll()`, `updateBySpecification(dto, Specification)` or the queries of `repository.yml`.
- What the request says to it (`mine`) is a field the search DTO declares, the entity does not have, and `@search` is not on: `mine: boolean`.
  Not `@searchBypass`, which takes the field out of the search DTO - the annotation guide says so now.
- An update by a search still needs a condition of the request's own: with one of the application's and none of the request's it is refused,
  in every store. (Without one of the application's, `updateBySpecification(dto, searchDTO)` over JPA does what it did: an empty search updates
  every row, where MyBatis and MongoDB refuse it.)
- **On regeneration**, for every entity with a service: the CoreService gains the method and calls it. Over MyBatis the mapper's `findBySearch`
  and `countBySearch` take `@Param("c")` last (Java keeps the old signatures as default methods, Kotlin gives it a default value) and the XML
  gains the empty fragment and `<if test="c != null">` in its `where`. Under ddd and hexagonal over MyBatis and MongoDB the query port has the
  search methods with the condition too, and the old ones as default methods. A project that does not override it runs the queries it ran.
- Upgrading:
  - A service of your own with a method of that name: `elcoreMigrationCheck` lists it (the migration guide, "CoreService: searchCondition and
    shown"). A class of yours that implements a query port over MyBatis or MongoDB has three methods more to write, Java code that calls a
    Kotlin mapper passes the condition, and a Mockito stub of the old signatures is not what the service calls.
  - JPA: `updateBySpecification(dto, searchDTO)` of an entity with `@access` checks who asks first. A caller who may not update is told so
    (401, 403) where the DTO also names a key or breaks a rule of its own, which was told before.
  - `@count`: a delete by a search recounts for the rows it has found, where it ran the search a second time to find them.
- Checked: `elasticore-behavior` `OverriddenServiceTest`, which overrides the method in the generated service: H2, JPA and MyBatis, Java and
  Kotlin, layered and hexagonal, over HTTP and GraphQL. CI runs the same tests in the four MongoDB combinations, on a server it starts.
  `ServiceHooksTest`: every store, language and architecture. On Spring Boot 4.0.10 the dev guide's examples compile over JPA (Java and
  Kotlin 2.2.21), and the Kotlin ones over MyBatis and MongoDB.
- Files: the ten `*service.tmpl` of `v3/` and `kt/`, `mybatis_repository.tmpl`, `ServiceHooks` (new), `MyBatisMapperRules`, `DddMyBatisPorts`,
  `DddMyBatisPortsKt`, `DddMongoPorts`, `DddMongoPortsKt`, `ServiceAccessRules`, `CountRules`, `UpgradeNotes`, `UpgradeSection`,
  `RulesGenRunner`; dev, annotation, env and migration guides (en and ko).
