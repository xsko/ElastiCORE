### Bug Fixes (HTTP ports, an entity as the body)

#### Of a row its body refers to, a port sends the key and the plain fields
- Why: a body is a request, and an entity's own fields go out with it. The rows it refers to (`clerk: Clerk @ManyToOne`) went with every field they have, and with the rows those refer to. An entity whose
  members point back at it, or with a relation that was not read from the database yet, could not be sent at all.
- The rule is that of a value object's reference: in JSON, XML, a form and a multipart body a relation is sent as the key and the plain fields of its row. It holds for the entity that is the body, each of a
  list, its members and value objects, the classes above and below it, and the relation of a search DTO. The members themselves are the entity's own and are sent whole.
- A row that is not read yet is its key alone: nothing is read from the database for it.
- What a port reads (`return: Clerk`) is as written, and nothing changes where something else writes the entity.
- How: the generated interface names each relation (`@SentReference(of = Store.class, field = "clerk", key = {"clerkId"}, sends = {"clerkId", "name"})`), and the port runtime reads it when it writes a body.
- **When upgrading:** a port that sends an entity sends less of the rows it refers to. Look at what the other system reads of them, and write a DTO of the port's own for more. With `httpPort: spring` such a
  port stays on the port runtime and the build says so (port guide, 2.7). A project with its own copy of the runtime (`runtimePackages`) copies the classes of `http` and `entity.Proxies` again.
- Checked: `PortEntityBodyTest` on Spring Boot 3 and 4 (Jackson 2 and 3, Hibernate 6 and 7), `PortReferencesTest`; and `elasticore-behavior` `ReferenceInValueTest`,
  where the running application sends such a body as JSON and as a form (over JPA, hexagonal Kotlin and layered Java).
- Files: `PortReferences` (new), `SentReference` (new, `io.elasticore.runtime.port`), `SentReferences` (new), `HttpCodecs` (both runtimes), `HttpApiClient`, `HttpServiceProxyFactory`, `MultipartParts`,
  `PortBaseRules`, `SpringHttpPorts`; port guide, migration guide

#### Spring Boot 4: a port with an XML body is sent
- Why: `@contentType(application/xml)` on a port whose parameter is an object ended every call in `Stream encoding is currently not supported`: the XML encoder of Spring Framework 7 takes a value, and the port's
  WebClient hands it a stream of one.
- Now the port runtime for Spring Boot 4 encodes that one value. Spring Boot 3 is as it was.
- Checked: `PortEntityBodyTest` on Spring Boot 4.
- Files: `HttpCodecs` (`elasticore-springboot4`)
