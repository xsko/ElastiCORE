package io.elasticore.base.model.pub.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A field called as a package's first word - org, io, java - hides the package from the code beside it. */
public class HiddenPackagesTest {

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static String java(String... lines) {
        return HiddenPackages.shown(lines(lines), Syntax.JAVA);
    }

    private static String kotlin(String... lines) {
        return HiddenPackages.shown(lines(lines), Syntax.KOTLIN);
    }

    @Test
    @DisplayName("a file with no such variable is the same text, its packages as they were")
    public void nothingHidden() {
        String text = lines(
                "package org.acme;",
                "class A {",
                "    String name;",
                "    int size() { return java.util.Arrays.asList(name).size(); }",
                "}");
        assertSame(text, HiddenPackages.shown(text, Syntax.JAVA));
    }

    @Test
    @DisplayName("Java: a type whose member is used is imported, one that only a declaration names is not")
    public void javaImportsWhatItCouldNotSee() {
        assertEquals(
                lines(
                        "package org.acme;",
                        "",
                        "import java.util.Arrays;",
                        "import java.util.List;",
                        "class A {",
                        "    private String java;",
                        "    private java.util.Set<String> all = new java.util.HashSet<String>(Arrays.asList(\"a\"));",
                        "    @java.lang.SuppressWarnings(\"x\")",
                        "    List<String> more = Arrays.asList(java);",
                        "    // java.util.Arrays.sort(x)",
                        "    /* java.util.Arrays.sort(y) */",
                        "    String said = \"java.util.Arrays.asList(\\\"\" + '\"' + java.length();",
                        "}"),
                java(
                        "package org.acme;",
                        "",
                        "import java.util.List;",
                        "class A {",
                        "    private String java;",
                        "    private java.util.Set<String> all = new java.util.HashSet<String>(java.util.Arrays.asList(\"a\"));",
                        "    @java.lang.SuppressWarnings(\"x\")",
                        "    List<String> more = java.util.Arrays.asList(java);",
                        "    // java.util.Arrays.sort(x)",
                        "    /* java.util.Arrays.sort(y) */",
                        "    String said = \"java.util.Arrays.asList(\\\"\" + '\"' + java.length();",
                        "}"));
    }

    @Test
    @DisplayName(
            "Java: a type it already sees by its name is not imported again, and another of the name is left alone")
    public void javaTypesOfTheSameName() {
        String declared = "    void a(String org) { org.acme.b.Words.of(org); }";
        String seen = "    void a(String org) { Words.of(org); }";
        for (String line : new String[] {"import org.acme.b.Words;", "import org.acme.b.*;"}) {
            assertEquals(
                    lines("package org.acme.a;", line, "class A {", seen, "}"),
                    java("package org.acme.a;", line, "class A {", declared, "}"));
        }
        assertEquals(
                lines("package org.acme.b;", "class A {", "    Words w;", seen, "}"),
                java("package org.acme.b;", "class A {", "    Words w;", declared, "}"));
        // Words is another class here, and Java has no second name for an import.
        String other =
                lines("package org.acme.a;", "import org.acme.c.Words;", "class A {", "    Words w;", declared, "}");
        assertEquals(other, HiddenPackages.shown(other, Syntax.JAVA));
    }

    @Test
    @DisplayName("Java: return org; and a call with org declare nothing, a parameter and a local do")
    public void whatDeclaresAName() {
        String use = "        org.acme.b.Words.of(x);";
        String[] none = {"        return org;", "        call(org);", "        x = a.org;", "        organ = 1;"};
        for (String line : none) {
            String text = lines("package org.acme.a;", "class A {", line, use, "}");
            assertSame(text, HiddenPackages.shown(text, Syntax.JAVA), line);
        }
        for (String line : new String[] {
            "        String org = null;",
            "    void a(String org) {",
            "    void a(String org, int x) {",
            "    List<String> org;",
            "    String[] org;"
        }) {
            assertEquals(
                    lines(
                            "package org.acme.a;",
                            "import org.acme.b.Words;",
                            "class A {",
                            line,
                            "        Words.of(x);",
                            "}"),
                    java("package org.acme.a;", "class A {", line, use, "}"),
                    line);
        }
    }

    @Test
    @DisplayName("Kotlin: a type of the same package gets a second name, and keeps its own")
    public void kotlinNamesATypeTwice() {
        assertEquals(
                lines(
                        "package org.acme.a",
                        "",
                        "import org.acme.a.Thing",
                        "import org.acme.a.Thing as Thing_",
                        "import org.acme.b.Words",
                        "import io.x.Named",
                        "import org.acme.c.*",
                        "",
                        "object Q {",
                        "    val Thing: QThing<Thing> = QThing()",
                        "    val org: String = \"org\"",
                        "    val type = Named(Thing_::class.java, Thing_::class.java, Words.of(org))",
                        "}"),
                kotlin(
                        "package org.acme.a",
                        "",
                        "import io.x.Named",
                        "import org.acme.c.*",
                        "",
                        "object Q {",
                        "    val Thing: QThing<Thing> = QThing()",
                        "    val org: String = \"org\"",
                        "    val type = Named(org.acme.a.Thing::class.java, org.acme.a.Thing::class.java, org.acme.b.Words.of(org))",
                        "}"));
    }

    @Test
    @DisplayName("Kotlin: a constructor's property and a parameter hide a package too, a named argument does not")
    public void whatDeclaresANameInKotlin() {
        for (String line :
                new String[] {"class A(var io: String?) {", "class A(io: String) {", "class A(x: Int, io: String) {"}) {
            assertEquals(
                    lines("package org.acme", "import io.x.Failed", line, "    fun a() { throw Failed(\"a\") }", "}"),
                    kotlin("package org.acme", line, "    fun a() { throw io.x.Failed(\"a\") }", "}"),
                    line);
        }
        String text =
                lines("package org.acme", "class A {", "    fun a() { b(io = 1); throw io.x.Failed(\"a\") }", "}");
        assertSame(text, HiddenPackages.shown(text, Syntax.KOTLIN));
    }

    @Test
    @DisplayName("the lines keep the file's line ends")
    public void lineEnds() {
        assertEquals(
                "package org.acme;\r\nimport io.x.y.Words;\r\nimport java.util.List;\r\nclass A { String io; int a = Words.of(1); }\r\n",
                HiddenPackages.shown(
                        "package org.acme;\r\nimport java.util.List;\r\nclass A { String io; int a = io.x.y.Words.of(1); }\r\n",
                        Syntax.JAVA));
    }
}
