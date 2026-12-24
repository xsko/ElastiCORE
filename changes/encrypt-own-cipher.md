### Features (3.0 code - `@encrypt`)

#### A project's own cipher keeps the encrypted columns: a `TextEncryptor` bean, `@encrypt(policy=...)` and `@encrypt(length=...)`
- Why (issue 378): `@encrypt` always used the runtime's AES-256-GCM. A company with an encryption product or a KMS of its own, or with
  tables that hold that product's ciphertext already, had to drop `@encrypt` or edit every generated mapper.
- Now, where `elasticore.crypto.key` is not set, a bean of Spring's `org.springframework.security.crypto.encrypt.TextEncryptor` writes and
  reads the columns: the application's only one, or its `@Primary` one. The generated code does not change for it, and the blind index
  stays the runtime's. With the key set, the built-in cipher keeps them as before, whatever beans there are; an application without
  `spring-security-crypto` on the class path starts as it did.
- `@encrypt(policy=name)` gives a column to the bean of that name, with or without the key, so columns of a product and built-in ones
  stand side by side. A JPA converter and a MyBatis type handler are not told which
  column they convert, so each policy is one small generated class - `NamePolicyEncryptConverter` or
  `NamePolicyEncryptTypeHandler` - that its columns name. Written only where a policy is used.
- `@encrypt(length=400)` states the length of the column, for a cipher whose texts are longer; it is in the entity, the DDL and
  `schema.yml`. Without it the length is computed as before. The options go beside `digits`: `@encrypt(digits, policy=phone)`.
- Both options hold for a value object's field (issue 554) wherever the value is embedded: the `@AttributeOverride` of
  `@embedded(prefix)` has the stated length, and a MyBatis type handler is written in the domain of the entity that embeds the value.
- At the start: a policy without its bean stops the application and is named. Where beans keep every encrypted column,
  `elasticore.crypto.key` is not asked for, and `elasticore.crypto.index-key` only where a blind index is kept. Without the key, several
  beans, no `@Primary` one and a field without a policy stop it, and the message names the beans. Where there is a bean for the columns
  without a policy, one line in the log says which of the two ciphers keeps them and what to change for the other.
- Converting stored values from one cipher to the other is the application's job. `FieldCrypto` now reads with an earlier key alone:
  with `elasticore.crypto.key` renamed to `elasticore.crypto.keys.v1` the bean writes, and can read the `v1:` rows through
  `FieldCrypto.current().decrypt(text)`. 3.1.0-rc5 refused that and asked for the key.
- JPA and MyBatis, Java and Kotlin, layered, ddd and hexagonal, `mapping: xml` too. MongoDB and the 2.x-compatible output stop the
  build on `@encrypt`, as before.
- **When upgrading:** nothing changes for an application that has `elasticore.crypto.key`, which every one with an `@encrypt` field has: it
  did not start without it. A `TextEncryptor` bean it declares for something else takes over no column.
- **On regeneration** one line changes, and only with contract tests (`testCode: contract`) of an `@encrypt` field: `decrypted` of the
  support class calls `ColumnCipher.decrypt("", stored)` instead of `FieldCrypto.current().decrypt(stored)`, so that it reads what the
  application's cipher wrote. A support class you keep as your own stays as it is; with a cipher of your own, take the line over from
  `build/elasticore/contract/`.
- An `@encrypt(...)` option that is none of these stops the build. 3.1.0-rc5 read `@encrypt(digits, other=x)` as a plain `@encrypt`
  without a word: its `digits` was lost, and the index was taken of the text with its separators.
- Checked: `ColumnCipherTest` and `EncryptConverterHibernateTest` on Spring Boot 3 and 4 (the bean with and without the key, `@Primary`,
  a policy beside the key, `v1:` rows read after both ways of moving over, each start-up message, without the class, with Spring
  Cloud's encryptor, Hibernate 6 and 7); `EncryptFieldTest` (JPA and MyBatis x Java and Kotlin
  x layered, ddd and hexagonal, `mapping: xml`); over HTTP with the tables read by JDBC, `elasticore-behavior` `EncryptTest` in the
  eight combinations of JPA and MyBatis, without an `elasticore.crypto.key`.
- Files: runtime `ColumnCipher`, `TextEncryptors`, `EncryptConverter`, `EncryptTypeHandler`, `FieldCrypto`, `BlindIndexListener`,
  `ElastiCoreCryptoAutoConfiguration`, `MyBatisIndexes`; `EncryptRules`, `SpecFactory`, `RulesGenRunner`, `MyBatisSql`,
  `JpaSchemaReader`, `SchemaCodePublisher`, `ContractTestSource`; annotation, DSL, env and rule guides.
