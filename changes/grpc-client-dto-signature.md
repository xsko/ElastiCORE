### Bug Fixes (v3 gRPC client - the types its methods take)

#### The gRPC client takes and returns the `dto:` classes again, as 2.x's did
- Why: the 3.0 code's `<Service>Client` of a proto port with `@client` took and returned the protobuf messages for
  every rpc, where 2.x's took and returned the `dto:` class of a plain DTO and converted it with `Mapper` (issue 485).
  Nothing recorded the change: the rule said it was a port of 2.x's, and the template still imported `Mapper`. A project
  moving from 2.x found every call that passed a DTO no longer compiled; one rpc without `params:` took `_Empty request`
  where 2.x's took nothing.
- After: the client follows the DSL as 2.x did, in Java and Kotlin. A plain `dto:` type is the DTO class, converted to
  and from the message with `Mapper` (`public com.example.rpc.dto.PlaceOrderResp placeOrder(com.example.rpc.dto.PlaceOrderReq input)`,
  Kotlin `fun placeOrder(input: com.example.rpc.dto.PlaceOrderReq): com.example.rpc.dto.PlaceOrderResp` with
  `Mapper.of(input, builder).execute<Any>()`); a DTO marked `@proto` (or `@grpc`) is the message, as before; an rpc
  without `params:` takes no parameter and builds the empty message itself. For DTOs and messages the Java client is
  2.x's line for line - the 2.x-compatible output (`output = 'v2'` through `elcore3`) now writes it as the 2.x generator
  does, which it did not either - and the 3.0 code writes the same without its stamp line. For a type that is no DTO
  the two differ, in both the 2.x-compatible output and the 3.0 code: it stays the message, where 2.x wrote `null`
  (`null input`, a return type `null`), which did not compile. The server stub and the `.proto` do not change.
  `SpecFactory.fromProtoService` records on each rpc whether it declares a parameter and the DTO classes its client takes
  and returns (`ProtoServiceSpec.Rpc.parameter`, `inputDto`, `outputDto`).
- What `Mapper` converts, as in 2.x (the runtime is not changed here): the fields of the same name - strings, numbers and
  booleans, and a nested DTO read from the message. A field whose DTO and message types differ otherwise - an
  enumeration, `bytes`, a nested DTO sent as a message, a date or a decimal read back from the message - is not
  converted, one way or both: it is left unset, with only a warning on standard error. Mark such a DTO `@proto` to pass
  the protobuf message instead. The port guide and the migration guide say so.
- Not the default for a project already on 3.0's client - which is why this is on 3.1 only: its calls that pass the
  messages change. `elcoreMigrationCheck` lists each such method under "Changes 3.1 makes in this project", "gRPC client:
  the DTO classes again" - not a client the build leaves as the developer's own (`SKIP(user-owned)`, a 2.x client kept on
  3.0); the migration guide's "3.0 -> 3.1" says what to do, that `meta: dto @proto` keeps the message for a type, and
  that removing the generate-once marker from a kept client has the build manage it again. The port guide's
  "4. gRPC Port" says which types the client takes.
- Also: a file the build manages that the developer marked as their own (the generate-once marker) and edited is left
  as it is, `SKIP(user-owned)`, on a build that finds no merge base for it too. Before, that build merged it whenever the
  hash of its stamp confirmed a base - and the 3.1 client, being 2.x's text, confirms the stamp of a 2.x client kept on
  3.0. A skeleton (generate-once by the generator itself) the developer edited is merged as before.
- Checked: `GrpcClientTwoXTest` generates the issue's model, with a DTO marked `@proto` and an rpc without `params:`, with
  the 2.x generator and with the rule engine: the 2.x-compatible client equals 2.x's but for the stamp line, the 3.0
  code's equals it without one, and the Kotlin client takes the same types (all three fail before the change).
  `GrpcStubTest` pins the Java (2.x-compatible and 3.0) and Kotlin client for a plain DTO, a DTO marked proto and no
  parameter, and what is recorded for the migration check; `UpgradeSectionTest` the item, and that a client kept as the
  developer's is not listed; `MigrationCheckTest.aFileYouMarkedAsYourOwnIsLeftAsItIs` that an edited DTO marked as the
  developer's is `SKIP(user-owned)` (it was `MERGED`). What `Mapper` leaves unset was run against the runtime jar with
  stand-ins shaped as a DTO and a protoc message (no public constructor): enumerations and `bytes` both ways, a nested
  DTO into the message, a date and a decimal out of it. The Kotlin sample's client (`elasticore-template-kt`,
  `integration/port/grpc_port.yml`, plain DTOs, with an rpc without `params:` and one of DTOs marked `@proto` added for
  the run) was generated and compiled, with its provider and DTOs, against the classes `protoc` 3.25.3 and
  `protoc-gen-grpc-java` 1.60.0 generate from its `.proto` and the runtime's `Mapper` - outside the sample, which leaves
  its gRPC package out of the compile - with no warning; the sample builds and its 249 tests pass.
- Files: `GrpcStubRules.java`, `ProtoServiceSpec.java`, `SpecFactory.java` (`fromProtoService`, `grpcClientDto`),
  `UpgradeNotes.java`, `UpgradeSection.java` (`grpcMethod`, `grpcClientsChanging`), `RulesGenRunner.java`
  (`upgradeSection`, `writeMergedSource`), `elasticore-template/kt/grpc_svc_client.tmpl` (imports `Mapper`),
  `GrpcStubTest`, `GrpcClientTwoXTest` (new), `UpgradeSectionTest`, `MigrationCheckTest`, port guide and migration guide
  (en, ko).
