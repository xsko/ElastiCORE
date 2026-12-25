### Bug Fixes (DTO - `@ref` to a field of a related row, layered JPA)

#### A request that points a relation at another row writes nothing into that row
- What happened: `buyerNo: long @ref(buyer.buyerId)` and `buyerTitle: string(20) @ref(buyer.title)` in the DTO of a sale that points at buyer 1, Anna. A client read the sale, changed `buyerNo` to 2 and sent
  the whole back, as a form does: 200, and buyer 2 was called Anna. So did 3.0 and 2.x.
- Now such a field is written only where the request leaves the relation where it was: it names no row, or the one the relation points at already. This is asked before anything is set. A request that points at
  another row, and a create, say which row is meant, not what it is called. It holds for every way a DTO names the row (the key by `@ref`, a nested DTO, the field of a `@joinBy`), for the parts of the
  related row's value objects, and in `PUT`, `PUT /batch`, an update by a search and GraphQL, which all go through the one mapping.
- The answer shows the row the relation points at now, as the next read does. With a nested DTO it echoed what was sent; with a `@joinBy` relation it showed the row before, or none on a create
  (ddd and hexagonal too: the service reads the row back after the save, as it does for a relation held by its id).
- A nested DTO that names the row the relation has (`buyer: {buyerId: 1}`) no longer keeps `buyerTitle` from being stored, which the answer said it was.
- **When upgrading:** a request that changed the relation and a related field at once, and a create that set one, no longer change the related row: change it by its own API. MyBatis, MongoDB, ddd and
  hexagonal wrote no related row before either, and the 2.x-compatible output is 2.x's.
- Checked: `RelatedRowWriteTest`; `elasticore-behavior` `RelatedRowTest` in every combination, where JPA and MyBatis answer alike; over HTTP on H2, layered JPA: a key by `@ref`, a nested DTO, `@joinBy` and
  `@OneToOne`, each in `PUT`, `PUT /batch` and a create, with the same key, another one, none and `null`; through GraphQL and an update by a search with the same key and another one.
- Files: `MapperBaseRules`, `DddReferenceRules`; annotation guide "@ref(fieldPath)", migration guide (en, ko).
