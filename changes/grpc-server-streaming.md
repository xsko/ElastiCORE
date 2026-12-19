### Features (v3 gRPC port - server streaming)

#### A `return:` written `stream X` generates a server-streaming rpc, its stubs and its .proto line
- Why: one unary gRPC message carries up to the default 4 MB, so a file cannot go back in a single
  call. A `.proto` says that with `returns (stream X)`, and the DSL had no way to declare it: ports
  were unary only, and the generated `.proto` never wrote `stream`. A project that needed it wrote
  the `.proto` by hand, outside the model (issue 462).
- Before: `return: stream FileChunk` was taken as a type name of its own - the `.proto` wrote
  `returns (stream FileChunk)` as the output message's name and collected a message that does not
  exist, and the stubs named `stream FileChunk` as a Java type.
- After: the `stream` is read off the return type and kept on the rpc.
  - `.proto`: `rpc fetch (FileFetchReq) returns (stream FileChunk);`
  - client: `Iterator<FileChunk> fetch(FileFetchReq request)`, returning the stub's own iterator -
    one message read at a time, in Java and in Kotlin.
  - server stub: the signature is unchanged (`StreamObserver<FileChunk>` already takes many
    messages); the example body says to call `onNext` for each message before `onCompleted`.
  - The message collected is `FileChunk` itself: the `stream` is on the rpc, not on the type.
- A streaming rpc keeps the protobuf message, where a unary one takes and returns a plain `dto:`
  class (issue 485): converting every message of a stream copies each one, which is what streaming
  was there to avoid - 10 MB sent as 160 chunks of 64 KB would be 160 conversions. A plain `dto:`
  type declared as a streaming return is said with a warning, and the client reads the message;
  marking the DTO `proto` says the same thing in the model.
- `stream` on a method of a port that is not a `proto` port is a warning, not a failure: the method
  still generates, with the type as written.
- Client streaming and bidirectional streaming are not read - they change the input side as well.
  The 2.x generator (`output = 'v2'`) is unchanged, and a port without `stream` generates exactly
  what it did.
- Checked: `ProtoArtifactTest.serverStreamingRpc_returnsStreamOfItsOutputMessage` for the `.proto`
  line and the collected message; `GrpcStubTest.javaProvider_ofAStreamingRpcSendsEachMessage`,
  `javaClient_ofAStreamingRpcReturnsAnIterator` and `kotlinClient_ofAStreamingRpcReturnsAnIterator`
  for the stubs in both languages. The shape was confirmed against a hand-written `.proto` serving
  10 MB as 160 x 64 KB chunks over Armeria 1.32 / grpc-java 1.72, reassembled byte for byte.
- Files: `ProtoServiceSpec`, `SpecFactory`, `ProtoBaseRules`, `GrpcStubRules`, `ProtoArtifactTest`,
  `GrpcStubTest`, `elasticore-dsl-port-guide.md` (and `ko/`).
