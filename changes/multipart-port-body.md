### Bug Fixes (HTTP ports, multipart/form-data)

#### A multipart body has the fields a form of the same object has
- Why: an object sent as `multipart/form-data` without `@contentType` was taken apart field by field, past what the JSON says of the fields. A number went as `<Long>12</Long>`, a `date` stopped the
  call, a list was one XML part, and a file as the parameter itself, the port guide's first example, went as its path.
- Now one rule makes the fields of a form and the parts of a multipart body: a `@jsonignore` field is left out, a `@writeonly` field is sent, for both are requests, values are text, a list is a part
  for each element, and an object inside the object is JSON, its `@writeonly` fields with it, for it is the request too. An entity a value object refers to is not: it goes as its key and plain fields. Files
  and streams are sent as they are, in the object or as the parameter, and so is each file of a list.
- The parts keep their names, the field's own, also where `@json(other_name)` names the field otherwise in JSON and in a form. The build says so for each such field.
- **When upgrading:** a multipart port sends no `@jsonignore` field any more, and of an entity in a value object its key and plain fields. Look at the ports whose other system reads one of these, or a
  number, a list or an object as XML (migration guide, 3.0 -> 3.1). A project with its own copy of the runtime (`runtimePackages`) copies `MultipartParts` with the classes of `http`.

#### A Kotlin port with @contentType compiles
- `data: ClaimRequest @contentType(application/json)` was written after the name, on the type, where Kotlin takes no annotation of a parameter.
- Checked: `PortMultipartBodyTest` and `PortFormTest` on Spring Boot 3 and 4 (Jackson 2 and 3), `MultipartPortTest`.
- Files: `HttpCodecs` (both runtimes), `MultipartParts`, `HttpApiClient`, `HttpServiceProxyFactory`, `PortBaseRules`, `ReferenceInValue`; port guide, migration guide
