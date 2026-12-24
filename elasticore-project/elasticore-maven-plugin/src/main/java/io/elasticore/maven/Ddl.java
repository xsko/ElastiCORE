package io.elasticore.maven;

import java.util.List;

/** {@code <ddl>}: the project's DDL, as {@code elasticore { ddl { } }} says it. Filled by Maven. */
public class Ddl {

    List<String> databases;
    String migration;
    Boolean comments;
    Integer oracleVersion;
}
