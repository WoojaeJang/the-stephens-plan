package io.github.woojaejang.stephensplan.game;

import io.github.woojaejang.stephensplan.domain.vo.PositionRange;
import java.util.*;

public final class SilentOrderGame {
  private SilentOrderGame() {}

  public static List<PositionRange> positionRanges(List<Long> sorted) {
    List<PositionRange> ranges = new ArrayList<>();
    for (int start = 0; start < sorted.size(); ) {
      int end = start + 1;
      while (end < sorted.size() && sorted.get(start).equals(sorted.get(end))) end++;
      var range = new PositionRange(start + 1, end);
      for (int i = start; i < end; i++) ranges.add(range);
      start = end;
    }
    return ranges;
  }

  public static int points(int correct, int unit, int deduction, Integer floor) {
    int score = correct * unit - deduction;
    return floor == null ? score : Math.max(floor, score);
  }
}
