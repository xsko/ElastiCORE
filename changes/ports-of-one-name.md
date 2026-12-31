### Bug Fixes (ports - two domains with a port of one name)

#### An application whose domains have a port of one name starts
- Where: two domains with a `dbms` port of one name over MyBatis (`mode: mybatis`), and two with a gRPC port of one name
  (`meta: proto`, both `@server` or both `@client`) in every mode; Java and Kotlin, every architecture.
- Was: the build said nothing and the application did not start (`ConflictingBeanDefinitionException`, two beans
  `listPortAdapter`). Spring calls a bean by its class without the package. Database ports over JPA were not affected:
  the runtime registers two of one name under their full names.
- Now: the generated adapter and mapper, and the gRPC server and client, have their class's full name as the bean's name:
  `@Repository("com.acme.shop.infrastructure.persistence.ListPortAdapter")`. Only where two domains share the name.
- For existing projects: generate again. A project without two such ports generates what it did, and so does the 2.x output.
  A gRPC server class (`...Provider`) is yours once written and is not changed: give its `@Component` a name by hand.
- Checked: `SharedPortNamesTest`; `SharedPortNameTest` in the behaviour applications over JPA and MyBatis, in Java and Kotlin.
- Files: `SharedPortNames`, `MyBatisPortRules`, `GrpcStubRules`, `ProtoSrcPublisher`, the templates `mybatis_portAdapter`,
  `mybatis_portMapper`, `grpc_svc_client`, `grpc_svc_provider`
