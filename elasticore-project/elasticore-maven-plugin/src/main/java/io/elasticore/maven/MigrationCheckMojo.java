package io.elasticore.maven;

import io.elasticore.base.plugin.BuildSettings;
import java.util.List;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * {@code elasticore:migration-check}: a report of what the next build would do - the first 3.0 build of a project 2.x
 * generated, or what 3.1 changes in one 3.0 generated - with nothing written. {@code elcoreMigrationCheck}.
 */
public final class MigrationCheckMojo extends GeneratorMojo {

    @Override
    void generate(BuildSettings settings) throws MojoExecutionException, MojoFailureException {
        Map<String, String> properties = ruleEngineProperties();
        properties.put("elasticore.migration.check", "true");
        check(BuildSettings.RULE_ENGINE, properties, List.of(), "migration-check");
    }
}
