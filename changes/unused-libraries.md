### Runtime class path (Gradle plugin, for #621)

#### An application no longer gets the libraries it does not use
- Why: an application with `meta: dbms` ports only, or with no port, had WebFlux, Netty with its native libraries, Guava and
  the XML data formats on its runtime class path. They came with `elasticore-base` and `elasticore-springboot3` /
  `-springboot4`, clashed with an older Guava or Netty of the application's own, and let Spring MVC answer in XML.
- Now: the plugin leaves out of what these dependencies bring
  - always: Guava, JavaParser and java-diff-utils, which only the generator uses, on its own class path
  - without an HTTP port in the blueprint, in a servlet application: `spring-boot-starter-webflux`, `io.netty` and
    `jackson-dataformat-xml`
- Stays: a library the build declares itself, everything in a build with `output = 'v2'`, and the published POMs. A Maven build
  finds the exclusions to write in the environment guide 3-2.
- An HTTP port interface written by hand, which the blueprint does not hold, stops the application at the start with the
  dependencies to add.
- For existing projects: an application that relied on one of these libraries arriving through ElastiCORE declares it
  (migration guide, "Libraries the application does not use"). The generated code is the same.
- Checked: `UnusedLibrariesTest` (Gradle plugin, with the configuration cache), `PortServiceRegistrarTest`; the pet stores (Spring
  Boot 4) and the MyBatis samples (Spring Boot 3) run their tests without these libraries, and the MyBatis pet store
  answers 406 to `Accept: application/xml`; the behaviour applications declare the XML library and go on answering in XML.
- Files: `UnusedLibraries`, `ElastiCorePlugin`, `PortServiceRegistrar`
