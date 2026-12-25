package dev.turboism.pluginmanagement;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Command-line validation gate for packaged Python plugin {@code .zip} archives.
 *
 * <p>Delegates each supplied archive directly to {@link PythonPluginZipInstaller#inspectZip(Path)},
 * verifying archive bounds, path safety, and {@code plugin.json} manifest validity through the
 * production installer pipeline without extracting files to disk.</p>
 */
public final class PythonPluginZipValidationCli {

    private PythonPluginZipValidationCli() {}

    /**
     * Validates each supplied Python plugin {@code .zip} archive and prints a structured summary.
     *
     * <p>Exits with status {@code 2} when no archive paths are provided, {@code 1} when at least
     * one archive is rejected, and {@code 0} when every archive passes inspection.</p>
     *
     * @param args one or more paths to Python plugin {@code .zip} archives
     */
    public static void main(final String[] args) {
        final int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(final String[] args, final PrintStream out, final PrintStream err) {
        if (args == null || args.length == 0) {
            err.println("Usage: PythonPluginZipValidationCli <plugin.zip> [<plugin2.zip> ...]");
            return 2;
        }
        final List<String> failures = new ArrayList<>();
        for (String arg : args) {
            final Path zipPath = Path.of(arg);
            final PythonPluginZipInstaller.InspectionResult result = PythonPluginZipInstaller.inspectZip(zipPath);
            if (result.valid() && result.value() != null) {
                final PythonPluginZipInstaller.ValidatedPythonZip validated = result.value();
                out.println("PASS "
                        + zipPath.getFileName()
                        + " ("
                        + validated.descriptor().id()
                        + " "
                        + validated.descriptor().version()
                        + ", sha256="
                        + validated.zipSha256()
                        + ")");
            } else {
                failures.add(zipPath + ": " + result.code() + " " + result.message());
            }
        }
        if (!failures.isEmpty()) {
            for (String failure : failures) {
                err.println("FAIL " + failure);
            }
            return 1;
        }
        out.println("Python plugin ZIP validation passed for " + args.length + " archive(s).");
        return 0;
    }
}
