### Bug Fixes (MyBatis and MongoDB - a search DTO and a whole relation or value object)

#### The build goes on where nobody asked to search by the whole of it
- What happened: `mode: mybatis searches the row and the rows it joins; buyer is further than that` (MongoDB: `buyer is not stored in the Sale document`) stopped the build of a
  model that searched by no such thing. A search DTO took the relation (`buyer: Buyer`) or the value object (`home: Spot`) over from
  - the entity, when it says `@dto`: the loader marks each of its fields as searched. So a declared `SaleSrchDTO` with one field stopped the build;
  - the entity, when the declared search DTO says `@expose`;
  - an `@abstract` parent, with no search DTO declared at all: a relation in the parent of an `@expose` entity was enough. (#581 did this for a value object alone.)
- Now those search DTOs have neither, in Java and Kotlin, layered, ddd and hexagonal, and nothing is said. JPA, which compares a row with a row, keeps both, as in the 2.x-compatible output.
- What the model does ask for still stops the build - `@search` on the relation or the value, a field of the search DTO with it - and the message ends with what to write:
  `such as its key: declare buyerBuyerId in the search DTO with @search(eq) @ref(buyer.buyerId)`, or `such as a part of it: declare homeCity in the search DTO with @search(eq)
  @ref(home.city)`.
- A `@search` on a value object was left out without a word of the search DTO an entity is generated with, in every store: a DSL warning says so now.
- **When upgrading:** none of these models built under MyBatis and MongoDB. One that did, with a second search DTO beside the `<Entity>SrchDTO` the service searches by, loses such a property of that second
  class, which no query reads there. `elcoreValidate -Pstrict` fails on the new warning: the `@search` it names did nothing, take it off.
- Checked: `WholeRowSearchTest` (the three ways in, eight combinations of store, language and architecture, the TypeScript client; all but the JPA cases fail without the change),
  `ValueObjectFieldsTest`, `EncryptFieldTest`; a value of an `@abstract` parent found by a part of it over HTTP on H2, and the relation's key and title in the query; `elasticore-behavior`
  `ValueSearchTest`, whose entity has a value of its own and a relation in its parent.
- Files: `SearchDtoBaseRules.java`, `MyBatisSearchRules.java`, `MyBatisMapperRules.java`, `MongoRepositoryRules.java`; annotation guide 4.2 (en, ko).
