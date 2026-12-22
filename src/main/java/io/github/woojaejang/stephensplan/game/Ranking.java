package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.GameTypes.TEAMS;

import java.util.*;
import java.util.function.IntFunction;

public final class Ranking {
  private Ranking() {}

  public record Value(long numerator, int denominator) implements Comparable<Value> {
    public Value {
      if (denominator <= 0) throw new IllegalArgumentException("denominator");
    }

    public int compareTo(Value other) {
      return Long.compare(numerator * other.denominator, other.numerator * denominator);
    }

    public String key() {
      long a = Math.abs(numerator), b = denominator;
      while (b != 0) {
        long rem = a % b;
        a = b;
        b = rem;
      }
      return numerator / a + "/" + denominator / a;
    }

    public double display() {
      if (denominator == 1) return numerator;
      return Math.round(100.0 * numerator / denominator) / 100.0;
    }
  }

  public record Row(int teamNo, int rank, double score, int points) {}

  public record Tie(String key, List<Integer> teams) {}

  // Compare exact fractions before rounding for the screen. Higher values win each criterion.
  public record Criterion(String label, IntFunction<Value> value) {}

  public record Result(List<Row> rows, List<Tie> fallbackGroups, List<String> decisions) {}

  public static Result rank(
      String scope, Map<Integer, Value> scores, List<Criterion> criteria,
      List<Integer> priority, Map<String, List<Integer>> overrides, List<Integer> points) {
    List<Row> rows = new ArrayList<>();
    List<Tie> fallback = new ArrayList<>();
    List<String> decisions = new ArrayList<>();
    for (var group : split(TEAMS, scores::get)) {
      var places = List.of(group);
      for (var criterion : criteria) {
        if (places.stream().allMatch(g -> g.size() == 1)) break;
        var next = new ArrayList<List<Integer>>();
        for (var tied : places) {
          var parts = split(tied, criterion.value());
          if (parts.size() > 1) decisions.add(label(tied) + " · " + criterion.label());
          next.addAll(parts);
        }
        places = next;
      }
      for (var tied : places) {
        if (tied.size() > 1) {
          String key = scope + ":" + scores.get(tied.getFirst()).key() + ":" + tied;
          var order = overrides.get(key);
          boolean corrected = order != null && order.size() == tied.size() && order.containsAll(tied);
          tied = corrected ? order : tied.stream().sorted(Comparator.comparingInt(priority::indexOf)).toList();
          fallback.add(new Tie(key, tied));
          decisions.add(label(tied) + (corrected ? " · 사회자 정정" : " · 사전 추첨순"));
        }
        for (int team : tied) {
          int place = rows.size() + 1;
          rows.add(new Row(team, place, scores.get(team).display(),
              "final".equals(scope) ? 0 : points.get(place - 1)));
        }
      }
    }
    return new Result(rows, fallback, decisions);
  }

  private static List<List<Integer>> split(
      List<Integer> teams, IntFunction<Value> value) {
    var groups = new TreeMap<Value, List<Integer>>(Comparator.reverseOrder());
    for (int team : teams)
      groups.computeIfAbsent(value.apply(team), k -> new ArrayList<>()).add(team);
    return List.copyOf(groups.values());
  }

  private static String label(List<Integer> teams) {
    return String.join("·", teams.stream().map(t -> t + "조").toList());
  }
}
