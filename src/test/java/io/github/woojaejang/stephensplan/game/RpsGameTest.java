package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.game.RpsGame.Action.*;
import static io.github.woojaejang.stephensplan.game.RpsGame.Hand.*;
import static org.assertj.core.api.Assertions.*;

import io.github.woojaejang.stephensplan.domain.RuleViolation;
import io.github.woojaejang.stephensplan.game.RpsGame.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class RpsGameTest {
  private final UUID run = UUID.randomUUID();
  private final List<Long> ids = List.of(1L, 2L, 3L, 4L);

  private MobileGame.Input pick(int round, Hand hand) {
    return new MobileGame.Input(run, round, null, null, hand);
  }

  @Test void bothRulesWorkAgainstEveryHandAndTheHostCannotChangeAfterOpening() {
    for (boolean ties : List.of(false, true)) {
      for (Hand host : Hand.values()) {
        var g = new RpsGame(run, ids, new Rules(false, ties), 0);
        assertThat(g.view(0).phase()).isEqualTo("HOST");
        assertThatThrownBy(() -> g.phone(1, pick(1, ROCK), 0)).isInstanceOf(RuleViolation.class);
        g.command(new Command(run, 0, OPEN, host), 1000);
        assertThatThrownBy(() -> g.command(new Command(run, 1, OPEN, ROCK), 1001))
            .isInstanceOf(RuleViolation.class);
        assertThatThrownBy(() -> g.command(new Command(run, 1, FINISH, null), 1001))
            .isInstanceOf(RuleViolation.class);
        var win = switch (host) { case ROCK -> PAPER; case PAPER -> SCISSORS; case SCISSORS -> ROCK; };
        var lose = switch (host) { case ROCK -> SCISSORS; case PAPER -> ROCK; case SCISSORS -> PAPER; };
        g.phone(1, pick(1, lose), 1200);
        g.phone(2, pick(1, host), 1300);
        g.phone(3, pick(1, lose), 1400);
        g.phone(1, pick(1, win), 15999);
        assertThat(g.phone(1, null, 15999).rps().hand()).isEqualTo(win);
        assertThat(g.phone(1, null, 15999).rps().host()).isNull();
        assertThat(g.view(15999).host()).isNull();
        assertThatThrownBy(() -> g.phone(4, pick(1, win), 16000)).isInstanceOf(RuleViolation.class);
        var result = g.view(16000);
        assertThat(result.phase()).isEqualTo("REVEAL");
        assertThat(result.host()).isEqualTo(host);
        assertThat(result.players()).isEqualTo(ties ? List.of(1L,2L) : List.of(1L));
        assertThat(g.phone(4, null, 16000).phase()).isEqualTo("OUT");
        assertThat(g.view(60000)).isEqualTo(result);
        assertThat(g.command(new Command(run, 1, FINISH, null), 61000)).isEqualTo(result.players());
      }
    }
  }

  @Test void aWipeoutReplaysOnlyTheLastEntrantsAndStaleInputsCannotChangeAnotherRound() {
    var game = new RpsGame(run, ids, new Rules(false, false), 0);
    game.command(new Command(run, 0, OPEN, ROCK), 0);
    game.phone(1, pick(1, PAPER), 1);
    game.phone(3, pick(1, PAPER), 2);
    game.command(new Command(run, 1, CLOSE, null), 10);
    game.command(new Command(run, 1, OPEN, SCISSORS), 20);
    assertThatThrownBy(() -> game.phone(2, pick(2, ROCK), 30)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> game.phone(1, pick(1, ROCK), 30)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> game.command(new Command(UUID.randomUUID(), 2, CLOSE, null), 31))
        .isInstanceOf(RuleViolation.class);
    game.phone(3, pick(2, PAPER), 33);
    game.command(new Command(run, 2, CLOSE, null), 40);
    assertThat(game.view(41).replay()).isTrue();
    assertThat(game.view(41).players()).containsExactly(1L,3L);
    assertThatThrownBy(() -> game.command(new Command(run, 2, FINISH, null), 42))
        .isInstanceOf(RuleViolation.class);
    game.command(new Command(run, 2, OPEN, PAPER), 50);
    assertThat(game.view(51).responded()).isEmpty();
    assertThat(game.view(51).host()).isNull();
    assertThat(game.phone(3, null, 52).phase()).isEqualTo("OPEN");
    game.phone(3, pick(3, SCISSORS), 53);
    game.command(new Command(run, 3, CLOSE, null), 60);
    assertThat(game.command(new Command(run, 3, FINISH, null), 61)).containsExactly(3L);
  }

  @Test void randomModeCommitsAHiddenHandEachRoundAndAcceptsNoHostOverride() {
    for (boolean ties : List.of(false,true)) {
      var g = new RpsGame(run, ids, new Rules(true,ties), 0);
      assertThat(g.view(0).phase()).isEqualTo("OPEN");
      assertThat(g.view(0).host()).isNull();
      g.phone(1,pick(1,ROCK),1);
      g.phone(2,pick(1,SCISSORS),2);
      g.phone(3,pick(1,PAPER),3);
      g.command(new Command(run,1,CLOSE,null),4);
      assertThat(g.view(5).players()).hasSize(ties ? 2 : 1);
      assertThat(g.view(5).host()).isNotNull();
      assertThatThrownBy(() -> g.command(new Command(run,1,OPEN,ROCK),6))
          .isInstanceOf(RuleViolation.class);
      g.command(new Command(run,1,OPEN,null),7);
      assertThat(g.view(8).round()).isEqualTo(2);
      assertThat(g.view(8).host()).isNull();
      assertThat(g.view(15007).replay()).isTrue();
    }
  }
}
