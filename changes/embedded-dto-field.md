### Bug Fixes (v3 layered JPA DTO - an embedded value)

#### A layered JPA DTO holds an embedded value as its embeddable's DTO, and an update writes into the stored value
- Why (issue 484, and point 1 of issue 475): an embedded value whose `@embeddable` has `@dto`, declared without `@dtype`
  (`fromAddr: Address @Embedded`), was left out of the layered JPA DTO and its mapper by the rule engine - in the 3.0
  code and in the 2.x-compatible output alike, without a word. `SpecFactory.resolveDeferredFields` skips an embeddable,
  where 2.x turns the field into the DTO type (`SrcFilePublisher.processDeferredField`), and `SpecFactory.fromDto` kept
  an embedded value only where the DTO holds value objects as classes (DDD, hexagonal, layered MyBatis and MongoDB).
  Only `@dtype(AddressDTO)` took the other path. A 2.x project moved to `output = 'v3'` lost the field from its API: the
  build compiled, responses lost the value, a create or an update that sent it dropped it, and hand code that read the
  DTO field no longer compiled.
- After, the 3.0 code (layered JPA, Java and Kotlin): every DTO of the entity (its own, a `@template` DTO, its
  `@searchResult` DTO, the DTO of an `@extend` child) holds the value as its embeddable's DTO -
  `private AddressDTO fromAddr;`, `@Valid`, `@NotNull` where the value is required (`Address!`) - as
  `@dtype(AddressDTO)` declares it, and the mapper copies it both ways. So does a DTO of no entity (`addr: Address`), and
  an embeddable's own DTO holding another embeddable (`AddressDTO.geo` as `GeoPointDTO`). The DTO is looked up by name in
  every domain, as 2.x does. An embeddable without `@dto` cannot be held: it is left out as before, and a DSL warning
  says so once per DTO field - `[shop] Shipment.point is left out of ShipmentDTO: GeoPoint has no @dto`, or
  `[shop] ShipRequest.spot is left out: Spot has no @dto` for a DTO of no entity (the server's run only; the TypeScript
  run does not repeat it). The TypeScript client of such a server describes the same DTO (`fromAddr?: AddressDTO;`).
  `elcoreMigrationCheck` lists, under "Embedded values in layered JPA DTOs", the fields of the DTOs the mapper writes
  both ways (not a `@searchResult` DTO, which it only reads into, nor a DTO of no entity).
- An update writes into the stored value (review of issue 484): the reverse mapping of such a value - and of an explicit
  `@dtype` embedded field, which is a value too - no longer replaces it with `toEntity(dto)`, a new value without what the
  request left out. It writes the parts sent into the row's own value, made where the row has none:
  `if(to.getFromAddr() == null) to.setFromAddr(new Address()); mapping(from.getFromAddr(), to.getFromAddr(), isSkipNull, c)`
  (Kotlin alike, the `EntityManager` overload too). A part a skip-null update does not send and a `@writeonly` part the
  response did not show are kept. The update keeps a `@Mask` part sent back as the response showed it, as it keeps a
  masked field of the DTO's own (issue 270): `MaskedFields` reads the parts of the embeddable the DTO holds
  (`if (entity.getFromAddr() != null && ... MaskType.PHONE.apply(entity.getFromAddr().getPhone()).equals(dto.getFromAddr().getPhone())) dto.getFromAddr().setPhone(...)`).
  DDD and hexagonal (whose value objects are immutable), MyBatis and MongoDB still replace a value whole.
- An embeddable of another domain (common's `Address` in shop's `Shipment`): the mapper decided it was a value by the
  embeddables of its own domain alone. Layered JPA now writes it back through `CommonMapper`, and the mapper imports that
  domain's dto package for a `@dtype` it reads through (only another domain's, so a one-domain mapper is unchanged); DDD
  and hexagonal now copy it both ways, where they copied it neither way. The v3 DTO file itself still imports the entity
  (`Address`) and not the DTO (`AddressDTO`) of another domain, as for any `@dtype` - issue 483 changes that.
