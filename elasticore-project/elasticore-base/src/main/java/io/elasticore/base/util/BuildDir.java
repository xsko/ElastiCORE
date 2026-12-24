package io.elasticore.base.util;

/**
 * Where a run leaves its reports and its records for the next run: {@code build/elasticore/} in each module, or, where
 * the build says its own directory is another one - {@code target} under Maven - in that one. A clean build forgets
 * them, and version control ignores them, in either.
 */
public final class BuildDir {

    /** The build directory, relative to a module. Unset, Gradle's {@code build}. */
    public static final String PROPERTY = "elasticore.build.dir";

    private BuildDir() {}

    /** The path of a report or a record in a module: {@code build/elasticore/validate.md}. */
    public static String file(String name) {
        return System.getProperty(PROPERTY, "build") + "/elasticore/" + name;
    }
}
