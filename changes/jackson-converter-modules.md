### Bug Fixes (runtime - Jackson in the web layer and in the export)

#### Every Jackson converter of the web layer has the runtime's module
- Why: an application answers in more than JSON - XML, YAML, CBOR and Smile where Jackson has the library - and may bring converters,
  mappers or a whole `@EnableWebMvc` of its own. What the runtime adds to an answer is one rule for all of them.
- Now the runtime goes over the converters Spring MVC ended up with, whoever configured them, and each Jackson mapper among them has the
  module, on Jackson 2 and on Jackson 3. No converter is taken away or changes its place. A mapper bean of the application's own stays as it
  is: its converter, and the export, write with a copy.
- So an answer says the same in each format, and a request is read alike: a view, a date, an amount of money, an enumeration's code. XML
  has its own form for a list, an element inside an element of the same name.
- When upgrading: nothing to do. Generated code does not change.
- Checked: `ConverterModulesTest` (Spring Boot 3) and `ConverterModulesOnBoot4Test` compare the answer in five formats, with Spring's converters and with
  an application's. `FormatsTest` does so over JPA and MyBatis in Java and Kotlin, layered and hexagonal, and sends a YAML and an XML answer back as an
  update. A generated application answers one entity alike in JSON, XML, YAML, CBOR and Smile on Spring Boot 3.5.16 and 4.0.10.
- Files: `ConverterModules`, `MaskJackson2`, `MaskJackson` (both), `ElastiCoreMaskAutoConfiguration`, `JsonRows` (both); the env guide;
  tests `ConverterModulesTest`, `ConverterModulesOnBoot4Test`, `JsonRowsTest`, `FormatsTest`.

#### An export works beside a `JsonMapper` bean of the application's own on Spring Boot 4
- Why: `POST .../export` took the application's bean of type `ObjectMapper`. With a `JsonMapper` bean of the application's own, Spring Boot's
  mappers for XML and CBOR are beans of that type too, and every export failed: `NoUniqueBeanDefinitionException: ... expected single
  matching bean but found 3: jsonMapper,xmlMapper,cborMapper`.
- Now it takes the `JsonMapper`. Without such a bean nothing changes; on Spring Boot 3 there is one `ObjectMapper` and it worked.
- When upgrading: nothing to do.
- Checked: `JsonRowsOnBoot4Test` fails with that exception without the change.
- Files: `JsonRows` (Spring Boot 4); test `JsonRowsOnBoot4Test`.
