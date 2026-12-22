package io.github.woojaejang.stephensplan.domain;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;
import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

import io.github.woojaejang.stephensplan.domain.ShowState.Draw;
import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import io.github.woojaejang.stephensplan.game.MiniGames;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Part of the existing draw snapshot. A new stage never overwrites the global exclusion list.
public final class PrizeSeries {
  public enum Step { READY, RESULT, TOTAL, THIRD, SECOND, TIE, FIRST, FINAL_TABLE, QUALIFIED, STAGE, DONE }
  public enum Action { NEXT, SPECIAL_DRAW, TABLE, PODIUM, AWARD, FINALISTS }
  public record Command(Action action, List<Long> participantIds) {}
  public Step step = Step.READY;
  public TestGame kind;
  public List<MiniGames.Round> rounds = new ArrayList<>();
  public List<MiniGames.Total> totals = List.of();
  public List<Long> qualified = List.of(), finalists = List.of(), awards = List.of();
  public UUID lastRun, lastDisplay;
  public List<Long> lastResult = List.of();

  public static void prepare(Draw draw) {
    if (draw.slot == 1 || draw.slot == 3) {
      draw.courseIndex = draw.slot == 1 ? 4 : 5;
      return;
    }
    var series = new PrizeSeries();
    series.kind = switch (draw.slot) {
      case 2 -> RACE;
      case 4 -> GATE;
      case 5 -> BLACK_HOLE;
      case 6 -> RPS;
      default -> throw RuleViolation.phase();
    };
    draw.series = series;
  }

  public boolean initial() {
    return step == Step.READY && rounds.isEmpty() && qualified.isEmpty();
  }

  public int target(int count) {
    if (kind == GATE) return Math.max(3,(count+1)/2);
    if (kind == BLACK_HOLE) return (count+1)/2;
    if (kind == COLLAPSE || kind == CROWN) return 3;
    return count;
  }

  public void receive(Draw d, List<Long> ids, MiniGames.Round result) {
    lastRun = d.runId;
    lastDisplay = d.displayId;
    lastResult = List.copyOf(ids);
    d.runId = d.displayId = null;
    if (d.slot == 2) {
      if (result == null || result.kind() != MiniGames.EVENTS.get(rounds.size()).kind())
        throw RuleViolation.phase();
      rounds.add(result);
      totals = MiniGames.standings(rounds);
      step = Step.RESULT;
    } else if (kind == COLLAPSE || kind == CROWN) {
      finalists = lastResult;
      step = Step.STAGE;
    } else {
      qualified = lastResult;
      step = Step.QUALIFIED;
    }
    d.setupVersion++;
  }

  public List<Long> leaders() {
    return totals.stream().filter(t -> t.rank()==1)
        .map(MiniGames.Total::id).toList();
  }

  private void first(Draw d) {
    var best = leaders();
    if (best.size() > 1) step = Step.TIE;
    else {
      d.winner = best.getFirst();
      step = Step.FIRST;
    }
  }

  private void next(Draw d) {
    switch (step) {
      case RESULT -> {
        if (rounds.size() < MiniGames.EVENTS.size()) step = Step.TOTAL;
        else {
          var scores = totals;
          if (scores.stream().anyMatch(t -> t.rank()==3)) step = Step.THIRD;
          else if (scores.stream().anyMatch(t -> t.rank()==2)) step = Step.SECOND;
          else first(d);
        }
      }
      case TOTAL -> {
        kind = MiniGames.EVENTS.get(rounds.size()).kind();
        step = Step.READY;
      }
      case THIRD -> {
        if (totals.stream().anyMatch(t -> t.rank()==2)) step = Step.SECOND;
        else first(d);
      }
      case SECOND -> first(d);
      case QUALIFIED -> {
        if (d.slot != 5 && qualified.size() == 3) {
          finalists = qualified;
          step = Step.STAGE;
        } else {
          kind = switch (d.slot) {
            case 4 -> COLLAPSE;
            case 5 -> null; // The race uses the full four-course relay.
            case 6 -> CROWN;
            default -> throw RuleViolation.phase();
          };
          if (d.slot == 5) d.courseIndex = 6;
          step = Step.READY;
        }
      }
      default -> throw RuleViolation.phase();
    }
  }

  public void command(Draw d, Command input) {
    if (input.action() == null || d.running()) throw RuleViolation.phase();
    var ids = input.participantIds();
    switch (input.action()) {
      case NEXT -> next(d);
      case SPECIAL_DRAW -> {
        if (step != Step.TIE) throw RuleViolation.phase();
        var best = leaders();
        d.winner = best.get(ThreadLocalRandom.current().nextInt(best.size()));
        step = Step.FIRST;
      }
      case TABLE, PODIUM -> {
        if (step != Step.FIRST && step != Step.FINAL_TABLE) throw RuleViolation.phase();
        step = input.action() == Action.TABLE ? Step.FINAL_TABLE : Step.FIRST;
      }
      case FINALISTS -> {
        if ((d.slot != 4 && d.slot != 6) || !(initial() || step == Step.STAGE)) throw RuleViolation.phase();
        var eligible = d.members.stream().map(Participant.Member::id).filter(id -> !d.excluded.contains(id)).toList();
        check(ids != null && ids.size()==3 && new HashSet<>(ids).size()==3 && eligible.containsAll(ids),
            "participantIds","제외하지 않은 출전자 세 명을 선택해 주세요.");
        check(step == Step.STAGE || eligible.size()==3, "participantIds","먼저 예선을 진행하세요.");
        finalists = List.copyOf(ids);
        step = Step.STAGE;
      }
      case AWARD -> {
        if (step != Step.STAGE && step != Step.DONE) throw RuleViolation.phase();
        if (d.slot == 4) {
          check(ids != null && ids.size()==1 && finalists.contains(ids.getFirst()),
              "participantIds","무대 진출자 중 승자 한 명을 선택해 주세요.");
          d.winner = ids.getFirst();
        } else {
          if (d.slot != 6 || finalists.size()!=3) throw RuleViolation.phase();
          awards = List.copyOf(finalists);
        }
        step = Step.DONE;
      }
    }
    d.setupVersion++;
  }
}
