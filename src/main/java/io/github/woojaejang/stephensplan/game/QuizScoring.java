package io.github.woojaejang.stephensplan.game;

import io.github.woojaejang.stephensplan.domain.Answer;
import java.util.*;

public final class QuizScoring {
  private QuizScoring() {}

  public static void addQuestion(
      Map<Long, Integer> totals, List<Answer> answers, String key, int first, int step) {
    int rank = 0;
    for (var a : answers)
      if (a.optionId().equals(key) && totals.containsKey(a.participantId())) {
        totals.merge(a.participantId(), Math.max(0, first - rank * step), Integer::sum);
        rank++;
      }
  }

  public static Ranking.Value aggregate(List<Integer> values, String method) {
    if (values.isEmpty()) return new Ranking.Value(0, 1);
    if ("MEAN".equals(method))
      return new Ranking.Value(values.stream().mapToLong(Integer::longValue).sum(), values.size());
    var sorted = values.stream().sorted().toList();
    int middle = sorted.size() / 2;
    return sorted.size() % 2 == 0
        ? new Ranking.Value((long) sorted.get(middle - 1) + sorted.get(middle), 2)
        : new Ranking.Value(sorted.get(middle), 1);
  }
}
