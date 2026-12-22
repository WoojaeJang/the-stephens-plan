package io.github.woojaejang.stephensplan.service;

import io.github.woojaejang.stephensplan.domain.ShowState.Draw;
import io.github.woojaejang.stephensplan.domain.PrizeSeries.Step;
import io.github.woojaejang.stephensplan.game.MiniGames;
import java.util.*;
import java.util.function.LongFunction;

final class PrizeViews {
  private PrizeViews() {}

  record Row(String label, Integer teamNo, int rank, int points, String mark, Integer change) {}

  // Only the currently revealed part of the competition is sent to the projector.
  static void add(Map<String,Object> data, Draw d, int count) {
    var p = d.series;
    var labels = ShowService.drawLabels(d);
    var teams = new HashMap<Long,Integer>();
    for (var member : d.members) teams.put(member.id(),member.teamNo());
    LongFunction<ShowService.Survivor> person = id -> new ShowService.Survivor(labels.get(id),teams.get(id));
    data.put("step",p.step);
    data.put("testGame",p.kind);
    data.put("survivorLimit",p.target(count));
    if (d.slot == 6) data.put("rpsRules", ShowService.STAGE_RULES);
    if (p.step == Step.QUALIFIED || p.step == Step.STAGE || p.step == Step.DONE) {
      var names = p.step == Step.QUALIFIED ? p.qualified : p.finalists;
      data.put("selected",names.stream().map(id -> person.apply(id)).toList());
    }
    if (d.slot != 2) return;
    data.put("number",p.rounds.size() + (p.step == Step.READY ? 1 : 0));
    data.put("event",MiniGames.event(p.kind));
    if (p.step == Step.READY) return;
    if (p.step == Step.RESULT) {
      data.put("rows",p.rounds.getLast().results().stream().filter(r -> r.rank()>0).limit(10)
          .map(r -> new Row(labels.get(r.id()),teams.get(r.id()),r.rank(),r.points(),r.mark(),null)).toList());
      return;
    }
    int reveal = switch (p.step) {
      case THIRD -> 3;
      case SECOND -> 2;
      case TIE, FIRST -> 1;
      default -> 0;
    };
    data.put("rows",p.totals.stream()
        .filter(t -> reveal == 0 || (t.rank() >= reveal && t.rank() <= 3))
        .limit(reveal == 0 ? 10 : p.totals.size())
        .map(t -> new Row(labels.get(t.id()),teams.get(t.id()),t.rank(),t.points(),null,t.change())).toList());
  }
}
