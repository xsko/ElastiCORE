### Bug Fixes (HTTP ports - a GET with an object)

#### A GET whose object holds a list or a date is sent, where the call threw `IllegalArgumentException`
- Why: the port runtime read the object into a map of texts, and Jackson refused a list (`Cannot deserialize value of
  type String from Array value`) and every `java.time` value (`Java 8 date/time type ... not supported by default`).
  A search port with `tags: list<string>` or `from: date` failed before anything was sent. Under `httpPort: spring` a
  list worked and a date failed the same way.
- Now: both ways write the query from the JSON of the object: a list is one parameter for each element
  (`tags=a&tags=b`), a date is the text the DTO's JSON has, in its `@format`, and an enum is its `@json` value.
- Unchanged: numbers, booleans and texts; a null field and a `@writeonly` field are left out. An object inside the object
  is still refused by the port runtime, now naming the field, and still left out under `httpPort: spring`. A hand-written
  class with a `java.util.Date` sends it as ISO text, where it was epoch milliseconds; the DSL writes no such field.
- Checked: `PortRequestEncodingTest`, over HTTP against a mock server, on Spring Boot 3 and 4: the list and date tests
  failed before the fix.
- Files: `HttpCodecs` (Jackson 2 and 3), `HttpApiClient`, `HttpQuery`, the port guide (en, ko).
