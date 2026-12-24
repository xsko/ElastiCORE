### Documentation (v3 gRPC port - what the deadline of a stream counts)

#### `grpc.<service>.deadline-ms` counts for the whole stream, and the generated client is run against a server
- Why (issue 462): a server-streaming rpc is one call, and its deadline is the call's. A file that takes longer than the deadline is cut with
  `DEADLINE_EXCEEDED` although messages still come. The port guide did not say so, and no test ran the generated streaming client.
- Now the port guide (en and ko) says it: `0` for a large file, or the time the whole transfer may take, and a port of its own for the stream when
  other calls need a short deadline. It also says to read the `Iterator` to its end. What is generated does not change.
- Checked: `GrpcClientStreamingTest` compiles the generated client and reads from a server in the same JVM: 10 MB in 160 messages, as the message
  and as the `dto:` class, and a stream cut at its deadline while messages still come.
- Files: `elasticore-dsl-port-guide.md` (and `ko/`), `GrpcClientStreamingTest`.
