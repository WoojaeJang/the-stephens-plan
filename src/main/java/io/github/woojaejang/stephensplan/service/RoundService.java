package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.OfflineRound.*;
import io.github.woojaejang.stephensplan.dto.request.RoundRequests.*;
import io.github.woojaejang.stephensplan.game.*;
import io.github.woojaejang.stephensplan.repository.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class RoundService {
  private final RoundStore rounds;
  private final JsonData json;
  private final ParticipantStore people;
  private final ScoreService scores;
  private final ShowCommands commands;

  public RoundService(
      RoundStore rounds,
      JsonData json,
      ParticipantStore people,
      ScoreService scores,
      ShowCommands commands) {
    this.rounds = rounds;
    this.json = json;
    this.people = people;
    this.scores = scores;
    this.commands = commands;
  }

  public void startGame(ShowState s, int game) {
    int count = game == 1 ? s.config.platformUnits().size() : s.config.orderRounds().size();
    for (int n = 1; n <= count; n++) {
      if (game == 1) createPlatform(n, s.config.platformUnits().get(n - 1), s.cap(1));
      else createOrder(s, n);
    }
    select(s, s.progress.roundNumbers.getOrDefault(game, 1));
  }

  private OfflineRound newRound(int game, int number, int unit, String status) {
    var r = new OfflineRound();
    r.game = game;
    r.number = number;
    r.unitPoints = unit;
    r.status = status;
    r.draft = new Data();
    return r;
  }

  private void createOrder(ShowState s, int n) {
    var spec = s.config.orderRounds().get(n - 1);
    var round = newRound(3, n, spec.unitPoints(), "SETUP");
    round.draft.topic = spec.topic();
    round.draft.direction = spec.direction();
    rounds.save(round);
  }

  private void createPlatform(int n, int unit, int cap) {
    var r = newRound(1, n, unit, "DRAFT");
    for (int t : TEAMS) r.draft.teams.put(t, new TeamCount(t, cap, AttemptSource.AUTO, null));
    rounds.save(r);
  }

  public void select(ShowState s, int n) {
    var r = rounds.get(s.scene.game(), n);
    s.activeRoundNo = n;
    s.progress.roundNumbers.put(r.game, n);
    if (r.skipped() || r.status.equals("DRAFT") || r.status.equals("SETUP")) {
      s.show(r.status, Map.of("number", n, "rounds", rounds.all(r.game).size()));
      if (r.draft.lineup.containsKey(1)) s.display.put("teamSize", r.draft.lineup.get(1).size());
    } else project(s, r, r.confirmed != null ? r.confirmed : r.draft);
  }

  // After a manual jump, finish any earlier open rounds before declaring the game over.
  static Integer nextRound(List<OfflineRound> list, int number) {
    Integer earlier = null;
    for (var r : list) {
      if (r.skipped() || r.scored() || r.number == number) continue;
      if (r.number > number) return r.number;
      if (earlier == null) earlier = r.number;
    }
    return earlier;
  }

  private void skip(OfflineRound r) {
    if (r.scored() || r.skipped()) throw RuleViolation.phase();
    r.status = "SKIPPED";
    r.draft = new Data();
    r.confirmed = null;
    rounds.save(r);
  }

  boolean skipCurrent(ShowState s) {
    int game = s.scene.game();
    skip(rounds.get(game, s.activeRoundNo));
    if (game == 1) refreshAttempts(s);
    Integer next = nextRound(rounds.all(game), s.activeRoundNo);
    // Never keep a running timer or a discarded answer sheet in the display history.
    select(s, next != null ? next : s.activeRoundNo);
    return next != null;
  }

  void skipUnfinished(ShowState s) {
    int game = s.scene.game();
    var list = rounds.all(game);
    int last = list.stream().filter(r -> r.scored() && r.number <= s.activeRoundNo)
        .mapToInt(r -> r.number).max().orElseThrow(RuleViolation::phase);
    // A jump back can leave confirmed scores beyond the cutoff. Preserve those records.
    boolean changed = list.stream().anyMatch(r -> r.scored() && s.countsRound(r) != (r.number <= last));
    s.progress.gameEnds.put(game, last);
    for (var r : list) if (!r.scored() && !r.skipped()) skip(r);
    if (changed) {
      scores.changed(s, String.valueOf(game));
      scores.forgetResultScreens(s, game);
    }
    select(s, s.activeRoundNo);
  }

  public void restart(ShowState s, int n) {
    var r = rounds.get(s.scene.game(), n);
    if (r.game == 1) {
      createPlatform(n, r.unitPoints, s.cap(1));
      refreshAttempts(s);
    } else createOrder(s, n);
    scores.changed(s, String.valueOf(r.game));
    select(s, n);
  }

  private boolean live(ShowState s, OfflineRound r) {
    return (s.scene == Scene.PLATFORM && r.game == 1
            || s.scene == Scene.SILENT_ORDER && r.game == 3)
        && Objects.equals(s.activeRoundNo, r.number);
  }

  private void project(ShowState s, OfflineRound r, Data data) {
    if (!live(s, r)) return;
    var out = new LinkedHashMap<String, Object>();
    out.put("number", r.number);
    out.put("rounds", rounds.all(r.game).size());
    if (r.game == 1) {
      out.put("teams", data.teams.values());
      if (data.endsAt != null) out.put("endsAt", data.endsAt);
    } else {
      out.put("teamSize", data.lineup.get(1).size());
      out.put("topic", data.topic);
      out.put("direction", data.direction);
      if (r.status.equals("ALIGNING")) out.put("turn", data.turn);
      if (r.status.equals("CHANCE")) {
        out.put("used", data.chanceUsed);
        out.put("chances", s.progress.chances);
        out.put("authoritySeconds", s.config.authoritySeconds());
        out.put("communicationSeconds", s.config.communicationSeconds());
      }
      if (r.status.equals("MARKING") || r.status.equals("FINAL")) {
        out.put("entries", data.entries);
        var rows = ScoreService.orderScore(data, r.unitPoints, s.config.orderFloor());
        if (r.status.equals("FINAL")) out.put("scores", rows);
        else
          out.put(
              "scores",
              rows.stream()
                  .map(
                      row ->
                          Map.of(
                              "teamNo",
                              row.teamNo(),
                              "correct",
                              row.correct(),
                              "total",
                              row.total(),
                              "marked",
                              row.marked()))
                  .toList());
      }
    }
    s.show(r.status, out);
  }

  void platformTimer(ShowState s, boolean start) {
    var r = rounds.get(1, s.activeRoundNo);
    if (!live(s, r) || !(start ? "ATTEMPTS_SHOWN" : "ROUND_RUNNING").equals(r.status))
      throw RuleViolation.phase();
    r.status = start ? "ROUND_RUNNING" : "ROUND_ENDED";
    r.confirmed.endsAt = System.currentTimeMillis() + (start ? 60_000 : 0);
    rounds.save(r);
    project(s, r, r.confirmed);
  }

  public long editPlatform(long rev, int n, PlatformEdit edit) {
    return commands.change(
        rev,
        s -> {
          var r = rounds.get(1, n);
          if (r.skipped()) throw RuleViolation.phase();
          var op = edit.operation();
          check(
              op != null
                  && edit.teams() != null
                  && edit.teams().size() == 4
                  && edit.teams().stream().allMatch(Objects::nonNull)
                  && edit.teams().stream()
                      .map(TeamCount::teamNo)
                      .collect(Collectors.toSet())
                      .equals(Set.copyOf(TEAMS)),
              "teams",
              "네 조의 입력이 모두 필요해요.");
          boolean done = r.status.equals("RESULTS_SHOWN"),
              attemptsShown = r.status.equals("ATTEMPTS_SHOWN");
          if (done && op != PlatformOperation.CORRECT && op != PlatformOperation.SAVE_DRAFT)
            throw RuleViolation.phase();
          if (!done
              && !live(s, r)
              && !(op == PlatformOperation.SAVE_DRAFT
                  && s.scene == Scene.PLATFORM
                  && r.status.equals("DRAFT"))) throw RuleViolation.phase();
          boolean ended = "ROUND_ENDED".equals(r.status);
          if ("ROUND_RUNNING".equals(r.status)
              || op == PlatformOperation.CORRECT && !done
              || op == PlatformOperation.CONFIRM_ATTEMPTS && !(attemptsShown || "DRAFT".equals(r.status))
              || op == PlatformOperation.CONFIRM_RESULTS && !ended)
            throw RuleViolation.phase();
          int cap = s.cap(1);
          for (var row : edit.teams()) {
            var previous = r.draft.teams.get(row.teamNo());
            var source =
                row.attemptSource() == null ? previous.attemptSource() : row.attemptSource();
            Integer attempts =
                row.attemptCount() == null ? previous.attemptCount() : row.attemptCount();
            if (ended) {
              var fixed = r.confirmed.teams.get(row.teamNo());
              attempts = fixed.attemptCount();
              source = fixed.attemptSource();
            }
            check(
                attempts != null && attempts >= 0 && attempts <= cap,
                "attemptCount",
                "도전 인원은 0~" + cap + "명입니다.");
            Integer success = row.successCount();
            if (op == PlatformOperation.CONFIRM_ATTEMPTS) {
              // Keep a correction for an unchanged team when another team's count is revised.
              if (!attemptsShown || success == null
                  || !attempts.equals(r.confirmed.teams.get(row.teamNo()).attemptCount())) {
                success = attempts;
              }
            }
            if (op == PlatformOperation.CONFIRM_RESULTS
                || op == PlatformOperation.CORRECT
                || success != null) PlatformGame.points(cap, attempts, success, r.unitPoints);
            r.draft.teams.put(row.teamNo(), new TeamCount(row.teamNo(), attempts, source, success));
          }
          if (op != PlatformOperation.SAVE_DRAFT) {
            r.status =
                op == PlatformOperation.CONFIRM_ATTEMPTS ? "ATTEMPTS_SHOWN" : "RESULTS_SHOWN";
            r.confirmed = json.copy(r.draft, Data.class);
            if (op == PlatformOperation.CONFIRM_ATTEMPTS) {
              // Prefilled success counts belong to the admin draft until explicit publication.
              r.confirmed.teams.replaceAll(
                  (team, row) -> new TeamCount(team, row.attemptCount(), row.attemptSource(), null));
            }
          }
          rounds.save(r);
          if (op != PlatformOperation.SAVE_DRAFT) {
            project(s, r, r.confirmed);
            if (r.status.equals("RESULTS_SHOWN")) {
              if (op == PlatformOperation.CONFIRM_RESULTS && !s.countsRound(r))
                s.progress.gameEnds.put(1, r.number);
              refreshAttempts(s);
              scores.changed(s, "1");
            }
          }
        });
  }

  private void refreshAttempts(ShowState s) {
    Data previous = null;
    int cap = s.cap(1);
    for (var r : rounds.all(1)) {
      if (r.scored()) previous = r.confirmed;
      if (!"DRAFT".equals(r.status)) continue;
      boolean changed = false;
      for (int team : TEAMS) {
        var row = r.draft.teams.get(team);
        int count = previous == null ? cap : previous.teams.get(team).successCount();
        if (row.attemptSource() == AttemptSource.AUTO && !Objects.equals(row.attemptCount(), count)) {
          r.draft.teams.put(team, new TeamCount(team, count, AttemptSource.AUTO, null));
          changed = true;
        }
      }
      if (changed) rounds.save(r);
    }
  }

  public long addPlatform(long rev, int unit) {
    return commands.change(
        rev,
        s -> {
          if (s.scene != Scene.PLATFORM || s.activeRoundNo == null) throw RuleViolation.phase();
          check(unit > 0 && unit <= 10000, "unitPoints", "추가 라운드의 배점은 1~10000점입니다.");
          var last = rounds.all(1).getLast();
          createPlatform(last.number + 1, unit, s.cap(1));
          refreshAttempts(s);
          s.display.put("rounds", last.number + 1);
        });
  }

  public long deletePlatform(long rev, int n) {
    return commands.change(
        rev,
        s -> {
          var all = rounds.all(1);
          if (s.scene != Scene.PLATFORM
              || s.activeRoundNo == null
              || n <= s.activeRoundNo
              || all.getLast().number != n
              || !all.getLast().status.equals("DRAFT")) throw RuleViolation.phase();
          rounds.delete(1, n);
          s.display.put("rounds", n - 1);
        });
  }

  static void showChoices(ShowState s) {
    s.show("TEAM_CHOICE", Map.of(
        "authoritySeconds", s.config.authoritySeconds(),
        "communicationSeconds", s.config.communicationSeconds(),
        "limit", s.config.chanceLimit(), "chances", s.progress.chances));
  }

  public long chooseChances(long rev, Map<Integer, ChanceType> choices) {
    return commands.change(
        rev,
        s -> {
          if (s.scene != Scene.CHOICE_4 && (s.scene != Scene.SILENT_ORDER
              || !Set.of("SETUP", "RULES").contains(s.progress.phase)
              || s.activeRoundNo != null)) throw RuleViolation.phase();
          check(
              choices != null
                  && choices.keySet().equals(Set.copyOf(TEAMS))
                  && !choices.containsValue(null),
              "choices",
              "네 조가 고른 찬스를 입력해 주세요.");
          s.progress.chances = new LinkedHashMap<>(choices);
          if (s.scene == Scene.CHOICE_4) showChoices(s);
        });
  }

  public long setLineup(long rev, int n, Lineup input) {
    return commands.change(
        rev,
        s -> {
          var r = rounds.get(3, n);
          if (!live(s, r) || !Set.of("SETUP", "ALIGNING", "CHANCE").contains(r.status))
            throw RuleViolation.phase();
          check(
              input.topic() != null
                  && input.direction() != null
                  && input.members() != null
                  && input.members().keySet().equals(Set.copyOf(TEAMS)),
              "members",
              "네 조의 출전자와 주제·방향을 선택해 주세요.");
          if (!r.status.equals("SETUP"))
            check(
                input.topic() == r.draft.topic && input.direction() == r.draft.direction,
                "topic",
                "정렬을 시작한 뒤에는 출전 인원과 명단만 바꿀 수 있어요.");
          r.draft.topic = input.topic();
          r.draft.direction = input.direction();
          r.draft.lineup = new LinkedHashMap<>(input.members());
          makeEntries(s, r);
          if (r.status.equals("ALIGNING"))
            r.draft.turn = Math.min(r.draft.turn, r.draft.lineup.get(1).size());
          rounds.save(r);
          // Only the headcount is public until the host reveals the answer sheet.
          s.display.put("teamSize", r.draft.lineup.get(1).size());
          if (r.status.equals("ALIGNING")) s.display.put("turn", r.draft.turn);
        });
  }

  private long value(ShowState s, Participant p, Topic topic) {
    Long key =
        switch (topic) {
          case AGE ->
              p.birthDate() == null ? null : (long) LocalDate.parse(p.birthDate()).getYear();
          case BIRTH_MONTH ->
              p.birthDate() == null ? null : (long) LocalDate.parse(p.birthDate()).getMonthValue();
          case PHONE_LAST ->
              p.phone() == null ? null : (long) (p.phone().charAt(p.phone().length() - 1) - '0');
          case FIRST_LOGIN -> p.firstLoginAt();
          case QUIZ_SCORE ->
              s.progress.quizTotals.containsKey(p.id())
                  ? s.progress.quizTotals.get(p.id()).longValue()
                  : null;
        };
    if (key == null)
      throw RuleViolation.invalid("members", p.name() + " 참가자의 기준값이 비어 있어요. 명단·출전자·주제를 확인해 주세요.");
    return key;
  }

  private void makeEntries(ShowState s, OfflineRound r) {
    if (r.draft.topic == Topic.QUIZ_SCORE && s.quizLockedAt == null)
      throw RuleViolation.invalid("topic", "퀴즈 순위 공개 후 사용할 수 있어요. 다른 주제를 선택해 주세요.");
    var first = r.draft.lineup.get(1);
    int size = first == null ? 0 : first.size();
    int cap = s.cap(3);
    check(size >= 1 && size <= cap, "members", "조별 출전 인원은 1명부터 " + cap + "명까지 선택해 주세요.");
    var roster = people.all().stream().collect(Collectors.toMap(Participant::id, p -> p));
    for (int team : TEAMS) {
      var ids = r.draft.lineup.get(team);
      var eligible =
          s.members(3).stream()
              .filter(m -> m.teamNo() == team)
              .map(Participant.Member::id)
              .toList();
      check(ids != null && ids.size() == size, "members", team + "조도 " + size + "명을 선택해 주세요.");
      check(
          new HashSet<>(ids).size() == size && eligible.containsAll(ids),
          "members",
          team + "조의 출전자 중복과 소속을 확인해 주세요.");
      Comparator<Entry> order = Comparator.comparingLong(Entry::value);
      if (r.draft.direction == Direction.DESC) order = order.reversed();
      var sorted =
          ids.stream()
              .map(roster::get)
              .map(p -> new Entry(p.id(), p.name(), value(s, p, r.draft.topic), null, null))
              .sorted(order.thenComparingLong(Entry::id))
              .toList();
      var ranges = SilentOrderGame.positionRanges(sorted.stream().map(Entry::value).toList());
      List<Entry> entries = new ArrayList<>();
      for (int i = 0; i < sorted.size(); i++) {
        var e = sorted.get(i);
        entries.add(new Entry(e.id(), e.name(), e.value(), ranges.get(i), null));
      }
      r.draft.entries.put(team, entries);
    }
  }

  public void startOrderRound(ShowState s) {
    var r = rounds.get(3, s.activeRoundNo);
    check(r.draft.lineup.size() == 4, "members", "네 조의 출전자를 먼저 저장해 주세요.");
    makeEntries(s, r);
    r.status = "ALIGNING";
    r.draft.turn = 1;
    rounds.save(r);
    project(s, r, r.draft);
  }

  void nextEntrant(ShowState s) {
    var r = rounds.get(3, s.activeRoundNo);
    if (!"ALIGNING".equals(r.status) || r.draft.turn >= r.draft.lineup.get(1).size())
      throw RuleViolation.phase();
    r.draft.turn++;
    rounds.save(r);
    project(s, r, r.draft);
  }

  public void stage(ShowState s, String phase) {
    var r = rounds.get(3, s.activeRoundNo);
    r.status = phase;
    rounds.save(r);
    project(s, r, r.draft);
  }

  public long setChanceUsed(long rev, int n, int team, boolean used) {
    return commands.change(
        rev,
        s -> {
          var r = rounds.get(3, n);
          if (!live(s, r) || !r.status.equals("CHANCE")) throw RuleViolation.phase();
          check(TEAMS.contains(team), "teamNo", "조를 확인해 주세요.");
          if (used) {
            long others =
                rounds.all(3).stream()
                    .filter(x -> !x.skipped() && x.number != n && x.draft.chanceUsed.contains(team))
                    .count();
            check(others < s.config.chanceLimit(), "used", "이 조의 찬스를 모두 사용했어요.");
            r.draft.chanceUsed.add(team);
          } else r.draft.chanceUsed.remove(team);
          rounds.save(r);
          project(s, r, r.draft);
        });
  }

  public long mark(long rev, int n, Mark body) {
    return editOrder(
        rev,
        n,
        true,
        r -> {
          check(
              TEAMS.contains(body.teamNo()) && (body.all() ^ (body.participantId() != null)),
              "participantId",
              "한 명 또는 한 조를 선택해 주세요.");
          var entries = r.draft.entries.get(body.teamNo());
          check(
              body.all()
                  || entries.stream().anyMatch(e -> Objects.equals(e.id(), body.participantId())),
              "participantId",
              "이 조의 출전자를 선택해 주세요.");
          r.draft.entries.put(
              body.teamNo(),
              entries.stream()
                  .map(
                      e ->
                          body.all() || Objects.equals(e.id(), body.participantId())
                              ? e.marked(body.mark())
                              : e)
                  .toList());
        });
  }

  public long penalty(
      long rev,
      int n,
      UUID id,
      io.github.woojaejang.stephensplan.dto.request.RoundRequests.Penalty p) {
    return editOrder(
        rev,
        n,
        false,
        r -> {
          if (p == null) {
            if (r.draft.penalties.remove(id) == null) throw RuleViolation.missing();
            return;
          }
          check(
              TEAMS.contains(p.teamNo())
                  && p.reason() != null
                  && !p.reason().isBlank()
                  && p.points() > 0
                  && p.points() <= 10000,
              "penalty",
              "조·감점 사유·감점 점수를 확인해 주세요.");
          r.draft.penalties.put(
              id, new OfflineRound.Penalty(p.teamNo(), p.reason().trim(), p.points()));
        });
  }

  private long editOrder(long rev, int n, boolean marking, Consumer<OfflineRound> edit) {
    return commands.change(
        rev,
        s -> {
          var r = rounds.get(3, n);
          if (!r.status.equals("FINAL")
              && (!live(s, r)
                  || r.skipped()
                  || r.status.equals("SETUP")
                  || marking && !r.status.equals("MARKING"))) throw RuleViolation.phase();
          edit.accept(r);
          rounds.save(r);
          if (r.status.equals("MARKING")) project(s, r, r.draft);
        });
  }

  public long confirmOrder(long rev, int n) {
    return commands.change(
        rev,
        s -> {
          var r = rounds.get(3, n);
          if (!r.status.equals("FINAL") && !(live(s, r) && r.status.equals("MARKING")))
            throw RuleViolation.phase();
          check(
              r.draft.entries.size() == 4
                  && r.draft.entries.values().stream()
                      .flatMap(List::stream)
                      .noneMatch(e -> e.mark() == null),
              "marks",
              "미채점 인원이 남아 있어요.");
          if (!r.scored() && !s.countsRound(r)) s.progress.gameEnds.put(3, r.number);
          r.confirmed = json.copy(r.draft, Data.class);
          r.status = "FINAL";
          rounds.save(r);
          project(s, r, r.confirmed);
          scores.changed(s, "3");
        });
  }
}
