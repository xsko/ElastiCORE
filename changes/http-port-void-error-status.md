### Bug Fixes (HTTP port - a method that returns nothing)

#### A void port method throws `HttpPortException` on every 4xx/5xx, on both clients
- Why (issue 518): a void method is for calls whose answer is the status - a `DELETE`, a webhook, a notification.
  Its caller has no value to look at, so an exception is the only way it learns of a refusal.
  - On `httpPort: spring` the client reads every error answer as the reply (`PortAuth.passErrorBodies`), so a void
    method never failed.
  - On the runtime the exception came only when the error body could not be read as `void`. An empty or text body
    threw; a JSON body returned normally. A `200` with a text body threw `DecodingException`.
- After: a void method throws `HttpPortException` (port, method, status, headers, body) on every 4xx/5xx, whatever
  the body, and does not read the body of a 2xx. A method that returns something keeps "an error answer is the
  value" (port guide 2.8).
  - Runtime: `HttpApiClient.toEntity` checks the status before reading, when the return type is `void` or `Void`.
  - `httpPort: spring`: the generated exchange of a void method answers `ResponseEntity<String>`, named
    `<method>Exchange`. The method the caller sees calls it and `PortAuth.requireSuccess(port, method, answer)`. It
    is a `default` method in Java and has a block body in Kotlin. A void method with a query object does both in the
    one method it already had.
  - The generated interface of a Spring port changes for its void methods only.
  - On the runtime a void method's 2xx keeps its headers, for an `HttpTransformer` that reads them.
  - The port guide's 2.8 table (en, ko) has rows for a void method.
- Upgrading: a void method that got a 4xx/5xx with a JSON body used to return normally on the runtime, and every
  void method did on `httpPort: spring`. Code that relied on that - a `DELETE` whose 404 means "already gone" -
  now catches `HttpPortException` and checks `getStatusCode()`.
- Checked:
  - `VoidPortFailureTest`, against a local server:
    - on the runtime proxy and on a Spring client shaped as the generator writes it (`HttpServiceProxyFactory`
      over `RestClientAdapter`, with `passErrorBodies`), a `403` with an empty, a text and a JSON body, and an
      empty `500`, each throw with the body and the port and method;
    - a `200` with an empty, a text and a JSON body returns;
    - on the code before the change, every case fails.
  - `SpringHttpPortTest.aVoidMethodChecksTheStatus`: the Java and Kotlin text of a void method with no parameter,
    with a query object and with a path variable.
  - The Kotlin text compiles with kotlinc 2.2.21 against spring-web 7.0.11, and its void methods are JVM
    `default` methods, as in Java (javap).
- Files: `HttpApiClient.java`, `PortAuth.java`, `SpringHttpPorts.java`, `VoidPortFailureTest.java`,
  `SpringHttpPortTest.java`, `elasticore-dsl-port-guide.md` (en, ko).
