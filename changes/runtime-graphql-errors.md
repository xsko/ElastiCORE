### Bug Fixes (runtime - GraphQL errors, keys, a restart by DevTools)

#### A GraphQL error has the status, the code and the language of the REST answer
- Why: the guide says so, and a missing or refused value (`required`, `check`) was 409 where REST answers 400; a refusal
  without a code of its own had none (`not-found`, `forbidden`, `already-exists` ...); a `PortCallException` said
  `502 BAD_GATEWAY "..."`; and no message was said in the request's language. A sort by a property the entity does not have
  was an internal error.
- Now: the codes, statuses and messages of the generated `<Domain>ApiErrors`, with the domains' message bundles. Each entry of
  `errors` has the constraint's `code`, and its `values` and label where REST gives them.
- When upgrading: a client that reads `extensions.status` 409 for a missing value gets 400, and `extensions.code` is there where
  it was not. `extensions.errors` keeps its `field` and `message`.
- Checked: `GraphQlErrorsTest`, red before.
- Files: `GraphQlErrors`, `ElastiCoreGraphQlConfiguration`, `ErrorMessages`.

#### A malformed earlier key of `@encrypt` stops the start
- Why: `elasticore.crypto.keys.v1` to `.v9` were looked at when the first old row was read, though the documentation says
  a malformed key stops the start.
- When upgrading: an application with such a line stops at the start and names the property. An earlier key that is not set is
  still said when a row needs it.
- Checked: `FieldCryptoTest`, red before.
- Files: `FieldCrypto`.

#### The labels of the restarted application
- Why: after a restart by DevTools `GET /schema/info` and the titles of an export kept the labels of the application before,
  until a full restart. The runtime also held on to the classes of the applications before.
- Checked: `RestartedApplicationTest`, red before.
- Files: `ErrorMessages`, `SchemaInfo`, `SearchExport`, `ExportColumns`, `EnumCodes`, `AttributeValueConverter`,
  `ReflectUtils`, `TupleMapper`.

#### Smaller ones
- The default of `Pbkdf2PasswordHasher` is 600,000 iterations. The count is stored in each hash, so the passwords kept before
  match as they did, and a hash has the same length. Signing in takes about twice the time for a password set from now on.
- The runtime writes its warnings through the application's logging, not to the console.
- Checked: `AccessPolicyTest`.
- Files: `Pbkdf2PasswordHasher`, `DbmsServiceProxyFactory`, `MappingUtils`, `SqlPortGateway`.
