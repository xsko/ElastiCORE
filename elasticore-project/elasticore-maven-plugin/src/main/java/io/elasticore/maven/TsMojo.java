package io.elasticore.maven;

import io.elasticore.base.plugin.BuildSettings;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/** {@code elasticore:ts}: the TypeScript client (src/main/ts), as {@code elcore3ts} writes it. */
public final class TsMojo extends GeneratorMojo {

    @Override
    void generate(BuildSettings settings) throws MojoExecutionException, MojoFailureException {
        Map<String, String> properties = ruleEngineProperties();
        properties.put("elasticore.rules.ts", "true");
        ruleEngine(properties);
    }
}
