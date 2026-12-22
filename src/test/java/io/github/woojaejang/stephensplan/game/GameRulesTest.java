package io.github.woojaejang.stephensplan.game;

import static org.assertj.core.api.Assertions.*;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.vo.PositionRange;
import java.util.*;
import org.junit.jupiter.api.Test;

class GameRulesTest {
  @Test
  void personalTotalsDriveTheTeamScore() {
    var totals = new LinkedHashMap<Long, Integer>();
    for (long id = 1; id <= 4; id++) totals.put(id, 0);
    QuizScoring.addQuestion(
        totals,
        List.of(new Answer(1, "X", 1), new Answer(2, "O", 2), new Answer(3, "O", 3)),
        "O",
        100,
        1);
    assertThat(totals.values()).containsExactly(0, 100, 99, 0);
    assertThat(QuizScoring.aggregate(List.of(0, 60, 80, 100), "MEAN").display()).isEqualTo(60);
    assertThat(QuizScoring.aggregate(List.of(0, 60, 80, 100), "MEDIAN").display()).isEqualTo(70);
    assertThat(new Ranking.Value(1, 3)).isLessThan(new Ranking.Value(334, 1000));
  }

  @Test
  void platformDistinguishesZeroFromMissing() {
    assertThat(PlatformGame.points(7, 3, 0, 10)).isZero();
    assertThatThrownBy(() -> PlatformGame.points(7, 3, null, 10)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> PlatformGame.points(7, 3, 4, 10)).isInstanceOf(RuleViolation.class);
  }

  @Test
  void tiedOrderValuesShareOneRangeAndPenaltiesKeepTheCorrectCount() {
    assertThat(SilentOrderGame.positionRanges(List.of(1L, 3L, 3L, 7L)))
        .containsExactly(
            new PositionRange(1, 1),
            new PositionRange(2, 3),
            new PositionRange(2, 3),
            new PositionRange(4, 4));
    assertThat(SilentOrderGame.points(5, 10, 3, 0)).isEqualTo(47);
    assertThat(SilentOrderGame.points(0, 10, 3, null)).isEqualTo(-3);
  }
}
