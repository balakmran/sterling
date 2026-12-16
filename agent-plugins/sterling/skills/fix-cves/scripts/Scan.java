import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Checks what the build resolves for known vulnerabilities and writes
 * build/sterling-agent/cves.json. It changes nothing else.
 *
 * <p>OSV's Maven database is downloaded to build/sterling-agent/ and matched there: nothing about
 * the project is sent anywhere. STERLING_OSV_DATABASE names a local copy to use instead, or a
 * mirror's URL.
 *
 * <p>Exits 1, leaving no cves.json, when the database can't be read, a dependency isn't resolved or
 * no project applies the java plugin: then nothing is known, which is not the same as no
 * vulnerabilities.
 *
 * <p>Usage, from the project root: {@code java <skill>/scripts/Scan.java}
 *
 * <p>Java 17 language only, so a JDK below 21 still runs it.
 */
class Scan {
  public static void main(String[] args) throws Exception {
    if (args.length != 0) {
      System.err.println("usage: Scan.java (no arguments)");
      System.exit(2);
    }
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    Path wrapper = Path.of(windows ? "gradlew.bat" : "gradlew").toAbsolutePath();
    if (!Files.isRegularFile(wrapper)) {
      System.err.println("Scan.java: no ./gradlew here; run from the project root.");
      System.exit(2);
    }
    if (!windows && !Files.isExecutable(wrapper)) {
      System.err.println("Scan.java: ./gradlew isn't executable; run chmod +x gradlew.");
      System.exit(2);
    }
    String self = System.getProperty("jdk.launcher.sourcefile");
    if (self == null) {
      throw new IllegalStateException("run this file with java <path>/Scan.java");
    }
    Path initScript = Path.of(self).toAbsolutePath().resolveSibling("scan.init.gradle.kts");

    Files.deleteIfExists(Path.of("build", "sterling-agent", "cves.json"));
    // Every project must be configured, to be scanned. Isolated Projects, whose property has had
    // two names, needs the configuration cache, so both go.
    Process gradle =
        new ProcessBuilder(
                List.of(
                    wrapper.toString(),
                    "-q",
                    "--no-configure-on-demand",
                    "--no-configuration-cache",
                    "-Dorg.gradle.unsafe.isolated-projects=false",
                    "-Dorg.gradle.isolated-projects=false",
                    "--init-script",
                    initScript.toString(),
                    "sterlingCveScan"))
            .inheritIO()
            .start();
    if (gradle.waitFor() != 0) {
      System.err.println(
          "Scan.java: the scan failed, so nothing is known about this build's vulnerabilities.");
      System.exit(1);
    }
    System.out.println("cves: build/sterling-agent/cves.json");
  }
}
