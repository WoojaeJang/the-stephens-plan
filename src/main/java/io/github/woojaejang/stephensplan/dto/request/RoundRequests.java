package io.github.woojaejang.stephensplan.dto.request;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;

import io.github.woojaejang.stephensplan.domain.OfflineRound.TeamCount;
import java.util.*;

public class RoundRequests {
  public record PlatformEdit(PlatformOperation operation, List<TeamCount> teams) {}

  public record AddRound(int unitPoints) {}

  public record Choices(Map<Integer, ChanceType> choices) {}

  public record Lineup(Topic topic, Direction direction, Map<Integer, List<Long>> members) {}

  public record ChanceUse(boolean used) {}

  public record Mark(int teamNo, Long participantId, boolean all, Verdict mark) {}

  public record Penalty(int teamNo, String reason, int points) {}
}
