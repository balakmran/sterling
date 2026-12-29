package dev.balakmran.sterling.internal;

import java.io.File;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Tells which compile findings are on code that changed since a git reference.
 *
 * <p>A finding is new when its line changed or is beside a deletion, or when a line its message
 * names as {@code (line 5)} did: NullAway reports a new field that nothing initializes at the old
 * constructor, and names the field's line.
 */
final class CompileNewCode {
  // Nine digits at most, so every match fits an int.
  private static final Pattern NAMED_LINE = Pattern.compile("\\(line (\\d{1,9})\\)");

  private final ChangedLines.Result changed;
  private final Function<String, @Nullable String> repositoryPath;

  /**
   * Creates the test for one module.
   *
   * @param changed the lines changed since the reference
   * @param projectDir the module's directory, which the findings' paths are relative to
   */
  CompileNewCode(ChangedLines.Result changed, File projectDir) {
    this.changed = changed;
    this.repositoryPath = RepositoryPaths.ofProject(changed.workTree(), projectDir);
  }

  /**
   * Whether a finding is on new code.
   *
   * @param finding a compile finding
   * @return true when it is, or when its file is outside the work tree, where nothing shows its age
   */
  boolean isNew(FileFinding finding) {
    String file = finding.file();
    String path = file == null ? null : repositoryPath.apply(file);
    if (path == null) {
      return true;
    }
    Integer own = finding.line();
    if (own != null && changed.touches(path, own, own)) {
      return true;
    }
    Matcher named = NAMED_LINE.matcher(finding.message());
    while (named.find()) {
      int line = Integer.parseInt(named.group(1));
      if (changed.touches(path, line, line)) {
        return true;
      }
    }
    return false;
  }
}
