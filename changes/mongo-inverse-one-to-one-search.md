### Bug Fixes (v3 MongoDB search - found during #408)

#### The id of an inverse one-to-one no longer stops a MongoDB build
- Why: the search DTO flattens every relation's id onto itself - `card: Card @OneToOne(mappedBy="holder")` gives
  `HolderSrchDTO.cardCardId`, searched by equality (`SpecFactory.flattenIdentity`). The Holder document does not store
  the inverse side of a one-to-one, so `mode: mongo` stopped the build: `card.cardId is not stored in the Holder
  document`. The model is valid under JPA and MyBatis, and the developer wrote no search on it. Because
  `flattenIdentity` gives the flattened id an `@searchable(eq)`, the condition looked written, and #408's rule for
  derived conditions did not reach it.
- After: the id of the inverse side of a one-to-one (`mappedBy`), which the document does not store, is left out of
  the MongoDB Criteria, and the build goes on. A search that sends it anyway is refused with 400 (`Holder cannot be
  searched by cardCardId under MongoDB: the Holder document does not store card, the other side holds it`), in Java
  and Kotlin: run without it, a search - and an update or a delete by condition - would reach documents the caller
  did not name. The build says so (`Holder.card.cardId is not stored in the Holder document - the other side holds
  the relation; ...`) only when the relation carries a `@search` of its own. A flattened id whose relation has no
  `@search` is now marked as a derived condition in the search lines (`MyBatisSearchRules`), from a mark `SpecFactory`
  keeps beside the model (`FieldSpec.flattenedUnsearched`), not in the field's annotations - so every rule that reads
  the DTO, the 2.x-compatible output among them, sees exactly what it saw before. Any other path the document does
  not store - a relation read through `@joinBy` included - still stops the build.
- Compatibility: the models this changes stopped the build before. No generated file changes otherwise.
- Checked: `MongoGenerationTest.anInverseOneToOnesFlattenedIdIsLeftOutOfTheSearch` failed before the fix (exit 1,
  `card.cardId is not stored in the Holder document`) and passes after: the same model builds under MyBatis, builds
  under MongoDB with no condition on `cardCardId` and no warning, a search sending `cardCardId` is refused in the Java
  and the Kotlin repository, the owning side (`Card`) still searches by `holderHolderId`, and with `@search` on
  `Holder.card` the warning is said and the build still passes. `aJoinByRelationsFlattenedIdStillStopsTheBuild` keeps
  the `@joinBy` case as it was.
  `elcore3` on eight sample modules (pet store JPA and MyBatis, template-ddd, -ddd-mybatis, -kt, -kt-mongo, -mongo,
  -mybatis) is byte-identical before and after but for the contract tests of the third change in this batch;
  `elcoreRulesCheck -Pstrict` and `elcoreTreeCheck` are unchanged.
- Guides: `elasticore-env-guide.md` (en, ko), MongoDB search paths.
- Files: `SpecFactory.java`, `FieldSpec.java`, `MyBatisSearchRules.java`, `MongoRepositoryRules.java`,
  `MongoKotlinRepository.java`, `MongoDocs.java`, `MongoGenerationTest.java`, `elasticore-env-guide.md` (en, ko)
