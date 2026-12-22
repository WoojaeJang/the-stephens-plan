package io.github.woojaejang.stephensplan.dto.request;

import io.github.woojaejang.stephensplan.domain.GameTypes.Action;
import io.github.woojaejang.stephensplan.domain.GameTypes.Scene;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public class ShowRequests {
  public record Flow(Action action) {}

  public record Review(Integer index) {}

  public record Navigation(Scene scene, Integer number, boolean restart) {}

  public record ResetStep(Scene scene) {}

  public record ResetEvent(boolean confirmed) {}

  public record Appointment(long participantId) {}

  public record Exclusion(boolean excluded) {}

  public record JoinUrl(String url) {}

  public record Members(List<Long> participantIds) {}

  public record QuizKey(String correctId) {}

  public record Award(List<Integer> teams, BigDecimal points, String reason, Boolean announce) {}

  public record Ties(List<List<Integer>> orderedGroups) {}

  public record Excluded(List<Long> participantIds) {}

  public record DrawCourse(Integer courseIndex) {}

  public record SurvivorLimit(Integer survivorLimit) {}

  public record DrawStart(Integer setupVersion, UUID displayId) {}

  public record DrawAbort(UUID runId) {}

  public record FinishChallenge(UUID runId, int round) {}

  public record DrawResult(UUID runId, UUID displayId, Long participantId, List<Long> survivorIds) {}

  public record Winner(Long participantId) {}
}
