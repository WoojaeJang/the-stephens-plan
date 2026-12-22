package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;
import static org.assertj.core.api.Assertions.*;
import io.github.woojaejang.stephensplan.domain.RuleViolation;
import java.util.*;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class MobileGameTest {
  private final UUID run = UUID.randomUUID();
  private final List<Long> players = LongStream.rangeClosed(1, 42).boxed().toList();

  @Test void gateUsesTheLastChoiceAndOnlyFillsEmptySeatsAtFifteenSeconds() {
    var game = new MobileGame(run, GATE, players, 3, 0);
    var vote = new MobileGame.Input(run, 1, 2, null);
    assertThatThrownBy(() -> game.phone(1, vote, 2999)).isInstanceOf(RuleViolation.class);
    game.phone(1, new MobileGame.Input(run, 1, 4, null), 3000);
    game.phone(1, vote, 17999);
    assertThat(game.board(17999).positions()).containsOnly(entry(1L, 2));
    var reveal = game.board(18000);
    assertThat(reveal.positions()).hasSize(42).containsEntry(1L, 2);
    assertThat(game.phone(2, null, 18001).auto()).isTrue();
    assertThat(game.phone(1, null, 18001).auto()).isFalse();
    assertThatThrownBy(() -> game.phone(3, vote, 18002)).isInstanceOf(RuleViolation.class);
    assertThat(game.board(22500).positions()).isEmpty();
    assertThatThrownBy(() -> game.phone(1, vote, 22501)).isInstanceOf(RuleViolation.class);
  }

  @Test void gateShowsTheFinalPositionsBeforeOpeningDoorsAndReportingPhoneResults() {
    var game = new MobileGame(run, GATE, players, 3, 0);
    game.phone(1, new MobileGame.Input(run, 1, 1, null), 3000);
    assertThat(game.board(3200).positions()).containsOnly(entry(1L, 1));
    // All four doors stay occupied and two safe doors always leave at least four players.
    for (int i=0; i<8; i++) game.phone(i+2, new MobileGame.Input(run, 1, 1+i%4, null), 8000);
    game.phone(1, new MobileGame.Input(run, 1, 4, null), 17999);
    var placed = game.board(18000);
    assertThat(placed.positions()).hasSize(42).containsEntry(1L, 4);
    assertThat(placed.assigned()).hasSize(33).doesNotContain(1L);
    assertThat(game.board(18999).opened()).isZero();
    for (long id : players) {
      var phone = game.phone(id, null, 18500);
      assertThat(phone.phase()).isEqualTo("PLACED");
      assertThat(phone.value()).isEqualTo(placed.positions().get(id));
      assertThat(phone.auto()).isEqualTo(id > 9);
      assertThat(phone.saved()).isFalse();
    }
    for (int n = 1; n <= 4; n++) {
      var b = game.board(19000 + (n-1)*500);
      assertThat(b.opened()).isEqualTo(n);
      assertThat(b.positions()).isEqualTo(placed.positions());
    }
    assertThat(game.phone(1, null, 20500).phase()).isEqualTo("PLACED");
    assertThat(game.phone(1, null, 21250).phase())
        .isEqualTo(placed.dropped().contains(1L) ? "OUT" : "REVEAL");
    var next = game.board(22500);
    assertThat(next.round()).isEqualTo(2);
    assertThat(next.positions()).isEmpty();
    assertThat(next.assigned()).isEmpty();
    assertThat(next.opened()).isZero();
  }

  @Test void crowdedDoorsNeverEliminateTheRequiredSurvivors() {
    var game = new MobileGame(run, GATE, players, 3, 0);
    for (long p : players) game.phone(p, new MobileGame.Input(run, 1, 1, null), 3000);
    assertThat(game.board(18000).dropped()).hasSize(39);
    assertThat(game.board(22500).winners()).hasSize(3).doesNotHaveDuplicates();
  }

  @Test void unansweredDoorsFinishForEveryTarget() {
    for (int k = 1; k < players.size(); k++) {
      var game = new MobileGame(run, GATE, players, k, 0);
      long t = 3000;
      for (int n = 0; n < players.size() && game.board(t).winners().isEmpty(); n++) {
        var board = game.board(t + 15000);
        assertThat(board.dropped()).isNotEmpty();
        t += 19500;
      }
      assertThat(game.board(t).winners()).hasSize(k).doesNotHaveDuplicates();
    }
  }

  @Test void raceAcceptsCumulativeBatchesAndKeepsTheOrderOfCrossing() {
    var game = new MobileGame(run, RACE, players, 2, 0);
    game.phone(1, new MobileGame.Input(run, 1, null, 9), 5000);
    game.phone(1, new MobileGame.Input(run, 1, null, 7), 5100);
    assertThat(game.phone(1, null, 6000).value()).isEqualTo(9);
    game.phone(9, new MobileGame.Input(run, 1, null, 100), 16000);
    game.phone(9, new MobileGame.Input(run, 1, null, 100), 17000);
    game.phone(1, new MobileGame.Input(run, 1, null, 100), 18000);
    assertThat(game.board(18001).winners()).containsExactly(9L, 1L);
    assertThat(game.board(18001).players()).startsWith(9L, 1L);
  }

  @Test void raceTimeoutUsesDistanceAndRejectsOtherRuns() {
    var game = new MobileGame(run, RACE, players, 2, 0);
    assertThatThrownBy(() -> game.phone(1, new MobileGame.Input(UUID.randomUUID(), 1, null, 100), 5000))
        .isInstanceOf(RuleViolation.class);
    game.phone(20, new MobileGame.Input(run, 1, null, 61), 20000);
    game.phone(21, new MobileGame.Input(run, 1, null, 93), 22000);
    assertThat(game.board(33000).winners()).containsExactly(21L, 20L);
  }
}
