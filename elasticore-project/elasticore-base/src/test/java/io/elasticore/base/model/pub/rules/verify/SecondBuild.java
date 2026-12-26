package io.elasticore.base.model.pub.rules.verify;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What is true of a project that was built, whatever its model: built again without a change it stays as it is, no
 * migration is written, elcoreValidate finds nothing, and its DDL runs. CheckedRun asks it of every build of every test
 * where ELCORE_BUILD_TWICE=true, as the nightly job says: it takes the time of the tests once more.
 */
final class SecondBuild {

    static final boolean ASKED = "true".equals(System.getenv("ELCORE_BUILD_TWICE"));

    /** Builds that are for one time: they fold migrations into one, take a state over, or only look. */
    private static final String[] ONCE = {
        "elasticore.rules.list",
        "elasticore.ddl.squash",
        "elasticore.ddl.baseline",
        "elasticore.ddl.only",
        "elasticore.migration.check",
        "elasticore.validate",
        "elasticore.rules.check",
        "elasticore.ddl.erd"
    };

    private SecondBuild() {}

    /** Whether the build that ran with the System properties of now is one to repeat. */
    static boolean fits() {
        String base = System.getProperty(CheckedRun.BASE);
        if (!ASKED || base == null || !new File(base).isDirectory()) return false;
        for (String once : ONCE) if (System.getProperty(once) != null) return false;
        return true;
    }

    /** What a second build changes, and what a validation says after it: tried on a copy, the project is the test's. */
    static List<String> wrong(IntSupplier build, String log, StringBuffer printed) {
        String base = System.getProperty(CheckedRun.BASE);
        Map<String, String> settings = new TreeMap<String, String>();
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.startsWith("elasticore.") && System.getProperty(key).contains(base))
                settings.put(key, System.getProperty(key));
        }
        File copy = null;
        try {
            copy = Files.createTempDirectory("elcore-again").toFile();
            copy(new File(base).toPath(), copy.toPath());
            for (Map.Entry<String, String> s : settings.entrySet())
                System.setProperty(s.getKey(), s.getValue().replace(base, copy.getPath()));
            return wrong(build, copy, log, printed);
        } catch (IOException e) {
            return new ArrayList<String>(Collections.singletonList(String.valueOf(e)));
        } finally {
            for (Map.Entry<String, String> s : settings.entrySet()) System.setProperty(s.getKey(), s.getValue());
            if (copy != null) delete(copy);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        List<Path> all;
        try (Stream<Path> walk = Files.walk(from)) {
            all = walk.collect(Collectors.toList());
        }
        for (Path p : all) {
            Path at = to.resolve(from.relativize(p).toString());
            if (Files.isDirectory(p)) Files.createDirectories(at);
            else Files.copy(p, at, StandardCopyOption.COPY_ATTRIBUTES);
        }
    }

    private static void delete(File file) {
        File[] in = file.listFiles();
        if (in != null) for (File f : in) delete(f);
        file.delete();
    }

    private static List<String> wrong(IntSupplier build, File project, String log, StringBuffer printed) {
        List<String> wrong = new ArrayList<String>();
        try {
            Map<String, String> before = files(project);
            int code = build.getAsInt();
            if (code != 0) wrong.add("a second build without a change ended with " + code);
            Map<String, String> after = files(project);
            TreeSet<String> names = new TreeSet<String>(before.keySet());
            names.addAll(after.keySet());
            boolean keyClass = false;
            for (String f : names) {
                if (!before.containsKey(f)) wrong.add("a second build without a change wrote " + f);
                else if (!after.containsKey(f)) wrong.add("a second build without a change removed " + f);
                else if (before.get(f).equals(after.get(f))) continue;
                // Of its two texts each takes the place of the other, in every build.
                else if (CheckedRun.isKeyClassOf2x(log, f)) keyClass = true;
                else
                    wrong.add("a second build without a change wrote another " + f + "\n"
                            + difference(before.get(f), after.get(f)));
            }
            // A build of one domain is no build of the project: the others have still to come.
            if (code == 0 && !keyClass && System.getProperty("elasticore.domain") == null)
                validate(build, printed, wrong);
            // An index on a column the table does not have is written, and said (#323).
            if (!log.contains(" has no column ")) ddl(project, wrong);
        } catch (IOException e) {
            wrong.add(String.valueOf(e));
        }
        return wrong;
    }

    private static void validate(IntSupplier build, StringBuffer printed, List<String> wrong) {
        System.setProperty("elasticore.validate", "true");
        try {
            printed.setLength(0);
            int code = build.getAsInt();
            if (code != 0)
                wrong.add("elcoreValidate behind a build ended with " + code + ":\n"
                        + printed.substring(Math.max(0, printed.indexOf("[elcore3] validate"))));
        } finally {
            System.clearProperty("elasticore.validate");
        }
    }

    private static void ddl(File project, List<String> wrong) throws IOException {
        for (Map.Entry<String, String> f : files(project).entrySet()) {
            if (!f.getKey().endsWith("db/schema-h2.sql") || f.getKey().contains("!")) continue;
            try (TestDatabase db = new TestDatabase()) {
                db.run(f.getValue());
            } catch (java.sql.SQLException e) {
                wrong.add(f.getKey() + " does not run on H2: " + e.getMessage().replaceAll("\\s+", " "));
            }
        }
    }

    /** Every file but what a build's own folder has; of the merge base each file in it. */
    private static Map<String, String> files(File project) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        List<Path> all;
        try (Stream<Path> walk = Files.walk(project.toPath())) {
            all = walk.filter(Files::isRegularFile).collect(Collectors.toList());
        }
        for (Path f : all) {
            String name = project.toPath().relativize(f).toString().replace('\\', '/');
            if (name.matches("(.*/)?build/.*")) continue;
            if (!name.endsWith(".zip")) {
                out.put(name, new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                continue;
            }
            try (ZipFile zip = new ZipFile(f.toFile())) {
                for (ZipEntry e : Collections.list(zip.entries()))
                    out.put(name + "!" + e.getName(), text(zip.getInputStream(e)));
            }
        }
        return out;
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] part = new byte[8192];
        for (int n = in.read(part); n > 0; n = in.read(part)) out.write(part, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String difference(String before, String after) {
        String[] a = before.split("\n", -1);
        String[] b = after.split("\n", -1);
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            String x = i < a.length ? a[i] : "(no line)";
            String y = i < b.length ? b[i] : "(no line)";
            if (!x.equals(y)) return "  line " + (i + 1) + " was: " + x + "\n  line " + (i + 1) + " is:  " + y;
        }
        return "";
    }
}
