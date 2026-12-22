package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;
import static io.github.woojaejang.stephensplan.domain.PrizeSeries.Action.*;
import static org.assertj.core.api.Assertions.*;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.ShowState.*;
import io.github.woojaejang.stephensplan.game.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class PrizeSeriesTest {
  private final List<Long> ids = List.of(1L,2L,3L,4L);

  private MiniGames.Round score(TestGame kind, Integer... marks) {
    var values = new HashMap<Long,Integer>();
    var moves = new HashMap<Long,ChallengeGame.Move>();
    for (int i = 0; i < marks.length; i++) if (marks[i] != null) {
      values.put(ids.get(i), marks[i]);
      if (kind == STOPWATCH)
        moves.put(ids.get(i), new ChallengeGame.Move(null,null,7770 + (i == 0 ? -1 : 1)*marks[i]));
    }
    return MiniGames.score(kind,ids,values,values,moves);
  }

  private List<Integer> points(MiniGames.Round round) {
    return round.results().stream().map(MiniGames.Result::points).toList();
  }

  @Test
  void pointsAndInvalidRecords() {
    assertThat(MiniGames.EVENTS.stream().mapToInt(MiniGames.Event::maximum).sum()).isEqualTo(600);
    assertThat(points(score(STRIKE,0,309999,310000,310001))).containsExactly(100,98,0,0);
    var watch = score(STOPWATCH,10,10,11,null);
    assertThat(points(watch)).containsExactly(100,100,96,0);
    assertThat(watch.results().get(0).mark()).contains("7.760");
    assertThat(watch.results().get(1).mark()).contains("7.780");
    assertThat(points(score(STOPWATCH,0,1,2,3))).containsExactly(100,98,96,94);
    assertThat(points(score(GREED,0,27,5,27))).containsExactly(120,120,116,0);
    assertThat(points(score(UNIQUE,1,null,null,50))).containsExactly(60,59,0,0);
    assertThat(points(score(TERRITORY,15,1,0,null))).containsExactly(120,118,0,0);
    assertThat(points(score(RACE,10,10,null,null))).containsExactly(100,98,0,0);
  }

  @Test
  void sprintWaitsForEveryoneEvenAfterFirstPlaceAndDoesNotRewardTimeouts() {
    var token = UUID.randomUUID();
    var game = new MobileGame(token,RACE,ids,4,0,new RpsGame.Rules(false,false),2);
    game.phone(3, new MobileGame.Input(token,1,null,100), 12000);
    game.phone(2, new MobileGame.Input(token,1,null,100), 12000);
    game.phone(1, new MobileGame.Input(token,1,null,99), 31000);
    assertThat(game.board(32999).phase()).isEqualTo("OPEN");
    assertThat(game.board(33000).winners()).containsExactly(3L,2L);
    assertThat(game.result().results().getFirst().id()).isEqualTo(3);
    assertThat(points(game.result())).containsExactly(100,98,0,0);
  }

  @Test
  void duplicateNumbersDoNotTriggerAnotherRound() {
    var token = UUID.randomUUID();
    var game = new MobileGame(token,UNIQUE,ids,4,0,new RpsGame.Rules(false,false),2);
    for (var id : ids)
      game.phone(id, new MobileGame.Input(token,1,null,null,null,
          new ChallengeGame.Move(null,null,2)), 5000);
    game.board(20500);
    assertThat(game.board(60000).phase()).isEqualTo("DONE");
    assertThat(game.agrees(List.of())).isTrue();
    assertThat(points(game.result())).containsExactly(0,0,0,0);
  }

  @Test
  void greedConvertsThreeRoundsOnlyOnceAndDuplicateCashOutDoesNotAddMoney() {
    var token = UUID.randomUUID();
    var game = new MobileGame(token,GREED,ids,4,0,new RpsGame.Rules(false,false),2);
    for (int r = 1; r <= 3; r++) {
      long t = (r - 1)*25000L;
      var move = new MobileGame.Input(token,r,null,null,null,new ChallengeGame.Move(null,null,1));
      game.phone(1,move,t+4000);
      game.phone(1,move,t+5000);
      if (r == 1) game.phone(2,move,t+5000);
      assertThat(game.board(t+20000).phase()).isEqualTo("REVEAL");
      game.board(t+25000);
    }
    assertThat(game.board(75000).phase()).isEqualTo("DONE");
    assertThat(game.result().results().getFirst()).isEqualTo(new MiniGames.Result(1,1,120,"75점"));
    assertThat(points(game.result())).containsExactly(120,118,0,0);
  }

  @Test
  void podiumDoesNotSendFutureRanksAndEmptySeatsAreNotAwarded() {
    var draw = new Draw();
    draw.slot = 2;
    PrizeSeries.prepare(draw);
    var p = draw.series;
    var data = new HashMap<String,Object>();
    p.totals = MiniGames.standings(List.of(score(RACE,10,20,30,null)));
    assertThat(p.totals).hasSize(3);
    p.step = PrizeSeries.Step.THIRD;
    PrizeViews.add(data,draw,4);
    assertThat(data.get("rows")).isEqualTo(List.of(new PrizeViews.Row(null,null,3,96,null,null)));
    p.command(draw,new PrizeSeries.Command(NEXT,null));
    PrizeViews.add(data,draw,4);
    assertThat((List<?>)data.get("rows")).hasSize(2);
    assertThat(draw.winner).isNull();
    p.command(draw,new PrizeSeries.Command(NEXT,null));
    assertThat(draw.winner).isEqualTo(1L);
  }

  @Test
  void noEmptySeatsOnStageAfterUnsuccessfulRematch() {
    var token = UUID.randomUUID();
    var game = new RpsGame(token,ids,new RpsGame.Rules(false,true),0,true);
    for (int r = 1; r <= 2; r++) {
      game.command(new RpsGame.Command(token,r-1,RpsGame.Action.OPEN,RpsGame.Hand.ROCK),100*r);
      game.phone(1L,new MobileGame.Input(token,r,null,null,RpsGame.Hand.PAPER),100*r+1);
      game.phone(2L,new MobileGame.Input(token,r,null,null,RpsGame.Hand.ROCK),100*r+2);
      game.command(new RpsGame.Command(token,r,RpsGame.Action.CLOSE,null),100*r+3);
      assertThat(game.view(100*r+4).replay()).isTrue();
    }
    assertThat(game.view(220).reserved()).containsExactlyInAnyOrder(1L,2L);
    assertThatThrownBy(() -> game.command(new RpsGame.Command(token,2,
        RpsGame.Action.FINISH,null,List.of(1L)),225)).isInstanceOf(RuleViolation.class);
    assertThat(game.command(new RpsGame.Command(token,2,RpsGame.Action.FINISH,null,List.of(3L)),230))
        .containsExactlyInAnyOrder(1L,2L,3L);
  }

  @Test
  void rankChangesAndJointFirstDraw() {
    var first = score(RACE,1,2,3,4);
    var second = score(STRIKE,4,1,2,3);
    var rows = MiniGames.standings(List.of(first,second));
    assertThat(rows.getFirst()).isEqualTo(new MiniGames.Total(2,1,198,1));
    assertThat(rows.get(1)).isEqualTo(new MiniGames.Total(1,2,194,-1));
    var d = new Draw();
    d.slot = 2;
    PrizeSeries.prepare(d);
    var p = d.series;
    var next = new PrizeSeries.Command(NEXT,null);
    for (var e : MiniGames.EVENTS) {
      assertThat(p.kind).isEqualTo(e.kind());
      var marks = e.kind()==RACE ? score(RACE,1,2,3,4) :
          e.kind()==STRIKE ? score(STRIKE,2,1,3,4) : score(e.kind(),null,null,null,null);
      p.receive(d,List.of(),marks);
      assertThat(p.step).isEqualTo(PrizeSeries.Step.RESULT);
      p.command(d,next);
      if (p.rounds.size()<6) {
        assertThat(p.step).isEqualTo(PrizeSeries.Step.TOTAL);
        p.command(d,next);
      }
    }
    assertThat(p.step).isEqualTo(PrizeSeries.Step.THIRD);
    p.command(d,next);
    assertThat(p.step).isEqualTo(PrizeSeries.Step.TIE);
    assertThat(d.finished()).isFalse();
    p.command(d,new PrizeSeries.Command(SPECIAL_DRAW,null));
    assertThat(d.winner).isIn(1L,2L);
    assertThat(d.finished()).isTrue();
    assertThatThrownBy(()->p.command(d,new PrizeSeries.Command(SPECIAL_DRAW,null)))
        .isInstanceOf(RuleViolation.class);
    p.command(d,new PrizeSeries.Command(TABLE,null));
    assertThat(p.step).isEqualTo(PrizeSeries.Step.FINAL_TABLE);
  }
}