- After, the 2.x-compatible output (`output = 'v2'`, `jpa-springboot`): what 2.x writes - the entity's own DTO holds the
  field as `AddressDTO` with `@Schema(..., accessMode = Schema.AccessMode.READ_ONLY)` (as #470 settled for a field
  without a `@dtype` value), and the mapper copies it toward the DTO only, replacing nothing. A `@template` DTO, an
  `@extend` child and an entity's `@searchResult` DTO leave it out, as 2.x does. No warning. The TypeScript client of
  such a server gains `fromAddr?: AddressDTO` as that server's DTO has it.
- Unchanged: the 2.x generator; DDD, hexagonal and layered MyBatis and MongoDB, which keep the value class; search DTOs,
  which neither gain the field nor sort by it; the TypeScript client of a MyBatis or MongoDB server.
- 3.0 projects (main only): their layered JPA DTOs gain the fields (the DTOs carry `@AllArgsConstructor`, so a
  hand-written all-arguments `new ShipmentDTO(...)` changes arity), an update keeps the parts it leaves out of an embedded
  value, and an embedded value whose embeddable has no `@dto` gets the warning. No sample's generated files change and
  none prints the warning: the template writes the 2.x code and its `Address` has no `@dto`; `template-kt`
  (`hexagonal-springboot-kt`), `template-ddd` and the pet store (hexagonal) and the MyBatis and MongoDB samples hold the
  value class.
- Checked: `EmbeddedDtoFieldTest` on the issue's model and issue 475's: the v3 Java and Kotlin `ShipmentDTO` and mapper
  (`fromAddr`, `toAddr: Address!`, the `@dtype` `billAddr` alike, written into the stored value) and an `@extend` child's
  DTO; a two-domain model (common's `Address` with a masked and a `@writeonly` part, shop's `Shipment` and a DTO of no
  entity) in layered Java, Kotlin and hexagonal, both ways, the mask kept in `ShipmentCoreService`, and the warnings'
  wording; the warning once in v3 Java and Kotlin and never in the 2.x-compatible or a TypeScript run; the TypeScript
  `ShipmentDTO.ts` of a v3 and of a 2.x-compatible server; and the 2.x-compatible `PlainDTO`, `PlainKeyDTO`,
  `PlainChildDTO`, `BareDtoDTO`, `BareDtypeDTO` and `ShipmentDTO` (and no field in `ShipmentResultDTO`) and the
  `mapping` methods of `Plain` and `Shipment` against the 2.x generator's, stamp aside. `UpgradeSectionTest` lists
  `[Crshop] CrParcelDTO.fromAddr` and not its `@searchResult` DTO nor a DTO of no entity. By hand: the issue's model as
  v3 layered Java and a model without `prefix` as Kotlin compile whole (javac and kotlinc against the samples'
  classpaths), and so does the two-domain model once the DTO import of issue 483 is added; a program over the compiled
  two-domain code (Java and Kotlin) runs the generated `ShipmentCoreService.update` over an in-memory repository: a part
  changed is stored, the street left out is kept, the masked phone sent back keeps the stored phone, the `@writeonly`
  part not sent is kept. `elcoreRulesCheck -Pstrict` and `elcoreTreeCheck` are unchanged.
- Files: `SpecFactory.java` (`fromDto`, `embeddedAsDto`, `EmbeddedDtos`), `MapperBaseRules.java` (`reversePass`,
  `heldAsDto`, `embeddable`, `mergedInto`, `emitMerge`, `conversion`), `MaskedFields.java` (`nested`, `keepPart`),
  `RulesGenRunner.java` (`embeddedDtos`, `addMapperNamespace`), `RulesVerifyRunner.java`, `UpgradeNotes.java`,
  `UpgradeSection.java`, `EmbeddedDtoFieldTest.java`, `UpgradeSectionTest.java`, the annotation guide (`@embeddable`)
  and the migration guide ("Embedded values in layered JPA DTOs"), English and Korean.
