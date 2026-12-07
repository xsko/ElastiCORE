### New Features (MongoDB - the domain model and the hexagon)

#### `mode: mongo` is generated with `architecture = 'ddd'` and `'hexagonal'`, in Java and Kotlin
- Why (issue 412): a MongoDB domain stopped the build under ddd and hexagonal (`[elcore3] domain '<d>' is mode: mongo, but
  MongoDB code is written layered ...`). Behaviour classes, repository ports, `@invariant`, domain events and the outbox
  existed for JPA and MyBatis only, while every DSL word is meant to work in every mode.
- Now: four bundles - `ddd-mongo-springboot`, `hexagonal-mongo-springboot`, `ddd-mongo-springboot-kt`,
  `hexagonal-mongo-springboot-kt` - the MongoDB layered bundle with the domain rules on top and the new rule set
  `mongo-ddd`, chosen by `architecture` + `mode: mongo` as the MyBatis ones are; a domain naming `ddd-springboot` or
  `hexagonal-springboot` (and their `-kt`) in its env.yml gets the MongoDB one, and one naming a `ddd-*` / `hex-*` set
  without `mongo-ddd` is refused with the reason, as over MyBatis.
  - A member of an aggregate is a nested document of its root, whatever `@service` it declares: no collection,
    repository or API of its own, so a root is one document and its save is atomic by itself.
  - The root implements `io.elasticore.springboot3.domain.Lifecycle` with the methods the domain rules mark with JPA's
    callbacks (the MyBatis code's mechanism, now `AggregateLifecycle`, shared by both); Spring Data's mapping stays and
    its event annotations go.
  - The repository adapter (over the `MongoRepository` and `MongoTemplate`) calls the Lifecycle, draws the keys of the
    root and of new members (`@sequence`, `@genid`), stamps the times, inserts or saves (the version compared, 409),
    publishes the events once the document is written, hands each member the way back to its root on a read, and is the
    `Lookup.Source` of its root. The query port takes the search DTO, as over MyBatis.
  - Another aggregate named by its id stores the id; the object is read with the document by that id
    (`@ReadOnlyProperty @DocumentReference(lookup = "{ '_id' : ?#{#self.customerId} }")`, lazily in Java), so a DTO's
    `@ref(customer.firstName)` is filled.
  - Commands load through the domain port and refuse a missing row with `NotFoundException`; nothing is discarded on a
    refusal (MongoDB reads a new object each time).
  - The outbox, on the owner's decision for this issue: with `outbox: true` the services' writes and the commands run in
    a MongoDB transaction on the domain's own manager (`<domain>MongoTransactionManager`, declared by the generated
    `<Domain>OutboxTransactions` and named by every `@Transactional` and adapter of the domain, so another store's
    manager is never taken for it), so the event is recorded with the change or not at all. This needs a replica set,
    MongoDB 4.4 or later (one node with `--replSet` is enough); it is generated, not refused, and the generated
    configuration warns at startup when the server is neither a replica set nor a sharded cluster, and when the
    application has a database whose transaction manager Spring Boot now leaves out. The message is a document numbered
    from a sequence drawn outside the transaction (two writes at once do not conflict on its counter), and the relay
    writes each message it changes, not one transaction per batch (MongoDB aborts a transaction after 60 s by default,
    which would resend a slow batch forever). The manager is written with `mongo-ddd` whenever `outbox: true`, whatever
    else a custom selection names. Without the outbox nothing is transactional, as in the layered MongoDB code (an
    `@TransactionalEventListener` then needs `fallbackExecution = true`).
  - Said, not stopped: the repository DSL's queries (`repository.yml`) are not written under MongoDB ddd/hexagonal
    (`[<D>] repository <E>: under mode: mongo the repository DSL's queries are not written, and the ports leave them out
    ...`).
- Also: under MongoDB a search through one member held by a to-one relation (`vipProfile.profileId`, which the search DTO
  derives) searches the nested document instead of stopping the build; `@deleted` on a root whose members are nested
  documents is no longer refused (the delete keeps the document, members included).
- Unchanged: JPA and MyBatis output (the MyBatis Lifecycle code moved to `AggregateLifecycle` and writes what it wrote),
  the layered MongoDB output, the 2.x output. A command's `@Transactional` and its `EntityNotFoundException` are what
  they were for JPA and MyBatis.
- Checked: `elasticore-template-ddd-mongo` (Java; shop hexagonal with the outbox, billing ddd) and
  `elasticore-template-kt-ddd-mongo` (Kotlin, the same blueprint and tests) generated, compiled and run against a
  MongoDB 7.0 single-node replica set: one document per aggregate (stored documents read back), invariants on create and
  update, references by identity (404), a stale version (409), commands and their refusals (409), a lifecycle with
  stamps and `@deleted`, an event recorded in the outbox and relayed, a change refused at commit leaving neither the
  document nor the message, billing's listener writing a receipt, the ports and the Lookup; the generated
  `ShopArchitectureTest`. On a standalone server the startup warning was seen and the writes failed as said.
  `MongoGenerationTest` (ddd, hexagonal, Kotlin, the outbox, the refusal without `mongo-ddd`, repository queries),
  `PersistenceAxisTest`, `RefusedWriteGenerationTest`, `DefaultGenerationTest`, `elcoreRulesCheck -Pstrict`
  (158 MATCH / 0 DIFF / 2 ACCEPTED), `elcoreTreeCheck` (0 / 0 / 0).
- Files: `RulesConfig`, `RuleCatalog`, `RulesGenRunner`, `MongoDddRules` (new), `AggregateLifecycle` (new),
  `MyBatisDddRules`, `DddMongoPorts` / `DddMongoPortsKt` (new), `DddMyBatisPorts`, `DddRepositoryPortRules`,
  `DddReferenceRules`, `DddCommandRules`, `DddOutboxRules`, `MongoRepositoryRules`, `SoftDelete`, templates
  `mongo_port_service`, `mongo_repositoryAdapter`, `mongo_outboxMessage`, `mongo_outboxRepository`, `mongo_outboxRelay`,
  `mongo_outboxTransactions` (v3 and kt), samples `elasticore-template-ddd-mongo` and `elasticore-template-kt-ddd-mongo`,
  environment, rule and DSL guides (en, ko).
