package io.elasticore.gradle;

import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.options.Option;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;

/**
 * elcoreDdl, with what else comes from the tables as options of it:
 *
 * <pre>
 * ./gradlew elcoreDdl            the DDL
 * ./gradlew elcoreDdl --erd      the same tables as ChartDB diagrams, and no DDL
 * ./gradlew elcoreDdl --squash   the migrations not committed yet, made into one
 * </pre>
 *
 * An option passes its properties only when it is given, so a build that runs
 * the task without one tells the generator what it told it before.
 */
@DisableCachingByDefault(because = "Runs the generator, which decides itself what to write")
public abstract class ElcoreDdlTask extends JavaExec {

    @Option(
            option = "erd",
            description = "Writes the tables as ChartDB diagrams instead, one for each database of the"
                    + " DDL (build/elasticore/erd/{group}/{db}.json).")
    public void setErd(boolean on) {
        if (!on) return;
        systemProperty("elasticore.erd", "true");
        systemProperty("elasticore.erd.name", getProject().getName());
        systemProperty(
                "elasticore.erd.dir",
                new File(
                                getProject()
                                        .getLayout()
                                        .getBuildDirectory()
                                        .getAsFile()
                                        .get(),
                                "elasticore/erd")
                        .getAbsolutePath());
    }

    @Option(
            option = "squash",
            description = "Makes the Flyway migrations not committed to git yet into one for each"
                    + " database, from the last commit's schema to the one they build. Run it after the build.")
    public void setSquash(boolean on) {
        if (on) systemProperty("elasticore.ddl.squash", "true");
    }
}
