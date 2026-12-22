package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static org.assertj.core.api.Assertions.*;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.OfflineRound.*;
import io.github.woojaejang.stephensplan.domain.Participant.Member;
import io.github.woojaejang.stephensplan.game.Ranking;
import io.github.woojaejang.stephensplan.repository.PromptStore;
import io.github.woojaejang.stephensplan.repository.RoundStore;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TeamRankingTest {
  private final ShowState state = new ShowState();
  private final List<OfflineRound> rounds = new ArrayList<>();
  private final Map<Long, Integer> hits = new HashMap<>();
  private final ScoreService scores = new ScoreService(
      new RoundStore(null, null) {
        @Override public List<OfflineRound> all(int game) { return rounds; }
      },
      new PromptStore(null, null) {
        @Override public List<PromptRun> quiz() {
          return state.config.quizItems().stream()
              .map(q -> new PromptRun(1L, "QUIZ", q.key(), 1, "REVEALED", null, null, 0, null))
              .toList();
        }
        @Override public Map<Long, Integer> quizCorrectCounts(List<PromptRun> included) { return hits; }
      });

  @BeforeEach
  void setup() {
    state.config = JsonMapper.builder().build().readValue(
        getClass().getResourceAsStream("/rehearsal/event.json"), EventConfig.class);
    state.progress.tiePriority = List.of(4, 3, 2, 1);
  }

  private OfflineRound addRound(int game, int unit, int... counts) {
    var round = new OfflineRound();
    rounds.add(round);
    round.game = game;
    round.number = rounds.size();
    round.unitPoints = unit;
    round.status = game == 1 ? "RESULTS_SHOWN" : "FINAL";
    round.confirmed = new Data();
    for (int t : TEAMS) {
      int n = counts[t - 1];
      if (game == 1) round.confirmed.teams.put(t, new TeamCount(t, 7, AttemptSource.AUTO, n));
      else round.confirmed.entries.put(t, IntStream.range(0, n)
          .mapToObj(i -> new Entry(i, "", 0, null, Verdict.O)).toList());
    }
    return round;
  }

  @Test
  void platformStartsWithLatestScoredRoundAndIgnoresSkippedOrUnfinishedRounds() {
    state.scene = Scene.RESULT_1;
    addRound(1, 10, 1, 7, 5, 4);
    addRound(1, 12, 6, 1, 2, 2);
    addRound(1, 14, 0, 7, 0, 0).status = "SKIPPED";
    addRound(1, 16, 0, 7, 0, 0).status = "ROUND_RUNNING";
    var result = scores.result(state, "1");
    assertThat(result.rows()).extracting("teamNo").containsExactly(1, 2, 3, 4);
    assertThat(result.rows()).extracting("score").containsExactly(82.0, 82.0, 74.0, 64.0);
    assertThat(result.decisions()).containsExactly("1조·2조 · 2R 성공 인원");
    assertThatThrownBy(() -> scores.setTies(state, "1", List.of(List.of(2, 1))))
        .isInstanceOf(RuleViolation.class);
  }

  @Test
  void quizUsesRatePerFrozenPlayerBeforeDrawForEqualMeansAndMedians() {
    state.progress.members.put(2, List.of(new Member(1, "A", 1), new Member(2, "B", 1),
        new Member(3, "C", 2), new Member(4, "D", 3), new Member(5, "E", 4)));
    state.progress.quizTotals.putAll(Map.of(1L, 100, 2L, 300, 3L, 200, 4L, 400, 5L, 0));
    hits.putAll(Map.of(1L, 1, 2L, 3, 3L, 3, 4L, 4));
    for (String method : List.of("MEAN", "MEDIAN")) {
      state.progress.quizMethod = method;
      var result = scores.result(state, "2");
      assertThat(result.rows()).extracting("teamNo").containsExactly(3, 2, 1, 4);
      assertThat(result.decisions()).containsExactly("1조·2조 · 조별 정답률");
    }
  }

  @Test
  void orderUsesDeductionThenLastRoundThenDrawAndOnlyAllowsCorrectingTheLastTie() {
    state.scene = Scene.RESULT_3;
    addRound(3, 10, 1, 2, 1, 1);
    addRound(3, 10, 0, 0, 0, 0).status = "SKIPPED";
    addRound(3, 10, 2, 1, 3, 2).confirmed.penalties.put(
        UUID.randomUUID(), new Penalty(3, "침묵 위반", 10));
    var result = scores.result(state, "3");
    assertThat(result.rows()).extracting("score").containsOnly(30.0);
    assertThat(result.rows()).extracting("teamNo").containsExactly(4, 1, 2, 3);
    assertThat(result.fallbackGroups()).hasSize(1);
    assertThatThrownBy(() -> scores.setTies(state, "3", List.of(List.of(3, 1))))
        .isInstanceOf(RuleViolation.class);
    scores.setTies(state, "3", List.of(List.of(1, 4)));
    assertThat(scores.result(state, "3").rows()).extracting("teamNo").containsExactly(1, 4, 2, 3);
    scores.changed(state, "3");
    assertThat(scores.result(state, "3").rows()).extracting("teamNo").containsExactly(4, 1, 2, 3);
  }

  private void place(String game, List<Integer> order) {
    var points = state.config.rankPointsByGame().get(game);
    state.progress.published.put(game, IntStream.range(0, 4)
        .mapToObj(i -> new Ranking.Row(order.get(i), i + 1, 0, points.get(i))).toList());
  }

  @Test
  void twoThirdPlacesCanStillWinByFourPoints() {
    place("1", TEAMS);
    place("2", TEAMS);
    place("3", List.of(3, 4, 2, 1));
    var result = scores.result(state, "final");
    assertThat(result.rows()).extracting("teamNo").containsExactly(3, 1, 2, 4);
    assertThat(result.rows()).extracting("score").containsExactly(232.0, 228.0, 218.0, 174.0);
    assertThat(result.rows()).extracting("points").containsOnly(0);
  }

  @Test
  void extraPointsBreakNoGamePlacementsAndGameThreeDecidesAnOverallTie() {
    place("1", TEAMS);
    place("2", TEAMS);
    place("3", List.of(3, 4, 2, 1));
    var previous = new HashMap<>(state.progress.published);
    state.progress.tiePriority = TEAMS;
    state.progress.extraPoints.add(new ShowState.ExtraPoints(UUID.randomUUID(),
        List.of(1), 4, "기여", 1L));
    state.progress.extraPoints.add(new ShowState.ExtraPoints(UUID.randomUUID(),
        List.of(2), 14, "", 2L));
    var result = scores.result(state, "final");
    assertThat(result.rows()).extracting("teamNo").containsExactly(3, 2, 1, 4);
    assertThat(result.rows()).extracting("score").containsExactly(232.0, 232.0, 232.0, 174.0);
    assertThat(result.decisions()).containsExactly("1조·2조·3조 · 게임 3 순위");
    assertThat(result.fallbackGroups()).isEmpty();
    assertThat(state.progress.published).isEqualTo(previous);
  }

  @Test
  void allPlacementsGiveDistinctTotalsAndNoLeaderIsUnbeatableAfterTwoGames() {
    assertThat(state.config.rankPointsByGame()).isEqualTo(Map.of(
        "1", List.of(80, 64, 48, 32), "2", List.of(120, 102, 84, 66), "3", List.of(100, 76, 52, 28)));
    var orders = new ArrayList<List<Integer>>();
    for (int a : TEAMS) for (int b : TEAMS) for (int c : TEAMS) for (int d : TEAMS) {
      var order = List.of(a, b, c, d);
      if (order.containsAll(TEAMS)) orders.add(order);
    }
    int tested = 0;
    for (var one : orders) {
      place("1", one);
      for (var two : orders) {
        place("2", two);
        var possibleWinners = new HashSet<Integer>();
        for (var three : orders) {
          place("3", three);
          var result = scores.result(state, "final");
          assertThat(result.decisions()).isEmpty();
          assertThat(result.rows()).extracting("score").doesNotHaveDuplicates();
          possibleWinners.add(result.rows().getFirst().teamNo());
          tested++;
        }
        assertThat(possibleWinners.size()).isGreaterThan(1);
      }
    }
    assertThat(tested).isEqualTo(13_824);
  }
}
