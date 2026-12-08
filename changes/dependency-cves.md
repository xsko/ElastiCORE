### Changes (build - dependency updates for known CVEs)

#### The samples, the templates and the versions the guides recommend take the patch releases that fix published CVEs
- Why: an OSV scan of every resolved configuration (and the 3.1.0-rc2 SBOMs) found known CVEs in versions the
  repository puts in front of users: the pet store samples on the Spring Boot 4.0.8 BOM (Tomcat 11.0.24 -
  GHSA-9xv2-5v5q-p794, GHSA-f525-44xv-f2qj, GHSA-gcx9-497g-6cp6, GHSA-h3x4-894j-xpx5; Jackson
  3.1.5 and 2.21.5), the templates on the Spring Boot 3.5.16 BOM (Tomcat 10.1.55, Netty 4.1.135, Jackson 2.21.4,
  Log4j API 2.24.3, commons-lang3 3.17.0, PostgreSQL JDBC 42.7.11), and protobuf-java 3.25.1 in the port guide's
  gRPC example (GHSA-735f-pc8j-v9w8). The published libraries were already clean apart from Spring Framework 6.2.19.
- What:
  - `elasticore-sample-petstore`, `elasticore-sample-petstore-mybatis`: Spring Boot BOM 4.0.8 -> 4.0.10 (Tomcat
    11.0.27, Jackson 3.1.8 / 2.21.8).
  - The eight templates on the Spring Boot 3.5.16 BOM (mybatis, ddd-mybatis, mongo, ddd-mongo, kt-mongo,
    kt-ddd-mongo, kt-mybatis, kt-ddd-mybatis): the BOM's own properties are raised - Tomcat 10.1.59, Netty
    4.1.141.Final, Jackson 2.21.8, Log4j 2.25.5, commons-lang3 3.19.0, PostgreSQL JDBC 42.7.12 - the same
    releases `elasticore-springboot3` already takes over that BOM.
  - Guides (en, ko), README and getting-started: the Spring Boot 4 example says 4.0.10; the port guide's gRPC
    example uses protobuf-java and protoc 3.25.5.
  - Not changed: Spring Framework 6.2.19 (CVE-2026-59281 and the spring-webflux/webmvc advisories fixed only in
    7.0.9; no open-source 6.2 release after 6.2.19), and the three templates on Spring Boot 3.3.2
    (`elasticore-template`, `-ddd`, `-kt`), which would need a minor Boot upgrade. Nothing ElastiCORE generates
    changes: no generator writes a dependency version, and the Boot version selects only 3 or 4.
- Checked: an OSV scan of every resolved configuration after the change leaves, in the samples and the eight
  templates, only Spring Framework 6.2.19 (and commons-compress 1.24.0 on the MongoDB templates' test path,
  from Testcontainers). `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck`
  0 differ / 0 missing / 0 extra; tests: the pet store (206) and its MyBatis sibling (19), template-mybatis (22),
  template-ddd-mybatis (162), template-kt-mybatis (21), template-kt-ddd-mybatis (149), the four MongoDB templates
  (0 failed; their MongoDB tests skip without a database), and the README and guide tests of `elasticore-base` (45).
- Files: `elasticore-project/elasticore-sample-petstore*/build.gradle`, `elasticore-project/elasticore-template-*/build.gradle`
  (the eight above), `elasticore-env-guide.md`, `elasticore-dsl-port-guide.md`, `elasticore-rule-guide.md` (en, ko),
  `README.md`, `README.ko.md`, `docs/getting-started.md`, `docs/getting-started.ko.md`.
