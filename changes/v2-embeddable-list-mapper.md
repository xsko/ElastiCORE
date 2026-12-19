### Bug Fixes (2.x generator and 2.x-compatible output - mapper, issue 475)

#### An `@embeddable` whose DTO a field holds as a list keeps its list methods, so the mapper compiles
- Why: since #492 the 2.x-compatible mapper writes no `to<X>DTOList` / `to<X>List` for an `@embeddable`, as 2.x
  writes none. Both still wrote the call for a field `infos: List<BusinessInfo> @ElementCollection
  @dtype(List<BusinessInfoDTO>)` - `setVal(from.getInfos(), to::setInfos, isSkipNull, e->toBusinessInfoDTOList(e,c))`
  - so the domain mapper did not compile. A model and its generation must always build; copying 2.x's compile
  error is not following 2.x.
- After: when a DTO field of any loaded domain holds an `@embeddable`'s DTO as a list (`@dtype(List<XDTO>)` or the
  type `List<XDTO>`), the embeddable's section has the list methods an entity's has, in the 2.x generator and the
  2.x-compatible output alike (one decision, `ListMappedDtos`). Without such a field there are none, as before.
- Not changed: the 3.0 Java and Kotlin mappers always had these methods; their output is the same.
- Who sees it: only a model with such a field, whose mapper did not compile before. The template has no
  `@embeddable @dto`, so `elcoreRulesCheck -Pstrict` (158/0/2) and `elcoreTreeCheck` (0/0/0) report what they did.
- Compiled: the 2.x, 2.x-compatible and 3.0 layered output of that model compile with `javac` against the
  template's classpath.
- Checked: `InheritedKeyTest.anEmbeddableHeldAsAListKeepsItsListMethods` fails before the change (the 2.x and
  2.x-compatible `CrmMapper` call `toBusinessInfoDTOList` and declare none); now the 2.x, 2.x-compatible and 3.0
  mappers declare both list methods and the 2.x-compatible `CrmMapper` is the 2.x generator's, stamp aside.
  `theIssuesModelWritesWhat2xWrites` still finds no list methods for an embeddable no field holds as a list.
- Files: `ListMappedDtos.java` (new), `MapperSrcPublisher.java`, `MapperAssembleRules.java`, `EntitySpec.java`,
  `RulesGenRunner.java`, `InheritedKeyTest`.
