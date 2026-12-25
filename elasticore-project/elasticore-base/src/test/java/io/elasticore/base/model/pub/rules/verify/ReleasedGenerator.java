package io.elasticore.base.model.pub.rules.verify;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;

/**
 * The generator of the last release, as a project has it from Maven Central: elasticoreUpgradeFromVersion of
 * gradle.properties, which is set once Central has a release. The build resolves it (the configuration
 * releasedGenerator) and passes its class path; here it runs beside the classes under test, in a class loader that sees
 * none of them.
 */
final class ReleasedGenerator implements BuiltProject.Generator {

    /** The jars, separated as a class path is. */
    static final String CLASSPATH = "elcore.released.classpath";

    private static ReleasedGenerator instance;

    private final Method run;

    private ReleasedGenerator(List<File> jars) throws Exception {
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < urls.length; i++) urls[i] = jars.get(i).toURI().toURL();
        // Above it the JDK alone. Never closed: it is there for every test of the JVM.
        ClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getSystemClassLoader().getParent());
        run = loader.loadClass(RulesGenRunner.class.getName()).getDeclaredMethod("run", String[].class);
        run.setAccessible(true);
    }

    /**
     * The generator; a test that asks for it is skipped, and says so, where the jars are not there - a machine without a
     * network that never had them. CI has one: there it fails.
     */
    static synchronized ReleasedGenerator get() throws Exception {
        if (instance != null) return instance;
        List<File> jars = new ArrayList<File>();
        for (String path : System.getProperty(CLASSPATH, "").split(File.pathSeparator)) {
            if (new File(path).isFile()) jars.add(new File(path));
        }
        boolean there = jars.stream().anyMatch(jar -> jar.getName().startsWith("elasticore-base-"));
        if (!there) {
            String missing =
                    "The last release's elasticore-base (elasticoreUpgradeFromVersion in gradle.properties) was not"
                            + " resolved from Maven Central, so nothing is checked against it. Build once with a network;"
                            + " a version Central does not have yet is set too early (RELEASING.md, step 7).";
            if (System.getenv("CI") != null) throw new AssertionError(missing);
            Assumptions.abort(missing);
        }
        instance = new ReleasedGenerator(jars);
        return instance;
    }

    @Override
    public int run() throws Exception {
        Thread thread = Thread.currentThread();
        ClassLoader before = thread.getContextClassLoader();
        try {
            // The rule sets and resources it looks up through the thread are its own.
            thread.setContextClassLoader(run.getDeclaringClass().getClassLoader());
            return (Integer) run.invoke(null, (Object) new String[0]);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        } finally {
            thread.setContextClassLoader(before);
        }
    }
}
