### Bug Fixes (DTO - a relation and the words on it)

#### A word on a relation that hides it or closes it holds for its key and its nested row
- Why: `agent: Buyer @ManyToOne @jsonignore` stands in the DTO as two properties, the nested row `agent` and its key `agentBuyerId`. `@writeonly`, `@readonly` and `@view` on the relation held for both, `@jsonignore` and
  Jackson's own annotations (`@dto:...JsonIgnore`, `JsonProperty(access = ...)`, one named in env.yml) for neither, though they do on any other field.
- Now both have what the marks and the native annotations of the relation say together, and so has the identity `ddd` and `hexagonal` hold it by: in answers, in what a create and an update take, in the export, in a sort and in
  GraphQL's types. The input type of GraphQL has no key of a `@readonly` relation any more, which was never written.
- A field the DTO shows of a related row (`agentTitle @ref(agent.title)`) is read alone where the relation itself is hidden, and one of a value object that no request sets is, too.
- `@updatable(false)` on a relation: in `layered` over JPA the join column did not say it, so a `PUT` moved the relation, while the guide and the generator said it would not. It is `@JoinColumn(updatable = false)` now, as the
  identity of `ddd` and `hexagonal` and MyBatis had it, and in `layered` the mapper writes the relation, by its key or by its row, only where the row has none, so that the answer of an update shows the one it keeps. The request goes on
  answering 200.
- A DTO that declares the key of a relation itself (`agentNo: long @ref(agent.buyerId)`) has what `@writeonly` and `@view` on the relation say, by whatever name; of a `@jsonignore` relation it is shown, with a DSL warning, as any
  field a DTO declares again. The warning is given for `@dto:JsonIgnore` and `@dto:JsonProperty(access = WRITE_ONLY)` now too, on a relation or a field: a
  `-Pstrict` build that passed stops on it.
- The key of a `@writeonly` relation is no property of the search DTO of `layered` any more, unless the relation says `@search`, as with any `@writeonly` field and as in `ddd` and `hexagonal`.
- **When upgrading:** a client that read such a relation, its key or its row, or that sent its key, no longer does. If it should, take the word off the relation; `@writeonly` hides it and still takes the key, `@readonly` shows it
  and takes none.
- Checked: over HTTP on H2 a relation, declared by the entity and taken over from an `@abstract` class, and a plain field got each word, alone and combined, in layered and
  `ddd` over JPA and MyBatis, Java and Kotlin: what an answer and a page show, what a create and an update set, what a search narrows and a sort takes, are the same of
  the relation, of its key and of the field. With `@access(admin)`, `@owner` and the words above the declared and the inherited relation answered a create, an update and a read alike in
  layered, `ddd` and `hexagonal`. `RelationWordsTest` of `elasticore-behavior` sends them in every combination.
- Files: `FieldAccess`, `GuardMarks`, `SpecFactory`, `IdReferences`, `WriteGuardRules`, `JpaEntityBaseRules`; annotation and migration guides (en, ko).
