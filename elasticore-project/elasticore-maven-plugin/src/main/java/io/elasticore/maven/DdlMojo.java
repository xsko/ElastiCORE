package io.elasticore.maven;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.plugin.BuildSettings;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * {@code elasticore:ddl}: the DDL alone, read off the code that is there. {@code -Delasticore.erd}: the same tables as
 * ChartDB diagrams, and no DDL; {@code -Delasticore.squash}: the migrations not committed yet as one. {@code elcoreDdl}.
 */
public final class DdlMojo extends GeneratorMojo {

    @Override
    void generate(BuildSettings settings) throws MojoExecutionException, MojoFailureException {
        Map<String, String> properties = ruleEngineProperties();
        properties.put("elasticore.ddl.only", "true");
        if (commandLine("erd") != null) {
            properties.put(DdlConfig.ERD, "true");
            properties.put(DdlConfig.ERD_NAME, holder().getArtifactId());
        }
        if (commandLine("squash") != null) properties.put(DdlConfig.SQUASH, "true");
        ruleEngine(properties);
    }
}
