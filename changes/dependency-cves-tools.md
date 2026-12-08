### Changes (build - dependency updates for known CVEs, second part)

#### The 2.x reference template's own libraries and the build and test tools take releases that fix published CVEs; the guide explains Spring Framework 6.2.19
- Why: after the first round of dependency updates, the open CVEs were Spring Framework 6.2.19 in
  `elasticore-springboot3` (no open-source fix in 6.2), the libraries `elasticore-template` pins itself, and
  build and test tools that are not published.
- What:
  - Env guide (en, ko), section 3-1: a note that `elasticore-springboot3` is built on Spring Boot 3.5.16 and so
    Spring Framework 6.2.19; that 6.2 releases after 6.2.19 come only with Spring's commercial support and the
    open-source fix for CVE-2026-59281 (spring-web) and the spring-webflux / spring-webmvc advisories is 7.0.9, with
    Spring Boot 4; that the library itself calls only `WebClient`, serving no WebFlux or MVC endpoint and rendering no
    binding error as HTML; and that the application's own Spring Boot BOM decides the Spring version at run time.
  - `elasticore-template` (stays on Spring Boot 3.3.2): protobuf-java 3.25.1 -> 3.25.5 (CVE-2024-7254); gRPC
    1.60.0 -> 1.75.0 (grpc-netty-shaded, CVE-2025-55163; grpc-protobuf brings protobuf-java 3.25.8); the MySQL driver
    `mysql:mysql-connector-java` 8.0.23 -> `com.mysql:mysql-connector-j` 8.2.0 (CVE-2023-22102 has no fix under the old
    coordinates; also CVE-2022-21363, CVE-2021-2471); its build script takes commons-compress 1.26.0.
  - Build and test tools, by constraint: Guava 33.7.2-jre on the build script classpath of the root and the plugin
    build, on Error Prone's classpath and in `elasticore-quality-tools` (GHSA-xxph-c9ww-hj94); Jackson 2.21.8 in
    `elasticore-quality-tools`; Okio 3.4.0 under OkHttp's MockWebServer in the runtime libraries' tests
    (CVE-2023-3635); commons-compress 1.26.0 under Testcontainers in the MongoDB templates' tests (CVE-2024-25710,
    CVE-2024-26308).
  - Not changed: the Kotlin Gradle plugin 1.9.24 (its advisory is fixed only in a 2.4.20 beta).
- Checked: an OSV scan of every resolved configuration (the plugin build's too) after the change: the advisories
  above are gone; what is left is Spring Framework 6.2.19, the Spring Boot 3.3.2 stack of the three 3.3.2 templates,
  the Boot 3.3.2 Gradle plugin's own libraries, the Kotlin Gradle plugin, and Guava 33.3.1-android on
  `elasticore-template`'s compile classpath only (gRPC's; it runs on 33.7.2). `elcoreRulesCheck -Pstrict` 158 MATCH /
  0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra; tests: `elasticore-template` (294),
  `elasticore-quality-tools` (15), `elasticore-springboot3` (465), `elasticore-springboot4` (466), template-mongo and
  template-kt-mongo (0 failed), the plugin, and the README and guide tests of `elasticore-base` (45, the English and
  Korean guides line for line); `formatCheck diffErrorprone` with Error Prone on Guava 33.7.2.
- Files: `elasticore-env-guide.md` (en, ko), `elasticore-project/elasticore-template/build.gradle`, `build.gradle`,
  `elasticore-project/elasticore-gradle-plugin/build.gradle`, `gradle/quality.gradle`,
  `elasticore-project/elasticore-quality-tools/build.gradle`, `elasticore-project/elasticore-springboot3/build.gradle`,
  `elasticore-project/elasticore-springboot4/build.gradle`, the MongoDB templates' `build.gradle`.
