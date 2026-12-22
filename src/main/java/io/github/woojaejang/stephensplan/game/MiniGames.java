package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;

import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import java.util.*;

// Individual prize points never enter the team score ledger.
public final class MiniGames {
  private MiniGames() {}

  public record Event(TestGame kind, int maximum, int decrement, int seconds) {}
  public static final List<Event> EVENTS = List.of(
      new Event(RACE, 100, 2, 30), new Event(STRIKE, 100, 2, 20),
      new Event(STOPWATCH, 100, 2, 20), new Event(GREED, 120, 2, 15),
      new Event(UNIQUE, 60, 1, 15), new Event(TERRITORY, 120, 2, 20));
  public static final int EDGE = 310_000; // Thousandths of a rink unit, measured at rest.

  public record Result(long id, int rank, int points, String mark) {}
  public record Round(TestGame kind, List<Result> results) {}
  public record Total(long id, int rank, int points, Integer change) {}

  public static Event event(TestGame kind) {
    return EVENTS.stream().filter(e -> e.kind() == kind).findFirst().orElseThrow();
  }

  public static boolean valid(TestGame kind, Integer value) {
    if (value == null || value < 0) return false;
    return switch (kind) {
      case STRIKE -> value < EDGE;
      case STOPWATCH, RACE -> true;
      case GREED, TERRITORY, UNIQUE -> value > 0;
      default -> false;
    };
  }

  // Times tied to the millisecond still use the actual arrival order for the sprint.
  public static Round score(TestGame kind, List<Long> ids, Map<Long,Integer> metrics,
                            Map<Long,Integer> finishTimes, Map<Long,ChallengeGame.Move> moves) {
    var event = event(kind);
    Map<Long,Integer> values = kind == RACE ? finishTimes : metrics;
    Comparator<Long> byValue = Comparator.comparingInt(values::get);
    if (kind == GREED || kind == TERRITORY) byValue = byValue.reversed();
    var order = ids.stream().filter(id -> valid(kind, values.get(id))).sorted(byValue).toList();
    List<Result> results = new ArrayList<>();
    int rank = 0;
    for (int i = 0; i < order.size(); i++) {
      long id = order.get(i);
      int v = values.get(id);
      if (i == 0 || kind == RACE || values.get(order.get(i-1)) != v) rank = i + 1;
      int points = Math.max(1, event.maximum() - (rank-1) * event.decrement());
      String mark = switch (kind) {
        case RACE -> String.format(Locale.ROOT, "%.3f초", v/1000.0);
        case STRIKE -> String.format(Locale.ROOT, "거리 %.3f", v/1000.0);
        case STOPWATCH -> String.format(Locale.ROOT, "%.3f초 · ±%.3f", moves.get(id).value()/1000.0, v/1000.0);
        case GREED -> v + "점";
        case UNIQUE -> v + "번";
        case TERRITORY -> String.format(Locale.ROOT, "%.4f%%", v/10000.0);
        default -> throw new IllegalArgumentException();
      };
      results.add(new Result(id, rank, points, mark));
    }
    for (long id : ids) if (!valid(kind, values.get(id))) {
      String reason = switch (kind) {
        case RACE -> metrics.getOrDefault(id,0) + "m · 미완주";
        case STRIKE -> values.containsKey(id) ? "경계 밖" : "미제출";
        case UNIQUE -> moves.containsKey(id) ? "중복" : "미제출";
        case GREED -> "0점";
        case TERRITORY -> values.containsKey(id) ? "0%" : "미제출";
        default -> "미제출";
      };
      results.add(new Result(id, 0, 0, reason));
    }
    return new Round(kind, results);
  }

  public static List<Total> standings(List<Round> rounds) {
    var sum = new HashMap<Long,Integer>();
    var previous = new HashMap<Long,Integer>();
    for (int i=0; i<rounds.size(); i++) {
      if (i == rounds.size()-1 && i > 0) {
        for (long id : sum.keySet())
          previous.put(id, 1 + (int)sum.values().stream().filter(v -> v > sum.get(id)).count());
      }
      for (var item : rounds.get(i).results()) sum.merge(item.id(), item.points(), Integer::sum);
    }
    // Empty places should stay empty during a small rehearsal. If nobody scores in six
    // events, keep the entire tied field for the single prize draw.
    boolean allZero = sum.values().stream().noneMatch(value -> value > 0);
    var order = sum.keySet().stream()
        .filter(id -> sum.get(id)>0 || allZero && rounds.size()==EVENTS.size())
        .sorted(Comparator.<Long>comparingInt(sum::get).reversed().thenComparingLong(Long::longValue)).toList();
    var totals = new ArrayList<Total>();
    int rank = 0;
    for (int i=0; i<order.size(); i++) {
      long id = order.get(i);
      int points = sum.get(id);
      if (i == 0 || sum.get(order.get(i-1)) != points) rank = i+1;
      totals.add(new Total(id, rank, points, previous.containsKey(id) ? previous.get(id)-rank : null));
    }
    return totals;
  }
}
