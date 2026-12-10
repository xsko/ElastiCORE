### Bug Fixes (2.x-compatible service - a child of a composite-key entity)

#### The service of a child without a key of its own wraps the key it inherits in its parent's `<Parent>Identity`
- Why (issue 509): `PairChild: entity @expose @extend(Pair)`, where `Pair` declares two `@id` fields, has no key of
  its own. The 2.x-compatible `PairChildCoreService` imported `PairChildIdentity` and called
  `findById(new PairChildIdentity(leftId ,rightId))`, a class nothing writes, so the output did not compile. 2.x writes
  `PairChildIdentity` without fields - Lombok then makes two no-argument constructors, which does not compile either -
  and even filled in, Hibernate gives the child its root's id type, `PairIdentity`, and refuses another
  (`Supplied id had wrong type`). Following 2.x would keep the error, so the service now names the class of the model
  that declared the key, which is written.
- Before: `import io.acme.crm.entity.PairChildIdentity;` ... `findById(new PairChildIdentity(leftId ,rightId))`.
- After: `import io.acme.crm.entity.PairIdentity;` ... `findById(new PairIdentity(leftId ,rightId))`. The same for a
  `@rollup(entity=Pair)` child without a key of its own, whose service reads through `Pair`'s repository.
- `EntitySpec.identityClassName()` is the one answer: the entity's own `<Entity>Identity` when it declares a key, or
  else that of the one model every inherited key field comes from. An entity that declares its composite key, and
  every model without such a child, generates what it did; the 3.0 code writes no repository, service or controller
  for such a child and does not change.
- Not covered here: the 2.x-compatible output still writes no `PairChildRepository` (issue 475, point 4), so the
  repository helper does not compile yet; a parent in another domain is imported from the child's entity package.
- Checked: `ServiceCompatFileTest.inheritedCompositeKey_isWrappedInTheParentsIdentity` and
  `inheritedCompositeKey_ofNoSingleModelKeepsTheEntitysName`, `RollupParentTest.aChildOfACompositeKeyIsFoundByItsParentsKeyClass`
  (generated through `RulesGenRunner`); all fail without the change. Against H2 with Hibernate 6.6.53 (a throwaway
  test, not committed), `findById` of a `PairChild extends Pair` found the row by `new PairIdentity("a", "b")` and threw
  `IllegalArgumentException: Supplied id had wrong type` for a `PairChildIdentity` with the same fields.
  `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck`
  0 differ / 0 missing / 0 extra.
- Files: `EntitySpec`, `JpaServiceCompatFileRules`, `ServiceCompatFileTest`, `RollupParentTest`.
