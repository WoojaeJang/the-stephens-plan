package io.github.woojaejang.stephensplan.domain;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;

import io.github.woojaejang.stephensplan.domain.vo.PositionRange;
import java.util.*;

public class OfflineRound {
  public int game, number, unitPoints;
  public String status;
  public Data draft, confirmed;

  public boolean scored() {
    return game == 1 ? "RESULTS_SHOWN".equals(status) : "FINAL".equals(status);
  }

  public boolean skipped() {
    return "SKIPPED".equals(status);
  }

  // Persist the deadline with the round. Polling, reconnects and a restarted
  // server all observe the same end without a background timer or extra writes.
  public static String effectiveStatus(String status, Object endsAt) {
    return "ROUND_RUNNING".equals(status) && endsAt instanceof Number end
            && System.currentTimeMillis() >= end.longValue()
        ? "ROUND_ENDED" : status;
  }

  public static class Data {
    public Long endsAt;
    public Map<Integer, TeamCount> teams = new LinkedHashMap<>();
    public Topic topic;
    public Direction direction;
    public Map<Integer, List<Entry>> entries = new LinkedHashMap<>();
    public Map<Integer, List<Long>> lineup = new LinkedHashMap<>();
    public int turn;
    public Set<Integer> chanceUsed = new LinkedHashSet<>();
    public Map<UUID, Penalty> penalties = new LinkedHashMap<>();
  }

  public record TeamCount(
      int teamNo, Integer attemptCount, AttemptSource attemptSource, Integer successCount) {}

  public record Entry(long id, String name, long value, PositionRange range, Verdict mark) {
    public Entry marked(Verdict next) {
      return new Entry(id, name, value, range, next);
    }
  }

  public record Penalty(int teamNo, String reason, int points) {}
}
