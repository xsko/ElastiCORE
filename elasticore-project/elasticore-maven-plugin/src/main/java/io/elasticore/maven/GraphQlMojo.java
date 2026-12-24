package io.elasticore.maven;

import io.elasticore.base.plugin.BuildSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * {@code elasticore:graphql}, after the classes are compiled: writes and checks the GraphQL schema of the generated
 * controllers ({@code graphql:} in env.yml) in src/main/resources/graphql, from the compiled classes and on the
 * application's own classpath. In each module for itself, and nothing where no domain names graphql.
 *
 * <p>Gradle copies the resources after it ({@code elcoreGraphQl}). Maven copied them before it compiled, so the schema
 * goes into target/classes here too.
 */
public final class GraphQlMojo extends ElasticoreMojo {

    @Override
    void run(BuildSettings settings) throws MojoExecutionException, MojoFailureException {
        File base = project().getBasedir();
        if (!BuildSettings.usesGraphQl(base)) return;
        File resources = new File(base, "src/main/resources");
        String classes = project().getBuild().getOutputDirectory();
        List<String> classpath;
        try {
            classpath = project().getRuntimeClasspathElements();
        } catch (DependencyResolutionRequiredException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
        int exitValue = fork(
                base,
                classpath,
                settings.graphQlWriter(),
                new LinkedHashMap<>(),
                List.of(resources.getAbsolutePath(), classes));
        if (exitValue != 0) {
            throw new MojoFailureException(
                    goal() + " failed (exit value " + exitValue + ") - the reason is in its output above");
        }
        try {
            copy(new File(resources, "graphql"), new File(classes, "graphql"));
        } catch (IOException e) {
            throw new MojoExecutionException("the GraphQL schema could not be copied: " + e.getMessage(), e);
        }
    }

    /** The files the schema writer owns, made the same in the output: a file of the developer's is Maven's to copy. */
    static void copy(File from, File to) throws IOException {
        for (File stale : schemas(to)) {
            if (BuildSettings.ownsGraphQl(stale)) Files.delete(stale.toPath());
        }
        for (File schema : schemas(from)) {
            if (!BuildSettings.ownsGraphQl(schema)) continue;
            Files.createDirectories(to.toPath());
            Files.copy(schema.toPath(), new File(to, schema.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static File[] schemas(File dir) {
        File[] found = dir.listFiles((parent, name) -> name.endsWith(".graphqls"));
        return found == null ? new File[0] : found;
    }
}
