package dev.arif.minikv.client;

import java.util.List;

/**
 * One page of a {@code SCAN} iteration. Pass {@link #cursor()} back into the
 * next {@code scan} call; iteration is complete when the cursor is
 * {@code "0"}.
 */
public record ScanResult(String cursor, List<String> keys) {
  public ScanResult {
    keys = keys == null ? List.of() : List.copyOf(keys);
  }

  /** True when this was the last page (cursor back to {@code "0"}). */
  public boolean isComplete() {
    return "0".equals(cursor);
  }
}
