package io.elasticore.maven;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A main class run in a JVM of its own, on the JDK Maven runs on: the generator ends its JVM when a build has to stop,
 * and keeps state from one run to the next - neither belongs in Maven's.
 */
final class Fork {

    private Fork() {}

    /**
     * Runs it and answers its exit value. It reads this process's input - the questions a new project is asked - and
     * its output, errors among it, is written to this one's as it comes.
     */
    static int run(
            File directory,
            List<String> classpath,
            String mainClass,
            Map<String, String> properties,
            List<String> arguments)
            throws IOException, InterruptedException {
        // In a file: an application's classpath is longer than the command line Windows takes.
        Path options = Files.createTempFile("elasticore", ".args");
        try {
            Files.write(options, options(classpath, mainClass, properties, arguments), platformCharset());
            Process process = new ProcessBuilder(
                            new File(System.getProperty("java.home"), "bin/java").getPath(), "@" + options)
                    .directory(directory)
                    .redirectInput(ProcessBuilder.Redirect.INHERIT)
                    .redirectErrorStream(true)
                    .start();
            copy(process, System.out);
            return process.waitFor();
        } finally {
            Files.deleteIfExists(options);
        }
    }

    /** The JVM's command line, an argument to a line, each quoted as the launcher's argument files are. */
    static List<String> options(
            List<String> classpath, String mainClass, Map<String, String> properties, List<String> arguments) {
        List<String> all = new ArrayList<>();
        // Read back as UTF-8, whatever the console's encoding is: this process's own output knows that one.
        for (String stream : new String[] {"stdout", "stderr"}) {
            all.add("-D" + stream + ".encoding=UTF-8");
            all.add("-Dsun." + stream + ".encoding=UTF-8");
        }
        properties.forEach((name, value) -> all.add("-D" + name + "=" + value));
        all.add("-cp");
        all.add(String.join(File.pathSeparator, classpath));
        all.add(mainClass);
        all.addAll(arguments);
        List<String> quoted = new ArrayList<>();
        for (String each : all) {
            quoted.add('"' + each.replace("\\", "\\\\").replace("\"", "\\\"") + '"');
        }
        return quoted;
    }

    /** The launcher reads the file in the platform's encoding, not in the JVM's default (UTF-8 since Java 18). */
    private static Charset platformCharset() {
        String name = System.getProperty("native.encoding");
        return name == null ? Charset.defaultCharset() : Charset.forName(name);
    }

    /** As it comes, not by the line: a question ends without one. */
    private static void copy(Process process, PrintStream out) throws IOException {
        Reader in = new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8);
        char[] some = new char[4096];
        for (int n = in.read(some); n >= 0; n = in.read(some)) {
            out.print(new String(some, 0, n));
            out.flush();
        }
    }
}
