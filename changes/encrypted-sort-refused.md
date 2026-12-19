### Bug Fixes (search - sorting by an `@encrypt` field)

#### A sort by an encrypted field is refused, as one by a property the entity does not have
- Why: the guide said an `@encrypt` value sorts "by its ciphertext". The ciphertext has a random IV, so that order
  is not the value's and tells the client nothing true; an application's own cipher (the bean issue 378 proposes)
  may be deterministic and give the value's order away. Issue 378 said on `main` the generated search would refuse
  it; it did not.
- Now: the search DTO's sortable list (`SORTABLE_PROPERTIES` / `sortableProperties()`) leaves out an `@encrypt`
  value - the row's own, a joined row's carried in the response, a `@ref` that reads one - and any blind index
  (`phoneBidx`). `sortCode` / `sortColumn` naming one answers 400 `no-such-property` with the message a property
  the entity does not have gets (`The search cannot be sorted by 'phone'; sort by one of [...]`). GET /schema/info
  `search.sortable` follows. JPA and MyBatis, Java and Kotlin, layered, ddd and hexagonal; MongoDB stops the build on
  `@encrypt` as before. `@sensitive` values still sort.
- A `@sort` default order by an encrypted value stays sortable - every search without a sort answers in it already -
  and gets a DSL warning (`@sort(phone+) of Member orders by phone, which is kept encrypted: ...`).
- The blind index was not sortable before either where the check applies: no DTO carries it. The MyBatis mapper's
  `SORT_COLUMNS` is unchanged; the search DTO's `getSort()` refuses first, as it does for a `@password`.
  A domain whose env.yml names its own `interface.sortable` is not checked, as before (a DSL warning).
- Output change of the v3 bundles on 3.1 (pre-release): only a search DTO whose response shows an `@encrypt` value
  unmasked loses that name from its sortable list (`elasticore-template-ddd`: `SubscriberSrchDTO` drops `phone`).
  A model without `@encrypt` generates what it did: `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED,
  `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Checked: `SortablePathsTest` (own, joined, `@ref`, declared DTO, embedded part, blind index, default order),
  `EncryptFieldTest.aSortByAnEncryptedValueIsNotListed` (JPA and MyBatis x Java and Kotlin x layered, ddd, hexagonal),
  `elasticore-template-ddd` `BoardEncryptTest.aSortByAnEncryptedFieldIsRefused` over HTTP: `phone+`,
  `nickname+,phone-`, `sortColumn=phone`, `phoneBidx+` answer 400 with the same code and detail as `nosuch+`;
  `nickname+` / `nickname-` answer 200 in order.
- Guides: annotation guide 4.2.1 "What a search may sort by" and `@encrypt`, English and Korean.
- Files: `SortablePaths.java`, `SortablePathsTest.java`, `EncryptFieldTest.java`, `BoardEncryptTest.java`,
  `elasticore-annotation-guide.md` (en, ko).
