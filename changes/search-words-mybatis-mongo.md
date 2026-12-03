### Features (v3 search - `@search(words:...)` under MyBatis and MongoDB)

#### One search box is searched under `mode: mybatis` and `mode: mongo` too, as the JPA code searches it
- Why (issue 410): `keyword: string(50) @search(words:name, description, category.name)` was applied only by the JPA
  code (Java, Kotlin). Under MyBatis the build warned `@search(words: ...) is not searched under mode: mybatis` and left
  the condition out; MongoDB read the same search block and left it out too, with the same warning. The search box
  matched every row (changes/schema-info-search.md: the MyBatis pet store with a words search DTO turned on returned all
  16 products).
- Now, with no DSL change:
  - The text is split by the JPA code's rules (`Words.of`: on white space, the ideographic space too, each word once,
    the first five) in the runtime, shared by elasticore-springboot3 and -springboot4: `Rows.words(text, databaseId)`
    (MyBatis: each word lower-cased, its `%`, `_` and `!` escaped - and `[` on SQL Server - between two `%`) and
    `MongoText.words(text)` (MongoDB: each word a case-insensitive regex of the word as written, `MongoText.quote`).
  - MyBatis (layered, ddd, hexagonal): the mapper XML writes per word an `AND ( ... OR ... )` of
    `LOWER(column) LIKE #{w} ESCAPE '!'` over the paths - the row's own and embedded columns, a joined row's through the
    join the mapper already has (LEFT), and a collection's rows (`@OneToMany(mappedBy)`) through
    `EXISTS (SELECT 1 FROM <table> wN WHERE wN.<key> = t.<id> AND LOWER(wN.<column>) LIKE #{w} ESCAPE '!')`, live rows
    only where the member is `@deleted`. A path further than that (a relation of a joined row, a relation of a
    collection's row) is a DSL warning and left out; with none left the build goes on with a DSL warning naming the
    field - the search box matches no condition and narrows nothing - and the condition is left out.
    `hasCondition` (an update or delete by condition) counts it only when the text has a word.
  - MongoDB (Java, Kotlin): the repository's `Criteria` adds per word an `$or` of regexes over the stored paths - values,
    embedded values and members the document holds (`lines.sku`) - all `$and`-ed with the other conditions. A path
    through a reference (`customer.name`) is a DSL warning and left out: the document stores only the other one's id;
    with none left it is a DSL warning, as under MyBatis. The paths are property paths, as every other condition's: Spring Data maps them.
  - `GET /schema/info` (`schemaInfo: model`) says `op: words` and the fields the query looks in, under MyBatis and
    MongoDB as under JPA.
  - The DSL check no longer drops a path through a relation the DTO carries as another type
    (`lines: List<OrderLine> @OneToMany(mappedBy="order") @dtype(List<OrderLineDTO>)`, `lines.sku`): it said
    `lines is not a relation` and left the path out, under JPA too.
- Before and after: a project without `@search(words: ...)` generates the same files. A MyBatis or MongoDB project with
  it gains the condition in its mapper XML or `Criteria`: **a search that returned every row now narrows** to the rows
  holding every word. A MyBatis or MongoDB project whose words paths the mode reaches none of builds as before, now with a DSL
  warning that says the search box narrows nothing.
  A JPA project whose words path crosses a relation with `@dtype` now searches it. 2.x output is unchanged.
- Checked:
  - Generation (`SearchWordsTest`): the mapper XML of layered, ddd and hexagonal MyBatis (own, embedded, joined, EXISTS
    over a `@dtype` collection), a path MyBatis cannot reach, the MongoDB `Criteria` in Java and Kotlin, a reference
    path, no path reached (both modes warn and leave it out), the JPA mapper over a `@dtype` collection. `SchemaSearchTest`,
    `SchemaInfoGenerationTest` (`op: words` under MyBatis and MongoDB). Runtime `RowsTest`, `MongoTextTest` on Boot 3 and 4.
  - Over HTTP (MockMvc) on H2: the MyBatis pet store's `ShopFlow.oneSearchBoxFindsEveryWordInAnyField` (joined row,
    case, `%` and `_` as written, the ideographic space, with another condition) and `elasticore-template-ddd-mybatis`'s
    `DomainOnDatabase` "one search box ..." (EXISTS over the sub-categories, a `text` description); both run in `dbTest`
    on PostgreSQL, Oracle and SQL Server, which were not available locally.
  - MongoDB: the templates generated and compiled (Java and Kotlin) with a words search DTO, temporarily; their tests
    need Docker, which was not available locally.
  - Without `words` the five MyBatis and MongoDB samples generate byte-identical files; `elcoreRulesCheck -Pstrict`
    158 MATCH / 0 DIFF / 2 ACCEPTED; `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `rules/mybatis/MyBatisSearchRules.java` (`WORDS`), `rules/mybatis/MyBatisMapperRules.java`,
  `rules/mongo/MongoRepositoryRules.java`, `rules/mongo/MongoKotlinRepository.java`, `rules/SchemaSearch.java`,
  `rules/verify/SpecFactory.java`; elasticore-springboot3 `mybatis/Rows.java`, `mongo/MongoText.java`; guides
  `elasticore-annotation-guide.md` 4.2.2 and `elasticore-env-guide.md`, en and ko; samples: the MyBatis pet store's
  `ProductSrchDTO` and `ShopFlow`, `elasticore-template-ddd-mybatis` `CategorySrchDTO` and `DomainOnDatabase`; tests
  `SearchWordsTest`, `SchemaSearchTest`, `SchemaInfoGenerationTest`, runtime `RowsTest`, `MongoTextTest`.
