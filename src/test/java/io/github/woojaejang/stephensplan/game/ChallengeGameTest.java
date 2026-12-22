package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;
import static org.assertj.core.api.Assertions.*;

import io.github.woojaejang.stephensplan.domain.RuleViolation;
import io.github.woojaejang.stephensplan.game.ChallengeGame.Move;
import java.util.*;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class ChallengeGameTest {
  private final UUID run = UUID.randomUUID();
  private final List<Long> players = LongStream.rangeClosed(1,42).boxed().toList();

  private MobileGame.Input input(Move m) {
    return new MobileGame.Input(run,1,null,null,null,m);
  }
  private MobileGame.Input choose(int value) {
    return input(new Move(null,null,value));
  }

  @Test void uniqueUsesLastPickHidesItAndExcludesDuplicatesAndMissingVotes() {
    var game = new MobileGame(run,UNIQUE,players,2,0);
    assertThatThrownBy(() -> game.phone(1, choose(2),2999)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> game.phone(1, choose(51),3000)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> game.phone(44, choose(1),3001)).isInstanceOf(RuleViolation.class);
    game.phone(1,choose(1),3200);
    game.phone(2,choose(1),3300);
    game.phone(3,choose(45),3400);
    game.phone(4,choose(5),3500);
    assertThat(game.board(18000).remainingMs()).isEqualTo(105000);
    game.phone(3,choose(3),122999);
    var open=game.board(122999);
    assertThat(open.challenge().durationMs()).isEqualTo(120000);
    assertThat(open.positions()).isEmpty();
    assertThat(open.challenge().moves()).isEmpty();
    assertThat(open.challenge().answered()).hasSize(4);
    assertThat(game.phone(3,null,122999).challenge().move().value()).isEqualTo(3);
    assertThatThrownBy(() -> game.phone(3, choose(2),123000)).isInstanceOf(RuleViolation.class);
    assertThat(game.board(123001).challenge().order()).containsExactly(3L,4L);
    assertThat(game.agrees(List.of(3L,4L))).isFalse();
    assertThat(game.board(129500).winners()).containsExactly(3L,4L);
    assertThat(game.agrees(List.of(3L,4L))).isTrue();
    assertThat(game.agrees(List.of(4L,3L))).isFalse();
  }

  @Test void tooFewEligibleResultsReopenWithoutAwardingAbsentPlayers() {
    var game = new MobileGame(run,UNIQUE,players,2,0);
    game.phone(1,choose(1),3000);
    game.phone(2,choose(1),3000);
    game.phone(3,choose(2),3000);
    var view=game.board(123000);
    assertThat(view.challenge().retry()).isTrue();
    assertThat(view.winners()).isEmpty();
    assertThat(game.board(129500).round()).isEqualTo(2);
    assertThat(game.board(132500).challenge().answered()).isEmpty();
    assertThat(game.challengeView(132500).choices()).isEmpty();
    assertThat(game.challengeView(132500).remainingMs()).isEqualTo(120000);
    assertThatThrownBy(() -> game.phone(1,choose(4),132501)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> game.finishChallenge(run,1,132501)).isInstanceOf(RuleViolation.class);
  }

  @Test void operatorSeesLiveNumbersAndCanFinishOnlyTheCurrentOpenRound() {
    var game = new MobileGame(run,UNIQUE,players,2,0);
    assertThatThrownBy(() -> game.finishChallenge(run,1,2999)).isInstanceOf(RuleViolation.class);
    game.phone(1,choose(5),3001);
    game.phone(2,choose(5),3002);
    var first = game.challengeView(3003);
    assertThat(first.singles()).isEmpty();
    game.phone(2,choose(2),3004);
    game.phone(3,choose(7),3005);
    assertThat(first.choices()).containsExactlyInAnyOrderEntriesOf(Map.of(1L,5,2L,5));
    assertThat(game.challengeView(3006).singles()).containsExactlyInAnyOrder(2,5,7);
    assertThat(game.board(3007).challenge().moves()).isEmpty();
    assertThatThrownBy(() -> game.finishChallenge(UUID.randomUUID(),1,3008)).isInstanceOf(RuleViolation.class);
    game.finishChallenge(run,1,3100);
    assertThat(game.board(3101).phase()).isEqualTo("REVEAL");
    assertThatThrownBy(() -> game.phone(1,choose(1),3102)).isInstanceOf(RuleViolation.class);
    assertThatThrownBy(() -> game.finishChallenge(run,1,3103)).isInstanceOf(RuleViolation.class);
    assertThat(game.board(9600).winners()).containsExactly(2L,1L);
    assertThat(game.agrees(List.of(2L))).isFalse();
    assertThat(game.agrees(List.of(2L,1L))).isTrue();
    assertThat(game.challengeView(9700).choices()).containsEntry(1L,5);
    var other = new MobileGame(run,GREED,players,2,0);
    assertThat(other.challengeView(3000)).isNull();
    assertThatThrownBy(() -> other.finishChallenge(run,1,3000)).isInstanceOf(RuleViolation.class);
  }

  @Test void manualEndNeverRetriesOrAwardsDuplicatesWhenTooFewQualify() {
    for (boolean single : List.of(true, false)) {
      var game = new MobileGame(run,UNIQUE,players,3,0);
      game.phone(1,choose(1),3000);
      game.phone(2,choose(1),3000);
      if (single) game.phone(3,choose(45),3000);
      game.finishChallenge(run,1,4000);
      assertThat(game.board(4001).challenge().retry()).isFalse();
      assertThat(game.agrees(List.of())).isFalse();
      var done = game.board(10500);
      assertThat(done.phase()).isEqualTo("DONE");
      assertThat(done.winners()).isEqualTo(single ? List.of(3L) : List.of());
      assertThat(game.agrees(done.winners())).isTrue();
      assertThat(game.agrees(List.of(1L))).isFalse();
    }
  }

  @Test void allFourChallengesAllowTwoMinutesOrAnEarlyFinish() {
    var entries = Map.of(STRIKE, new Move(-5,80,null), UNIQUE, new Move(null,null,2),
        TERRITORY, new Move(50,200,null), STOPWATCH, new Move(null,null,7770));
    entries.forEach((kind, move) -> {
      var timed = new MobileGame(run,kind,players,1,0);
      assertThat(timed.phone(1,null,3000).remainingMs()).isEqualTo(120000);
      assertThat(timed.board(3000).challenge().durationMs()).isEqualTo(120000);
      timed.phone(1,input(move),122999);
      assertThat(timed.challengeView(122999).answered()).containsExactly(1L);
      assertThat(timed.board(122999).phase()).isEqualTo("OPEN");
      assertThatThrownBy(() -> timed.phone(2,input(move),123000)).isInstanceOf(RuleViolation.class);
      assertThat(timed.board(123000).phase()).isEqualTo("REVEAL");
      assertThat(timed.board(132000).winners()).containsExactly(1L);

      var early = new MobileGame(run,kind,players,3,0);
      early.phone(1,input(move),12000);
      assertThat(early.board(12001).challenge().moves()).isEmpty();
      early.finishChallenge(run,1,12002);
      assertThat(early.challengeView(12002).phase()).isEqualTo("REVEAL");
      assertThatThrownBy(() -> early.phone(2,input(move),12003)).isInstanceOf(RuleViolation.class);
      assertThat(early.board(22000).winners()).containsExactly(1L);
      assertThat(early.agrees(List.of(1L))).isTrue();
      assertThat(early.agrees(List.of())).isFalse();
    });
  }

  @Test void stopwatchMeasuresTheFirstHoldAndOrdersByAbsoluteError() {
    var game = new MobileGame(run,STOPWATCH,players,2,0);
    assertThatThrownBy(() -> game.phone(1,choose(7770),3200)).isInstanceOf(RuleViolation.class);
    game.phone(1,choose(7600),13500);
    game.phone(1,choose(7770),15000);
    game.phone(2,choose(7833),16000);
    game.phone(3,choose(7770),22000);
    assertThat(game.board(123000).positions()).containsEntry(1L,170).containsEntry(2L,63);
    assertThat(game.board(130000).winners()).containsExactly(3L,2L);
  }

  @Test void cashoutIsOncePerRoundAndExplosionTimesStayHidden() {
    var game = new MobileGame(run,GREED,players,1,0);
    long ready = 0;
    for (int round=1; round<=3; round++) {
      long start=ready+3000;
      var cash=new MobileGame.Input(run,round,null,null,null,new Move(null,null,1));
      assertThat(game.phone(1,null,start).remainingMs()).isEqualTo(15000);
      assertThat(game.board(start).remainingMs()).isEqualTo(15000);
      int received=game.phone(1,cash,start+3000).challenge().move().value();
      assertThat(received).isEqualTo(105);
      assertThat(game.phone(1,cash,start+6500).value()).isEqualTo(round*received);
      if (round==1) game.phone(2,cash,start+4500);
      long after=start+15001;
      assertThatThrownBy(()->game.phone(3,cash,after)).isInstanceOf(RuleViolation.class);
      assertThat(game.board(after).phase()).isEqualTo("REVEAL");
      assertThat(game.board(after).positions()).containsEntry(3L,0);
      ready=after+4500;
      game.board(ready);
    }
    assertThat(game.board(ready).winners()).containsExactly(1L);
  }

  @Test void territoryClipsExactHalfPlanesAndSharesCoincidentStars() {
    var game = new MobileGame(run,TERRITORY,players,1,0);
    assertThatThrownBy(()->game.phone(1,input(new Move(1001,0,null)),3000)).isInstanceOf(RuleViolation.class);
    game.phone(1,input(new Move(250,350,null)),3200);
    game.phone(2,input(new Move(750,350,null)),3400);
    game.phone(3,input(new Move(750,350,null)),3600);
    var reveal=game.board(123000);
    assertThat(reveal.positions()).containsOnly(entry(1L,500000),entry(2L,250000),entry(3L,250000));
    assertThat(reveal.challenge().cells().get(1L)).hasSize(4);
    assertThat(game.board(131000).winners()).containsExactly(1L);
  }

  @Test void theWholeStarMapIsAssignedOnce() {
    var game=new MobileGame(run,TERRITORY,players,3,0);
    for (long id:players) game.phone(id,input(new Move((int)(id*73%1000),(int)(id*157%700),null)),3600);
    assertThat(game.board(122999).challenge().cells()).isEmpty();
    var scores=game.board(123000).positions();
    assertThat(scores).hasSize(42);
    assertThat(scores.values().stream().mapToInt(v->v).sum()).isCloseTo(1000000,within(21));
    assertThat(game.board(131000).winners()).hasSize(3).doesNotHaveDuplicates();
  }

  @Test void aRightwardShotPointsRightWhenFacingTheCentreFromEverySeat() {
    var game = new MobileGame(run,STRIKE,players,1,0);
    for (long id:players) game.phone(id,input(new Move(36,70,null)),4000);
    var frames = game.board(123000).challenge().frames();
    int[] start=frames.getFirst(), next=frames.get(1);
    for(int i=0; i<42; i++) {
      int x=start[2*i], y=start[2*i+1];
      int dx=next[2*i]-x, dy=next[2*i+1]-y;
      assertThat(dx*y-dy*x).isPositive();
      assertThat(dx*x+dy*y).isNegative();
    }
  }

  @Test void headOnShotsReboundAwayFromTheCentre() {
    var game = new MobileGame(run,STRIKE,List.of(1L,2L),1,0);
    for (long id : List.of(1L,2L)) game.phone(id,input(new Move(0,97,null)),4000);
    var frames = game.board(123000).challenge().frames();
    assertThat(frames.get(25)[1]).isPositive().isLessThan(500);
    assertThat(frames.get(50)[1]).isGreaterThan(frames.get(25)[1]);
    assertThat(frames.get(50)[3]).isLessThan(frames.get(25)[3]);
  }

  @Test void simultaneousShotsNeverPassThroughTheRingAndFinishInDisplayedDistanceOrder() {
    var game = new MobileGame(run,STRIKE,players,3,0);
    assertThatThrownBy(()->game.phone(1,input(new Move(90,90,null)),3600)).isInstanceOf(RuleViolation.class);
    for (long id:players) game.phone(id,input(new Move(0,80,null)),4000);
    assertThat(game.board(122999).challenge().frames()).isEmpty();
    var reveal = game.board(123000);
    var frames = reveal.challenge().frames();
    assertThat(frames).hasSize(121);
    assertThat(frames.getFirst()).hasSize(84);
    assertThat(frames.get(25)[1]).isLessThan(frames.getFirst()[1]);
    // A symmetric 42-stone shot can form a stationary ring on first contact.
    for(int i=0;i<42;i++) {
      int[] last=frames.getLast();
      int j=(i+1)%42;
      assertThat(Math.hypot(last[i*2]-last[j*2],last[i*2+1]-last[j*2+1]))
          .isGreaterThanOrEqualTo(358);
    }
    var order=reveal.challenge().order();
    assertThat(order).hasSize(42).isSortedAccordingTo(Comparator.comparingInt(reveal.positions()::get));
    for(int i=0;i<42;i++){
      int x=frames.getLast()[i*2], y=frames.getLast()[i*2+1];
      assertThat(reveal.positions().get(reveal.players().get(i)))
          .isCloseTo((int)Math.round(100*Math.hypot(x,y)),within(72));
    }
    assertThat(game.board(132000).winners()).containsExactlyElementsOf(order.subList(0,3));
  }
}
