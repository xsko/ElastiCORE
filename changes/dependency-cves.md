### Changes (build - dependency updates for known CVEs)

#### The runtime libraries, the base library, the build, the samples and the guides take the patch releases that fix published CVEs
- Why: an OSV scan of every resolved configuration of release/3.0 (and the 3.0.261207 SBOMs) found known CVEs in
  what 3.0 publishes and in what it puts in front of users:
  - `elasticore-springboot3` runtime: Netty 4.1.135 (CVE-2026-75595 critical, CVE-2026-59901, CVE-2026-55831,
    CVE-2026-56745, CVE-2026-55833, CVE-2026-56819 high, and moderate ones), Log4j API 2.24.3 (CVE-2026-49844),
    commons-lang3 3.17.0 (CVE-2025-48924).
  - `elasticore-springboot4` runtime: Jackson 3.1.5 (CVE-2026-89425, CVE-2026-89407, CVE-2026-91777, CVE-2026-68497,
    CVE-2026-91776 high, and moderate ones).
  - `elasticore-base` runtime: Guava 32.1.2-jre (GHSA-xxph-c9ww-hj94).
  - The build: Gradle 8.8 (CVE-2026-22865, CVE-2026-22816).
  - The pet store samples on the Spring Boot 4.0.8 BOM: Tomcat 11.0.24 (CVE-2026-65905, CVE-2026-65637,
    CVE-2026-65182, CVE-2026-68525, critical). The templates on the Spring Boot 3.5.16 BOM: Tomcat 10.1.55 (the same
    four and CVE-2026-55276, CVE-2026-53404), Netty 4.1.135, Jackson 2.21.4, Log4j API 2.24.3, commons-lang3 3.17.0,
    PostgreSQL JDBC 42.7.11 (CVE-2026-54291). The port guide's gRPC example: protobuf-java 3.25.1 (CVE-2024-7254).
- What - the dependency bumps main took in 3.1 (#391), and the samples and guides:
  - `elasticore-springboot4`: Spring Boot BOM 4.0.8 -> 4.0.10 (Jackson 3.1.8, Netty 4.2.20, Spring Framework 7.0.11).
  - `elasticore-springboot3`: stays on the Spring Boot 3.5.16 BOM, the last 3.x on Maven Central. Netty is raised
    with `netty-bom` 4.1.141.Final, Log4j with `log4j-bom` 2.25.5, commons-lang3 with a constraint to 3.19.0. An
    application's own Spring Boot BOM still decides at run time.
  - `elasticore-base`: Guava 32.1.2-jre -> 33.7.2-jre (`gradle/libs.versions.toml`); still Java 8 bytecode.
  - Gradle wrapper 8.8 -> 8.14.8, which the plugin build shares; the daemon gets 2 GB of heap; CONTRIBUTING.md
    says JDK 17 to 24.
  - `elasticore-sample-petstore`, `elasticore-sample-petstore-mybatis`: Spring Boot BOM 4.0.8 -> 4.0.10 (Tomcat 11.0.27).
  - The four templates on the Spring Boot 3.5.16 BOM (mybatis, ddd-mybatis, mongo, kt-mongo): the BOM's own
    properties are raised - Tomcat 10.1.59, Netty 4.1.141.Final, Jackson 2.21.8, Log4j 2.25.5, commons-lang3
    3.19.0, PostgreSQL JDBC 42.7.12.
  - Guides (en, ko), README and getting-started: the Spring Boot 4 example says 4.0.10; the port guide's gRPC
    example uses protobuf-java and protoc 3.25.5.
  - Not changed: Spring Framework 6.2.19 in `elasticore-springboot3` (CVE-2026-59281 and the spring-webflux and
    spring-webmvc advisories are fixed only in 7.0.9; no open-source 6.2 release after 6.2.19 exists), and the three
    templates on Spring Boot 3.3.2 (`elasticore-template`, `-ddd`, `-kt`), which would need a minor Boot upgrade.
    Nothing ElastiCORE generates changes: no generator writes a dependency version, and the Boot version selects
    only 3 or 4.
- Checked: an OSV scan of every resolved configuration after the change leaves, in the published libraries,
  only Spring Framework 6.2.19, and in the samples and the four templates nothing else; Gradle 8.14.8 runs the
  build. `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing /
  0 extra; tests: the plugin (34), `elasticore-springboot3` (465, 0 failed), `elasticore-springboot4` (466, 0 failed),
  the pet store (199) and its MyBatis sibling (15), template-mybatis (20), template-ddd-mybatis (161),
  template-mongo and template-kt-mongo (0 failed; their MongoDB tests skip without a database), and the README and guide tests of `elasticore-base` (45).
- Files: `gradle/wrapper/gradle-wrapper.properties`, `gradle/libs.versions.toml`, `gradle.properties`,
  `elasticore-project/elasticore-springboot3/build.gradle`, `elasticore-project/elasticore-springboot4/build.gradle`,
  `elasticore-project/elasticore-gradle-plugin/build.gradle` (comment), `CONTRIBUTING.md`,
  `elasticore-project/elasticore-sample-petstore*/build.gradle`, `elasticore-project/elasticore-template-*/build.gradle`
  (the four above), `elasticore-env-guide.md`, `elasticore-dsl-port-guide.md`, `elasticore-rule-guide.md` (en, ko),
  `README.md`, `README.ko.md`, `docs/getting-started.md`, `docs/getting-started.ko.md`.
