package dev.balakmran.sterling.evals.transcript;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ToolCallTest {
  private static ToolCall call(String tool) {
    return new ToolCall(tool, null, "{}", null, false, false, "");
  }

  @Test
  void everyAgentsShellToolIsAShellAndNothingElseIs() {
    for (String tool :
        List.of("Bash", "PowerShell", "shell", "bash", "powershell", "command_execution")) {
      assertThat(call(tool).isShell()).as(tool).isTrue();
    }
    for (String tool : List.of("Read", "view", "skill", "read_bash", "file_change", "")) {
      assertThat(call(tool).isShell()).as(tool).isFalse();
    }
  }

  @Test
  void everyAgentsFileToolIsAFileWriteAndNothingElseIs() {
    for (String tool :
        List.of(
            "Write",
            "Edit",
            "MultiEdit",
            "NotebookEdit",
            "apply_patch",
            "file_change",
            "create",
            "edit")) {
      assertThat(call(tool).isFileWrite()).as(tool).isTrue();
    }
    for (String tool : List.of("Read", "view", "Bash", "command_execution", "skill")) {
      assertThat(call(tool).isFileWrite()).as(tool).isFalse();
    }
  }
}
