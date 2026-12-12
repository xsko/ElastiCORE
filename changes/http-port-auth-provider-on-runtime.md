### Bug Fixes (HTTP port - `httpPort: spring` with a per-call `HttpAuthProvider`)

#### A port whose method takes an `HttpAuthProvider` or an `HttpTransformer` stays on the port runtime
- Why (issue 519): the port guide (2.3) lists an `HttpAuthProvider` argument as a source of the `Authorization`
  header for one call, such as the signed-in user's token. Under `httpPort: spring` the generator counted it as an
  object and sent it as the query (GET) or the body. A lambda failed to serialize. A provider class with a
  `getToken()` went out as `?token=...`, so the token was in the URL. None of them sent the header, and the build
  said nothing.
- After: `SpringHttpPorts.runtimeOnlyReason` keeps such a port on the runtime, which takes the argument out of the
  request and lets it set the headers. The build says why:
  `me() takes an HttpAuthProvider: the runtime lets it set the headers, a Spring client would send it as the query
  or the body`.
  - The parameter is recognised by its declared type, `HttpAuthProvider` or `HttpTransformer`, with or without its
    package. A parameter declared as an implementing class is not recognised.
  - The port guide (2.7, en and ko) lists the case and asks for the interface.
  - The bean `{id}.httpAuthProvider` works on the Spring client as before.
- Checked: `SpringHttpPortTest.aPortThatTakesAnAuthProviderStaysOnTheRuntime` covers:
  - a GET with the provider only;
  - a POST with a DTO and the provider (it had stayed for a wrong reason, "2 objects");
  - an `HttpTransformer`;
  - a DTO whose name only contains the word, which is not kept on the runtime.
- Files: `SpringHttpPorts.java`, `SpringHttpPortTest.java`, `elasticore-dsl-port-guide.md` (en, ko).
