### Bug Fixes (gRPC port - server streaming)

#### `return: stream FileChunk` on a proto port says nothing
- What happened: every streaming method of a proto port printed a DSL warning, `[elcore3] FileServeGrpcService.fetch returns stream FileChunk, and
  FileServeGrpcService is no proto port: stream is only read on a proto port.` The port guide's own example did. The code was right. Since server streaming
  itself (3.1.0-rc6).
- Now only a port of another protocol says it.
- Checked: `GrpcServerStreamingTest`: silent on a proto port, said on an HTTP port beside it.
- Files: `SpecFactory.java`.
