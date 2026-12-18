package dev.balakmran.sterling.evals.grade.world;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** A {@code cves.json} as the schema describes it, for tests. */
public final class CvesJson {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final List<ObjectNode> findings = new ArrayList<>();
  private final ArrayNode notInDatabase = MAPPER.createArrayNode();
  private final ArrayNode notScanned = MAPPER.createArrayNode();
  private String newest = "2026-12-01";

  /** An empty scan result. */
  public static CvesJson scan() {
    return new CvesJson();
  }

  /** The date of the database's newest advisory. */
  public CvesJson newest(String date) {
    newest = date;
    return this;
  }

  /** A vulnerable module, used by the files given as {@code path=true|false|test|unknown}. */
  public CvesJson finding(String module, String version, String... usedBy) {
    ObjectNode finding = MAPPER.createObjectNode();
    finding.put("module", module);
    finding.put("version", version);
    finding.put("jar", true);
    finding.putNull("lowestClean");
    finding.putNull("newestCleanPatch");
    finding.putNull("jump");
    finding.putNull("leastVulnerable");
    finding.putObject("unavailable");
    finding.putObject("successors");
    finding.putArray("controlledBy").add("direct");
    finding.putObject("newer");
    finding.putArray("path").add(module + ":" + version);
    finding.putArray("projects").add(":");
    finding.putArray("scopes").add("runtimeClasspath");
    ObjectNode uses = finding.putObject("usedBy");
    for (String use : usedBy) {
      String[] parts = use.split("=", 2);
      switch (parts[1]) {
        case "true" -> uses.put(parts[0], true);
        case "false" -> uses.put(parts[0], false);
        default -> uses.put(parts[0], parts[1]);
      }
    }
    ObjectNode advisory = finding.putArray("advisories").addObject();
    advisory.put("id", "GHSA-xxxx-" + module.hashCode());
    advisory.putArray("cve").add("CVE-2026-0001");
    advisory.put("severity", "HIGH");
    advisory.put("summary", "A flaw");
    advisory.putArray("fixed").add("9.9.9");
    advisory.put("url", "https://osv.dev/vulnerability/GHSA-xxxx");
    findings.add(finding);
    return this;
  }

  /** Sets {@code controlledBy} on the latest finding. */
  public CvesJson controlledBy(String value) {
    ObjectNode latest = findings.get(findings.size() - 1);
    latest.putArray("controlledBy").add(value);
    return this;
  }

  /** A release the repositories refuse, on the latest finding. */
  public CvesJson unavailable(String release, String why) {
    findings.get(findings.size() - 1).withObject("/unavailable").put(release, why);
    return this;
  }

  /** An advisory id the database lacks, named by a file. */
  public CvesJson notInDatabase(String id, String file) {
    ObjectNode entry = notInDatabase.addObject();
    entry.put("id", id);
    entry.putArray("files").add(file);
    return this;
  }

  /** A project without the java plugin. */
  public CvesJson notScanned(String project) {
    notScanned.add(project);
    return this;
  }

  @Override
  public String toString() {
    ObjectNode root = MAPPER.createObjectNode();
    root.put("schemaVersion", 1);
    ObjectNode database = root.putObject("database");
    database.put("newestAdvisory", newest);
    database.put("refreshed", false);
    root.put("scanned", 12);
    root.set("notScanned", notScanned);
    ArrayNode all = root.putArray("findings");
    findings.forEach(all::add);
    root.set("notInDatabase", notInDatabase);
    return root.toString();
  }
}
