### Bug Fixes (names - a key called as the generated code calls something of its own)

#### A key may be called `e`, `row`, `found`, `helper` ...
- What happened: the generated methods take the key as a parameter called like the field, beside names of their own. With a key `e`,
  `findById(String e)` had `.map(e -> shown(e, ...))`: `variable e is already defined in method findById(String)`. The same with `found` in the
  controller, `row` where rows are counted, cleared or kept when deleted, `entity`, `refused` and `command` in a lifecycle's command, and with
  `helper`, `repository`, `entityManager`, `mongo` and `service`, the fields those classes read. Java, every store and architecture; the last group, `entity`
  and `command` in Kotlin too.
- Now such a parameter has an underscore behind it, in every generated method alike: `findById(String e_)`, `@PathVariable("e") String e_`,
  `@Argument("e") @NotNull String e_`. The path, the GraphQL argument, the JSON and the column keep the field's name, and any other key
  keeps its parameter's. `RuleText.local` is what names it.
- When upgrading: nothing for a project with such a key that did not compile. One that did (a key `row` or `command` in an entity without what clashes with it) gets
  the parameter renamed; Kotlin code that calls the method with a named argument (`findById(command = ...)`) names `command_`.

#### An event may carry a field called `o` or `other`, and one called `occurredOn` is left out and said
- What happened: a Java event's `equals(Object o)` with `other` in it compared `Objects.equals(o, other.o)` for `@event(Made(o))`: the other event with the text, so two events with the same values were not equal. With
  `@event(Made(occurredOn))` the event declared `occurredOn` twice, its own and the field: `variable occurredOn is already defined`, `conflicting declarations` in Kotlin.
- Now it compares `this.o`, for these two names only. A payload field `occurredOn` is left out with a DSL warning, as other things an event cannot carry: `'occurredOn' is what every event calls the
  moment it was raised; give the field another name`.
- Checked: `KeyKindsTest.aKeyCalledAsTheMethodsOwn`, `aCommandOfSuchAKey`, `FieldKindsTest.anEventOfFieldsCalledAsItsOwn`; `elasticore-behavior` `KindsTest.namesOfTheGeneratedCode`, a key
  `e` with fields `row`, `found` and `refused` in every combination; 199 names as keys of three kinds of entities compiled over the three stores.
- Files: `RuleText.java`, `DddDomainEventRules.java`, and what writes a key's parameter: `ControllerBaseRules.java`, `JpaServiceFileRules.java`,
  `MyBatisServiceFileRules.java`, `MongoServiceFileRules.java`, `ServiceStateRules.java`, `DddCommandRules.java`, `DddRepositoryPortRules.java`,
  `DddMyBatisPorts.java`, `DddMyBatisPortsKt.java`, `DddMongoPorts.java`, `DddMongoPortsKt.java`, `HexUseCaseRules.java`, `GraphQlRules.java`; DSL guide 10.3 (en and ko).
