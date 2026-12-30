### Bug Fixes (runtime - HTTP ports)

#### A date in JSON, and a reply of another system, are read and written alike on Boot 3 and Boot 4
- Why: on Boot 3 a port whose DTO held a date with a value failed, sent or read, and in a JSON part of a multipart body the
  date went out as an array of numbers. A JSON or XML reply with a member the DTO does not have was refused on Boot 3 and
  read on Boot 4; a `null` for an `int` was 0 on Boot 3 and refused on Boot 4.
- Now, on both: the date and time types of `java.time` are ISO text (`@JsonFormat` still says otherwise), a member the DTO
  does not have is passed over, and `null` for a primitive is 0.
- When upgrading: `java.util.Date` stays the number it was on Boot 3.
- Left as it is: the order of a JSON body's members, declared on Boot 3 and alphabetical on Boot 4. It matters to a signed
  body only.
- Checked: `PortExchangeTest` over a real connection, red before on Boot 3.
- Files: `HttpCodecs` of both libraries, `HttpApiClient`.

#### A date, an enumeration or a UUID is a value of the URL
- Why: `@get("/days/{day}")` with a `day: date` took the date for the request object and failed.
- Now: such an argument goes into the path where the URL names it, else into the query, written as the JSON writes it
  (`2026-10-03`, an enumeration by its `@JsonProperty` or code). A POST that takes nothing else for its body sends the only
  such value no `{}` names as the body, as before. The declared types decide, not which argument is null.
- Now, under `httpPort: spring`: the Spring client the generator writes, in Java and in Kotlin, sends the same. A port with a
  date in its URL stayed on the port runtime, with a warning; one with a date beside a DTO did too, or sent the date as its
  body. The method keeps its parameters, and calls an exchange that takes the texts.
- When upgrading: a POST with a DTO and a date sends the date in the query. A port that stayed on the runtime for its date is
  a Spring client from the next `elcore3` on.
- What it does not see: an enumeration class the model does not declare is an object to the generated Spring client.
- Checked: `PortExchangeTest`, `SpringPortValuesTest`, red before; `PortPathTest` compares both clients over a real
  connection.
- Files: `HttpServiceProxyFactory`, `HttpQuery`, `PortSpec`, `SpringHttpPorts`.

#### An answer of up to 16 MB is read, and a setting raises it
- Why: Spring's default of 256 KB stopped a port that answers some hundred rows, and no property reached it.
- Now: 16 MB. `elasticore.http.max-in-memory-size` (all ports) and `<domain>.<Port>.max-in-memory-size` (one port) take a
  size such as `64MB`, or `-1` for any size. The error names both.
- Checked: `PortExchangeTest`, red before.
- Files: `HttpCodecs`, `HttpServiceProxyFactory`.

#### The settings are read in kebab case too, and a transformer under the name the guide gives
- Why: `connect-timeout`, `api-key` and the other settings of a port were read in camel case alone and passed over in
  silence otherwise. The guide names the bean `{id}.httpTransformFactory`, and the code asked for
  `{id}.httpTransformerFactory`: a bean registered as documented was never called.
- Now: both spellings of a setting (`connectTimeout` wins where both are set) and both names of the bean.
- Now, under `httpPort: spring`: the group's defaults read `connect-timeout` and `read-timeout` of the port and of
  `elasticore.http` as well.
- When upgrading: a kebab-case line that had no effect until now has one.
- Checked: `PortExchangeTest`, `SpringHttpPortTest`, red before.
- Files: `PortSettings` (new), `HttpServiceProxyFactory`, `PortAuth`, `SpringHttpPorts`, the Javadoc of `HttpTransformer` and
  `HttpTransformerFactory`.

#### An outbox event's dates are text without the application's mapper too
- Why: on Boot 3 an `OutboxRecorder` without an `ObjectMapper` bean (a batch job, a JPA test) wrote `[2026,12,30]` for a date,
  and `"2026-12-30"` with one.
- Now: the recorder's own mapper writes the text. On Boot 4 it did already.
- When upgrading: a consumer of such an application reads text for the events recorded from now on.
- Checked: `SpringBoot4Test`, red before.
- Files: `v3/outboxRecorder.tmpl`, `kt/outboxRecorder.tmpl`.

#### Smaller ones
- An empty list or an empty map as the body of a POST is sent as `[]` or `{}`, where nothing was sent.
- `ignoreSSL: true` uses its connections again, where each call opened a pool of its own.
- The lines written at DEBUG show a URL and the headers as those of a multipart call were shown before.
- Checked: `PortExchangeTest`, red before.
- Files: `HttpApiClient`, `HttpServiceProxyFactory`.
