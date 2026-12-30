### Bug Fixes (generated code)

#### A key or a version marked `@primitive` is given by the store
- Why: the mark is of the DTO, whose key is 0 where a request has none. The create left that 0 in the row: MongoDB and MyBatis
  stored a row under the key 0, and JPA refused it.
- Now: a create draws the key and starts the version as it does without the mark - JPA, MyBatis and MongoDB, layered, ddd and
  hexagonal, Java and Kotlin, and for the members of an aggregate.
- Checked: `PrimitiveKeyTest` (12 combinations), red before; the behaviour applications.

#### A search with `@fetchjoin` over a long text, a JSON or a binary column
- Why: it asks for its rows with `SELECT DISTINCT`, and Oracle does not compare a CLOB (ORA-00932), PostgreSQL a `json`.
- Now: without `DISTINCT` where the entity, or what is fetched with it, has such a column. Each row still comes once.
- When upgrading: a condition of your own that joins a list, on such an entity, is written with `exists`.
- Checked: `FetchJoinTest`, red before.

#### Shapes that did not compile, or did not answer
- Kotlin ddd and hexagonal: a field two rules close has one setter (issue 604).
- A relation marked `@behavior @objectref` is left alone by the mapper (issue 605).
- A value object all of whose parts are `@writeonly` is answered as `{}`; it was a 500 (issue 606).
  In the GraphQL schema the type of the answer is without it, and the input has it; it stopped `elcoreGraphQl`.
  Checked: `GraphQlSchemaWriterTest`, red before, and the behaviour applications.
- A field inherited from an entity of another domain, whose type both domains declare, is said (issue 607).
- A contract test sends the code of an enumeration of another domain, not the name of its constant (issue 608).

#### Requests
- A GraphQL update may send a part of the row, as over REST. The keys and what a create needs stay required there.
- A command that stores the key of a reference (`assign(agentId)`) checks that the row is there, as a create does.
- `sortCode` without a sign sorts ascending: `name` is `name+`.
- An update or a delete that names no row is answered with 400 and the name of the key.
- The build says of an entity with commands and no version that two of them at once are not told apart.
- The outbox relay says that its order holds within a batch, and in one instance.
- Checked: `LostWithoutAWordTest`, `WriteAnswerTest`, red before.
