package io.github.woojaejang.stephensplan.domain;

import io.github.woojaejang.stephensplan.domain.EventConfig.Option;
import java.util.*;

public record PromptRun(
    long id,
    String kind,
    String key,
    int attempt,
    String status,
    Content content,
    String correctId,
    long lastSeq,
    Result result) {
  public record Content(String text, List<Option> options) {}

  public record Result(
      Map<String, Integer> counts,
      String winner,
      String correctId,
      String fastestName,
      boolean tied) {}

  public boolean open() {
    return "OPEN".equals(status);
  }
}
