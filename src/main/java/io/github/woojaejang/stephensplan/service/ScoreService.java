package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.OfflineRound.*;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.Award;
import io.github.woojaejang.stephensplan.game.*;
import java.math.BigDecimal;
import io.github.woojaejang.stephensplan.repository.PromptStore;
import io.github.woojaejang.stephensplan.repository.RoundStore;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ScoreService {
  private final RoundStore rounds;
  private final PromptStore prompts;

  public ScoreService(RoundStore rounds, PromptStore prompts) {
    this.rounds = rounds;
    this.prompts = prompts;
  }

  public record OrderScore(
      int teamNo, int correct, int total, int marked, int raw, int deduction, int score) {}

  public static List<OrderScore> orderScore(Data data, int unit, Integer floor) {
    List<OrderScore> rows = new ArrayList<>();
    for (int team : TEAMS) {
      var entries = data.entries.getOrDefault(team, List.of());
      int correct = (int) entries.stream().filter(e -> e.mark() == Verdict.O).count();
      int marked = (int) entries.stream().filter(e -> e.mark() != null).count();
      int deduction =
          data.penalties.values().stream()
              .filter(p -> p.teamNo() == team)
              .mapToInt(Penalty::points)
              .sum();
      rows.add(
          new OrderScore(
              team,
              correct,
              entries.size(),
              marked,
              correct * unit,
              deduction,
              SilentOrderGame.points(correct, unit, deduction, floor)));
    }
    return rows;
  }

  public Ranking.Result result(ShowState s, String scope) {
    var scores = new LinkedHashMap<Integer, Ranking.Value>();
    for (int team : TEAMS) scores.put(team, new Ranking.Value(0, 1));
    var criteria = new ArrayList<Ranking.Criterion>();
    if ("2".equals(scope)) {
      var members = s.members(2);
      for (int team : TEAMS) {
        var totals = members.stream().filter(m -> m.teamNo() == team)
            .map(m -> s.progress.quizTotals.getOrDefault(m.id(), 0)).toList();
        scores.put(team, QuizScoring.aggregate(totals, s.progress.quizMethod));
      }
      // The number of questions is common to all teams. Unanswered questions count as misses.
      if (new TreeSet<>(scores.values()).size() < TEAMS.size()) {
        var questions = scoredQuiz(s);
        var hits = prompts.quizCorrectCounts(questions);
        criteria.add(new Ranking.Criterion("조별 정답률", team -> {
          var players = members.stream().filter(m -> m.teamNo() == team).toList();
          long count = players.stream().mapToLong(m -> hits.getOrDefault(m.id(), 0)).sum();
          return new Ranking.Value(count, Math.max(1, players.size() * questions.size()));
        }));
      }
    } else if ("final".equals(scope)) {
      extraTotals(s).forEach((team, total) -> add(scores, team, total));
      var order = new HashMap<Integer, Integer>();
      for (var row : s.progress.published.getOrDefault("3", List.of()))
        order.put(row.teamNo(), row.rank());
      if (order.size() == TEAMS.size())
        criteria.add(new Ranking.Criterion("게임 3 순위", team -> new Ranking.Value(-order.get(team), 1)));
      for (String game : List.of("1", "2", "3"))
        for (var row : s.progress.published.getOrDefault(game, List.of()))
          add(scores, row.teamNo(), row.points());
    } else {
      var deductions = new HashMap<Integer, Integer>();
      if ("3".equals(scope))
        criteria.add(new Ranking.Criterion("총 감점이 적은 조", team ->
            new Ranking.Value(-deductions.getOrDefault(team, 0), 1)));
      // RoundStore returns round numbers in ascending order, including added rounds.
      for (var round : rounds.all(Integer.parseInt(scope)).reversed()) {
        if (!round.scored() || !s.countsRound(round)) continue;
        var counts = new HashMap<Integer, Integer>();
        if (round.game == 1) {
          for (var t : round.confirmed.teams.values()) {
            add(scores, t.teamNo(), t.successCount() * round.unitPoints);
            counts.put(t.teamNo(), t.successCount());
          }
        } else {
          for (var row : orderScore(round.confirmed, round.unitPoints, s.config.orderFloor())) {
            add(scores, row.teamNo(), row.score());
            deductions.merge(row.teamNo(), row.deduction(), Integer::sum);
            counts.put(row.teamNo(), row.correct());
          }
        }
        String label = round.number + "R " + (round.game == 1 ? "성공 인원" : "정답 인원");
        criteria.add(new Ranking.Criterion(label, team -> new Ranking.Value(counts.get(team), 1)));
      }
    }
    return Ranking.rank(scope, scores, criteria, s.progress.tiePriority,
        s.progress.tieOrders, s.config.rankPointsByGame().get(scope));
  }

  private void add(Map<Integer, Ranking.Value> values, int team, long points) {
    values.put(team, new Ranking.Value(values.get(team).numerator() + points, 1));
  }

  // Runs once inside the startup transaction. Keep unfinished corrections private.
  public void upgradeScores(ShowState s) {
    var p = s.progress;
    boolean legacyTies = p.tiePriority == null;
    if (legacyTies) p.drawPriority();
    p.scoringVersion = ShowState.SCORING_VERSION;
    var decisions = new HashMap<String, List<String>>();
    for (String key : List.of("1", "2", "3", "final")) {
      if (!p.published.containsKey(key)) continue;
      if ("final".equals(key) || legacyTies && !p.dirty.contains(key) && available(s, key)) {
        var updated = result(s, key);
        p.published.put(key, updated.rows());
        decisions.put(key, updated.decisions());
      } else {
        var points = s.config.rankPointsByGame().get(key);
        p.published.put(key, p.published.get(key).stream().map(row ->
            new Ranking.Row(row.teamNo(), row.rank(), row.score(), points.get(row.rank() - 1))).toList());
      }
    }
    updateSlide(s, s.scene, s.display, decisions);
    for (var slide : p.completedScenes) {
      updateSlide(s, slide.scene(), slide.data(), decisions);
      var board = slide.board();
      if (board == null) continue;
      if (slide.scene() == Scene.LOBBY) board.remove("tiePriority");
      if (board.get("games") instanceof Map<?, ?> shown) {
        var games = new LinkedHashMap<String, Map<Integer, Integer>>();
        for (var id : shown.keySet()) {
          var rows = p.published.get(id.toString());
          if (rows != null) games.put(id.toString(), pointsByTeam(rows));
        }
        board.put("games", games);
      }
      if (board.get("source") instanceof String source && source.startsWith("게임 ")) {
        var rows = p.published.get(source.substring(3));
        if (rows != null) board.put("order", rows.stream().map(Ranking.Row::teamNo).toList());
      }
    }
  }

  private static void updateSlide(ShowState s, Scene scene, Map<String, Object> data,
      Map<String, List<String>> decisions) {
    if (data.containsKey("chanceLimit") && scene.game() > 0)
      data.put("rankPoints", s.config.rankPointsByGame().get(String.valueOf(scene.game())));
    if (data.get("scope") instanceof String key && s.progress.published.containsKey(key)) {
      data.put("rows", s.progress.published.get(key));
      if (decisions.containsKey(key)) data.put("decisions", decisions.get(key));
      if ("final".equals(key)) {
        data.put("games", s.progress.published);
        data.put("extraPoints", extraTotals(s));
      }
    }
  }

  private static Map<Integer, Integer> pointsByTeam(List<Ranking.Row> rows) {
    var points = new LinkedHashMap<Integer, Integer>();
    rows.forEach(row -> points.put(row.teamNo(), row.points()));
    return points;
  }

  public static Map<Integer, Long> extraTotals(ShowState s) {
    Map<Integer, Long> totals = new LinkedHashMap<>();
    for (var team : TEAMS) totals.put(team, 0L);
    for (var award : s.progress.extraPoints)
      for (var team : award.teams()) totals.merge(team, award.points(), Long::sum);
    return totals;
  }

  public static boolean canAnnounce(ShowState s) {
    var draw = s.currentDraw();
    return s.progress.reviewing == null && s.progress.collapseTest == null
        && !"OPEN".equals(s.progress.phase) && (draw == null || !draw.running());
  }

  void awardPractice(ShowState s) {
    if (!s.progress.practiceAwards.isEmpty()) return;
    int rank = 0;
    for (var team : s.progress.practice) {
      rank++;
      if (team.bonus() == 0) continue;
      var input = new Award(List.of(team.teamNo()), BigDecimal.valueOf(team.bonus()),
          "연습 문제 평균 " + rank + "위", false);
      s.progress.practiceAwards.add(award(s, null, input));
    }
  }

  void clearPractice(ShowState s) {
    var progress = s.progress;
    progress.practice.clear();
    progress.practiceTop = new ArrayList<>();
    if (progress.extraPoints.removeIf(item -> progress.practiceAwards.contains(item.id())))
      changed(s, "final");
    progress.practiceAwards.clear();
  }

  UUID award(ShowState s, UUID id, Award input) {
    var teams = input.teams();
    check(teams != null && !teams.isEmpty() && new HashSet<>(teams).size() == teams.size()
            && teams.stream().allMatch(t -> t != null && TEAMS.contains(t)),
        "teams", "점수를 받을 조를 중복 없이 선택해 주세요.");
    check(input.points() != null && input.points().signum() > 0
            && input.points().compareTo(BigDecimal.valueOf(9_007_199_254_740_991L)) <= 0
            && input.points().stripTrailingZeros().scale() <= 0,
        "points", "점수는 1 이상의 정수로 입력해 주세요.");
    boolean announce = Boolean.TRUE.equals(input.announce());
    check(!announce || canAnnounce(s), "announce",
        "응답·추첨 진행 중이나 이전 화면을 볼 때는 빔 공개 없이 지급해 주세요.");
    var items = s.progress.extraPoints;
    var previous = id == null ? null : findAward(s, id);
    long time = System.currentTimeMillis();
    var award = new ShowState.ExtraPoints(id == null ? UUID.randomUUID() : id,
        teams.stream().sorted().toList(), input.points().longValueExact(),
        input.reason() == null ? "" : input.reason().strip(),
        previous == null ? time : previous.createdAt());
    if (previous == null) items.add(award);
    else items.set(items.indexOf(previous), award);
    // Keep integer totals exactly representable on the administrator's browser.
    long maximum = s.config.rankPointsByGame().values().stream().mapToLong(List::getFirst).sum();
    for (long value : extraTotals(s).values())
      check(value <= 9_007_199_254_740_991L - maximum, "points", "합산할 수 있는 점수 범위를 넘었습니다.");
    if (previous == null || !previous.teams().equals(award.teams()) || previous.points() != award.points())
      changed(s, "final");
    s.progress.pointsNotice = announce
        ? new ShowState.PointsNotice(s.revision + 1, award.teams(), award.points(), time + 3000) : null;
    return award.id();
  }

  private static ShowState.ExtraPoints findAward(ShowState s, UUID id) {
    return s.progress.extraPoints.stream().filter(a -> a.id().equals(id))
        .findFirst().orElseThrow(RuleViolation::missing);
  }

  void cancelAward(ShowState s, UUID id) {
    s.progress.extraPoints.remove(findAward(s, id));
    s.progress.pointsNotice = null;
    changed(s, "final");
  }

  public static Map<Integer, Map<Integer, Integer>> roundPoints(ShowState s, List<OfflineRound> list) {
    var history = new LinkedHashMap<Integer, Map<Integer, Integer>>();
    for (var round : list) {
      if (round.skipped() || !s.countsRound(round)) continue;
      var points = new LinkedHashMap<Integer, Integer>();
      if (round.game == 1 && round.scored())
        round.confirmed.teams.forEach((team, row) -> points.put(team, row.successCount() * round.unitPoints));
      if (round.game == 3 && round.scored())
        orderScore(round.confirmed, round.unitPoints, s.config.orderFloor())
            .forEach(row -> points.put(row.teamNo(), row.score()));
      history.put(round.number, points);
    }
    return history;
  }

  // Only public scores reach the projector. The quiz contributes no running totals.
  public Map<String, Object> board(ShowState s) {
    var out = new LinkedHashMap<String, Object>();
    if (s.scene.ordinal() < Scene.VOTE_1.ordinal() || s.scene.ordinal() >= Scene.FINAL.ordinal()
        || s.progress.reviewing != null) return out;
    boolean competition = "경쟁".equals(s.progress.votes.get("VOTE_1"));
    boolean cumulative = s.scene.hasCumulativeTable() && "CUMULATIVE".equals(s.progress.phase);
    var games = new LinkedHashMap<Integer, Map<Integer, Integer>>();
    if (competition && !s.progress.published.containsKey("1")
        && !s.progress.practice.isEmpty() && s.scene.ordinal() <= Scene.PLATFORM.ordinal()) {
      out.put("source", "연습");
      out.put("order", s.progress.practice.stream().map(ShowState.PracticeTeam::teamNo).toList());
    }
    for (int game : List.of(1, 2, 3)) {
      String key = String.valueOf(game);
      if (s.scene.ordinal() < Scene.valueOf("RESULT_" + game).ordinal()
          || !s.progress.published.containsKey(key) || s.progress.dirty.contains(key)
          || s.progress.pendingResults.contains(key)
          || (s.scene.result() && s.scene.game() == game && !cumulative
              && !"PUBLISHED".equals(s.progress.phase))) continue;
      var rows = s.progress.published.get(key);
      if (competition) {
        out.put("source", "게임 " + game);
        out.put("order", rows.stream().map(Ranking.Row::teamNo).toList());
      }
      games.put(game, pointsByTeam(rows));
    }
    // The host reveals the running totals separately. The final total waits for the awards.
    boolean showStrip = !s.scene.result() && s.scene != Scene.QUIZ && s.scene.ordinal() < Scene.RESULT_3.ordinal();
    if (cumulative || showStrip && !games.isEmpty()) {
      out.put("games", games);
      if (cumulative || !s.progress.extraPoints.isEmpty()) out.put("extraPoints", extraTotals(s));
    }
    if (s.activeRoundNo != null && s.progress.activeBonusId == null
        && (s.scene == Scene.PLATFORM || s.scene == Scene.SILENT_ORDER))
      out.put("rounds", roundPoints(s, rounds.all(s.scene.game())));
    return out;
  }

  public boolean available(ShowState s, String scope) {
    Scene first =
        switch (scope) {
          case "1" -> Scene.RESULT_1;
          case "2" -> Scene.RESULT_2;
          case "3" -> Scene.RESULT_3;
          case "final" -> Scene.FINAL;
          default -> throw RuleViolation.missing();
        };
    if (s.scene.ordinal() < first.ordinal() && !s.progress.published.containsKey(scope))
      return false;
    return switch (scope) {
      case "1" -> rounds.all(1).stream().anyMatch(r -> r.scored() && s.countsRound(r));
      case "2" -> s.progress.quizMethod != null && quizFinished(s);
      case "3" -> rounds.all(3).stream().anyMatch(r -> r.scored() && s.countsRound(r));
      default ->
          s.progress.published.keySet().containsAll(List.of("1", "2", "3"))
              && s.progress.dirty.stream().noneMatch(k -> !k.equals("final"));
    };
  }

  // Use the same set of graded attempts for points, accuracy and individual tie-breaks.
  List<PromptRun> scoredQuiz(ShowState s) {
    var items = s.config.quizItems();
    int end = s.progress.gameEnds.getOrDefault(2, items.size());
    var keys = new HashSet<String>();
    items.stream().limit(end).forEach(item -> keys.add(item.key()));
    return prompts.quiz().stream().filter(run -> !run.open() && keys.contains(run.key())).toList();
  }

  boolean quizFinished(ShowState s) {
    if (s.progress.quizTotals.isEmpty()) return false;
    var quiz = scoredQuiz(s);
    Integer last = s.progress.gameEnds.get(2);
    if (last != null) {
      // Restarting the last counted question invalidates the old finish until it is graded again.
      String key = s.config.quizItems().get(last - 1).key();
      return quiz.stream().anyMatch(run -> key.equals(run.key()) && "REVEALED".equals(run.status()));
    }
    return quiz.size() == s.config.quizItems().size()
        && quiz.stream().allMatch(run -> "REVEALED".equals(run.status()));
  }

  private void quizCount(ShowState s, Map<String,Object> data, int count) {
    if (count < s.config.quizItems().size()) data.put("questionCount", count);
  }

  // The display gets only the frozen quiz names, teams and points.
  public record QuizPlayer(String name, int teamNo, int total) {}

  private List<QuizPlayer> players(ShowState s) {
    return s.members(2).stream().map(m ->
        new QuizPlayer(m.name(), m.teamNo(), s.progress.quizTotals.getOrDefault(m.id(), 0))).toList();
  }

  void showIndividuals(ShowState s) {
    // Resolve equal scores by correct answers, then earliest correct submission.
    // The stable sort retains the frozen roster order for non-responders.
    var correct = new HashMap<Long, Integer>();
    var first = new LinkedHashMap<Long, Integer>();
    var questions = scoredQuiz(s);
    for (var run : questions) {
      for (var answer : prompts.answers(run.id())) {
        if (!answer.optionId().equals(run.correctId())) continue;
        correct.merge(answer.participantId(), 1, Integer::sum);
        first.putIfAbsent(answer.participantId(), first.size());
      }
    }
    var ranked = s.members(2).stream()
        .sorted(Comparator.<Participant.Member>comparingInt(m -> s.progress.quizTotals.get(m.id()))
            .thenComparingInt(m -> correct.getOrDefault(m.id(), 0)).reversed()
            .thenComparingInt(m -> first.getOrDefault(m.id(), Integer.MAX_VALUE)))
        .map(m -> new QuizPlayer(m.name(), m.teamNo(), s.progress.quizTotals.get(m.id())))
        .toList();
    s.show("INDIVIDUAL", Map.of("players", ranked));
    quizCount(s, s.display, questions.size());
  }

  public void invalidate(ShowState s, int game) {
    for (String scope : List.of(String.valueOf(game), "final")) {
      s.progress.published.remove(scope);
      s.progress.pendingResults.remove(scope);
      s.progress.dirty.remove(scope);
      s.progress.tieOrders.keySet().removeIf(k -> k.startsWith(scope + ":"));
    }
    forgetResultScreens(s, game);
  }

  void forgetResultScreens(ShowState s, int game) {
    s.progress.completedScenes.removeIf(previous -> previous.scene() == Scene.END
        || previous.scene() == Scene.FINAL
        || previous.scene().result() && previous.scene().game() == game);
  }

  public void changed(ShowState s, String scope) {
    s.progress.tieOrders.keySet().removeIf(k -> k.startsWith(scope + ":"));
    markDirty(s, scope);
  }

  private void markDirty(ShowState s, String scope) {
    if (s.progress.published.containsKey(scope)) s.progress.dirty.add(scope);
    if (!scope.equals("final") && s.progress.published.containsKey("final"))
      s.progress.dirty.add("final");
  }

  public void setTies(ShowState s, String scope, List<List<Integer>> groups) {
    requireEditable(s, scope);
    var ties = result(s, scope).fallbackGroups();
    check(!ties.isEmpty() && groups != null && groups.size() == ties.size(),
        "orderedGroups", "모든 판정 기준이 같은 조만 순서대로 입력해 주세요.");
    for (var tie : ties) {
      var order =
          groups.stream()
              .filter(
                  g ->
                      g != null
                          && g.size() == tie.teams().size()
                          && new HashSet<>(g).equals(new HashSet<>(tie.teams())))
              .findFirst()
              .orElseThrow(() -> RuleViolation.invalid("orderedGroups", "동점 조와 입력 순서가 맞지 않아요."));
      s.progress.tieOrders.put(tie.key(), List.copyOf(order));
    }
    markDirty(s, scope);
  }

  public void publish(ShowState s, String scope) {
    if ("2".equals(scope) && s.scene == Scene.RESULT_2 && "READY".equals(s.progress.phase))
      throw RuleViolation.invalid("scope", "개인 순위를 먼저 공개해 주세요.");
    if ("2".equals(scope) && "INDIVIDUAL".equals(s.progress.phase)) s.rememberScene(board(s));
    // Replay an unchanged ranking as saved, including a locked quiz.
    if (s.scene.result() && scope.equals(currentScope(s))
        && s.progress.published.containsKey(scope) && !s.progress.dirty.contains(scope)
        && s.progress.pendingResults.remove(scope)) {
      restorePublished(s);
      return;
    }
    requireEditable(s, scope);
    var result = result(s, scope);
    var previous = s.progress.published.put(scope, result.rows());
    if ("2".equals(scope) && s.quizLockedAt == null && !rounds.all(3).isEmpty())
      s.quizLockedAt = System.currentTimeMillis();
    s.progress.dirty.remove(scope);
    s.progress.pendingResults.remove(scope);
    if (!scope.equals("final") && !Objects.equals(previous, result.rows())) changed(s, "final");
    if (s.scene.result() && scope.equals(currentScope(s))
        || scope.equals("final") && s.scene == Scene.END) {
      restorePublished(s);
    }
  }

  public void restorePublished(ShowState s) {
    String scope = currentScope(s);
    if (!s.progress.published.containsKey(scope) || s.progress.dirty.contains(scope)
        || s.progress.pendingResults.contains(scope)) return;
    var data = new LinkedHashMap<String, Object>();
    data.put("scope", scope);
    data.put("rows", s.progress.published.get(scope));
    data.put("decisions", result(s, scope).decisions());
    if (scope.equals("final")) {
      data.put("games", s.progress.published);
      data.put("extraPoints", extraTotals(s));
    }
    if ("2".equals(scope)) {
      data.put("players", players(s));
      quizCount(s, data, scoredQuiz(s).size());
      data.put("method", s.progress.quizMethod);
    }
    String first = s.progress.votes.get("VOTE_1");
    if (first != null) {
      data.put("vote", first);
      data.put("rule", "평등".equals(first) ? s.config.equalityText() : s.config.competitionText());
    }
    if (scope.equals("final")
        && s.scene.ordinal() >= Scene.valueOf(s.config.aggregationReveal()).ordinal()) {
      data.put("method", s.progress.quizMethod);
    }
    s.show("PUBLISHED", data);
  }

  private void requireEditable(ShowState s, String scope) {
    if (!available(s, scope)) throw RuleViolation.phase();
    if (scope.equals("2") && s.quizLockedAt != null && s.progress.published.containsKey("2"))
      throw RuleViolation.locked();
    if (scope.equals("final")
        && (!s.progress.published.keySet().containsAll(List.of("1", "2", "3"))
            || s.progress.dirty.stream().anyMatch(k -> !k.equals("final"))))
      throw RuleViolation.invalid("scope", "세 게임의 정정 결과를 먼저 공개해 주세요.");
  }

  public static String currentScope(ShowState s) {
    return s.scene == Scene.FINAL || s.scene == Scene.END
        ? "final"
        : String.valueOf(s.scene.game());
  }
}
