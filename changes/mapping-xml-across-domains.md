### Bug Fixes (`mapping: xml` - a model of several domains)

#### A relation into a domain with `mapping: xml` compiles
- What happened: with `mapping: xml` a domain's `Q` class stands on its persistence side, and another domain's `Q` named it beside the entities: `package
  com.acme.base.domain.model.Q does not exist`. JPA, Java and Kotlin, each architecture. It depended on the other domain's setting, not on the domain's own.
- Now it names the class where that domain has it: the persistence namespace, or the repository's.

#### An enumeration of a domain with `mapping: xml` in an entity mapped by annotations
- What happened: `mapping: xml` takes an enumeration's converter out of it (`Grade.EntityConverter` becomes `GradeConverter` on the persistence side), and an entity of a domain without the setting went on naming the old
  one: `cannot find symbol class EntityConverter`.
- Now `@Convert` names the other domain's `GradeConverter`.
- An annotated domain and one with `mapping: xml` together, or the setting in both, are now generated, compiled and started the same.
- When upgrading: nothing. A project with such a model did not compile.

#### ddd: a value object of another domain is no longer called another context's row
- The warning `Order.shipTo refers to Place of another domain - another bounded context. Keep its identity in a column (e.g. placeId)` was said of a value object, which has no identity. It is said of an entity only.
- Checked: `OtherDomainTypesTest.aRelationGoesOnInTheOtherDomainsQ`, `anEnumOfADomainWithItsMappingInXml`; two domains with a relation, a one-to-one, a value object, an `@abstract` parent, an enumeration and a search through the relation, the setting in none, one, the other and both, Java and
  Kotlin, layered, ddd and hexagonal: compiled, and in Java started on H2 with a row written and found through the relation.
- Files: `QBaseRules.java`, `KotlinQRules.java`, `JpaEntityBaseRules.java`, `DddReferenceRules.java`, `RulesGenRunner.java`.
