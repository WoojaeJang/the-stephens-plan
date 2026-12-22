package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.Participant.Member;
import io.github.woojaejang.stephensplan.game.ChallengeGame;
import io.github.woojaejang.stephensplan.game.MobileGame;
import io.github.woojaejang.stephensplan.game.RpsGame;
import io.github.woojaejang.stephensplan.domain.ShowState.CollapseTest;
import io.github.woojaejang.stephensplan.domain.ShowState.Draw;
import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.Award;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.DrawStart;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.DrawResult;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.FinishChallenge;
import io.github.woojaejang.stephensplan.repository.*;
import java.net.URI;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ShowService {
  private enum Move { RESUME, RESTART_ITEM, RESET_STEP }

  private final ShowCommands commands;
  private final PromptService prompts;
  private final RoundService rounds;
  private final RoundStore records;
  private final ParticipantStore people;
  private final ScoreService scores;
  private final ParticipantService sessions;
  private volatile MobileGame mobileGame;
  static final RpsGame.Rules STAGE_RULES = new RpsGame.Rules(false, true);

  private static TestGame drawGame(Draw d) {
    if (d instanceof CollapseTest test) return test.testGame;
    return d != null && d.series != null ? d.series.kind : null;
  }

  public ShowService(
      ShowCommands commands,
      PromptService prompts,
      RoundService rounds,
      RoundStore records,
      ParticipantStore people,
      ScoreService scores,
      ParticipantService sessions) {
    this.commands = commands;
    this.prompts = prompts;
    this.rounds = rounds;
    this.records = records;
    this.people = people;
    this.scores = scores;
    this.sessions = sessions;
  }

  public List<Action> allowed(ShowState s, boolean hasVote) {
    if (s.progress.activeBonusId != null || s.progress.reviewing != null) return List.of();
    String phase = s.progress.phase;
    if (s.scene == Scene.END) return List.of();
    if (s.scene == Scene.LOBBY || s.scene == Scene.ATTENDANCE) return List.of(Action.NEXT);
    if (s.scene == Scene.CHOICE_4)
      return s.progress.chances.size() == TEAMS.size() ? List.of(Action.NEXT) : List.of();
    if (s.scene.result()) {
      if (s.scene == Scene.RESULT_2 && phase.equals("READY") && scores.quizFinished(s))
        return List.of(Action.SHOW_INDIVIDUAL);
      String scope = ScoreService.currentScope(s);
      boolean published = "PUBLISHED".equals(phase)
          || s.scene.hasCumulativeTable() && "CUMULATIVE".equals(phase);
      return published && s.progress.published.containsKey(scope) && !s.progress.dirty.contains(scope)
              && !s.progress.pendingResults.contains(scope)
          ? List.of(Action.NEXT)
          : List.of();
    }
    if (s.scene.draw())
      return currentDraw(s).finished() && s.scene.drawSlot() % 2 == 0
          ? List.of(Action.NEXT) : List.of();
    if (phase.equals("SETUP") && s.activeRoundNo == null)
      return List.of(Action.SHOW_RULES);
    if (phase.equals("RULES"))
      return s.scene != Scene.SILENT_ORDER || s.progress.chances.size() == 4
          ? List.of(Action.START_GAME)
          : List.of();
    if (s.scene.prompt()) {
      if (s.scene == Scene.QUIZ && s.quizLockedAt != null) {
        int last = s.progress.gameEnds.getOrDefault(2, s.config.quizItems().size());
        if (!phase.equals("REVEALED")) return List.of();
        if (s.progress.quizNumber < last) return List.of(Action.OPEN_PROMPT);
        return s.progress.quizNumber == last ? List.of(Action.END_GAME) : List.of();
      }
      return switch (phase) {
        case "READY" -> List.of(s.scene.vote() ? Action.CONFIRM_VOTERS : Action.OPEN_PROMPT);
        case "VOTERS_CONFIRMED" -> List.of(Action.RECHECK_VOTERS, Action.OPEN_PROMPT);
        case "OPEN" -> s.scene == Scene.QUIZ ? List.of(Action.CLOSE_PROMPT, Action.END_GAME)
            : s.scene.vote() && !hasVote ? List.of() : List.of(Action.CLOSE_PROMPT);
        case "CLOSED" -> s.scene == Scene.QUIZ ? List.of(Action.REVEAL, Action.END_GAME) : List.of(Action.REVEAL);
        case "TIED" -> List.of(Action.REVOTE);
        case "ELECTION" -> s.progress.appointees.keySet().containsAll(TEAMS)
            ? List.of(Action.NEXT) : List.of();
        case "APPOINTED" -> List.of(Action.EDIT_OFFICERS, Action.NEXT);
        case "REVEALED" ->
            s.scene != Scene.QUIZ
                ? List.of(Action.NEXT)
                : s.progress.quizNumber == s.config.quizItems().size()
                    ? List.of(Action.END_GAME)
                    : List.of(Action.OPEN_PROMPT, Action.END_GAME);
        default -> List.of();
      };
    }
    if (s.activeRoundNo == null) return List.of();
    var list = records.all(s.scene.game());
    var current = list.get(s.activeRoundNo - 1);
    var actions = new ArrayList<Action>();
    if (!current.scored() && !current.skipped()
        && list.stream().anyMatch(r -> r.number != current.number && !r.skipped()
            && (!r.scored() || s.countsRound(r))))
      actions.add(Action.SKIP_ROUND);
    if (list.stream().anyMatch(r -> r.scored() && r.number <= current.number))
      actions.add(Action.END_GAME);
    switch (phase) {
      case "ATTEMPTS_SHOWN" -> actions.add(Action.START_TIMER);
      case "ROUND_RUNNING" -> actions.add(Action.STOP_TIMER);
      case "SETUP" -> {
        if (current.draft.lineup.size() == 4) actions.add(Action.START_ROUND);
      }
      case "ALIGNING" -> {
        int turn = current.draft.turn;
        actions.add(turn > 0 && turn < current.draft.lineup.get(1).size()
            ? Action.NEXT_ENTRANT : Action.OPEN_CHANCE);
      }
      case "CHANCE" -> actions.add(Action.REVEAL);
      case "RESULTS_SHOWN", "FINAL", "SKIPPED" -> {
        if (RoundService.nextRound(list, current.number) != null) actions.add(Action.NEXT);
      }
    }
    return actions;
  }

  public long applyFlow(long rev, Action action) {
    return commands.change(
        rev,
        s -> {
          if (action == null || !allowed(s, true).contains(action)) throw RuleViolation.phase();
          switch (action) {
            case CONFIRM_VOTERS -> {
              long count = people.all().stream()
                  .filter(p -> p.attending() && !s.progress.exclusions.contains(p.id()))
                  .count();
              check(count > 0, "participants", "집계 대상이 한 명 이상 필요해요.");
              s.progress.confirmedVotes.add(s.scene.name());
              s.show("VOTERS_CONFIRMED", Map.of());
            }
            case RECHECK_VOTERS -> {
              s.progress.confirmedVotes.remove(s.scene.name());
              s.show("READY", Map.of());
            }
            case OPEN_PROMPT, REVOTE -> prompts.openCurrent(s, action == Action.REVOTE);
            case CLOSE_PROMPT -> prompts.closeCurrent(s);
            case REVEAL -> {
              if (s.scene == Scene.SILENT_ORDER) rounds.stage(s, "MARKING");
              else prompts.revealCurrent(s);
            }
            case START_ROUND -> rounds.startOrderRound(s);
            case NEXT_ENTRANT -> rounds.nextEntrant(s);
            case SKIP_ROUND -> {
              if (!rounds.skipCurrent(s)) enter(s, Scene.valueOf("RESULT_" + s.scene.game()));
            }
            case START_TIMER, STOP_TIMER -> rounds.platformTimer(s, action == Action.START_TIMER);
            case EDIT_OFFICERS -> prompts.showElection(s);
            case OPEN_CHANCE -> rounds.stage(s, "CHANCE");
            case SHOW_RULES -> {
              s.rememberScene(scores.board(s));
              s.show("RULES", Map.of(
                  "rounds", s.scene == Scene.PLATFORM ? s.config.platformUnits().size()
                      : s.scene == Scene.QUIZ ? s.config.quizItems().size() : s.config.orderRounds().size(),
                  "firstPoints", s.config.quizFirstPoints(), "step", s.config.quizStep(),
                  "chanceLimit", s.config.chanceLimit(),
                  "rankPoints", s.config.rankPointsByGame().get(String.valueOf(s.scene.game()))));
              if (s.scene == Scene.QUIZ && s.progress.quizMethod != null)
                s.display.put("method", s.progress.quizMethod);
            }
            case SHOW_INDIVIDUAL -> scores.showIndividuals(s);
            case START_GAME -> start(s);
            case END_GAME -> {
              if (s.scene == Scene.QUIZ) prompts.endQuiz(s);
              else rounds.skipUnfinished(s);
              enter(s, Scene.valueOf("RESULT_" + s.scene.game()));
              if (s.scene == Scene.RESULT_2 && !"INDIVIDUAL".equals(s.progress.phase)
                  && scores.quizFinished(s)) {
                s.progress.pendingResults.add("2");
                scores.showIndividuals(s);
              }
            }
            case NEXT -> {
              if (s.scene.hasCumulativeTable() && "PUBLISHED".equals(s.progress.phase)) {
                s.rememberScene(scores.board(s));
                s.show("CUMULATIVE", Map.of());
              } else if (s.scene == Scene.VOTE_2 && "REVEALED".equals(s.progress.phase)) {
                s.rememberScene(scores.board(s));
                prompts.showElection(s);
              } else if (s.scene == Scene.VOTE_2 && "ELECTION".equals(s.progress.phase)) {
                s.rememberScene(scores.board(s));
                prompts.showOfficers(s);
              } else if (s.scene == Scene.PLATFORM || s.scene == Scene.SILENT_ORDER)
                rounds.select(s, RoundService.nextRound(records.all(s.scene.game()), s.activeRoundNo));
              else enter(s, Scene.values()[s.scene.ordinal() + 1]);
            }
          }
        });
  }

  public long navigate(long rev, Scene scene, Integer number, boolean restart) {
    return commands.change(
        rev,
        s -> {
          check(scene != null, "scene", "이동할 단계를 선택해 주세요.");
          boolean offline = scene == Scene.PLATFORM || scene == Scene.SILENT_ORDER;
          check(!restart || offline || scene.prompt(), "scene", "선택·문항·게임 라운드만 재시작할 수 있어요.");
          check(number == null || offline || scene == Scene.QUIZ, "number", "라운드나 문항을 확인해 주세요.");
          Move move = !restart ? Move.RESUME : scene.vote() ? Move.RESET_STEP : Move.RESTART_ITEM;
          enter(s, scene, number, move);
        });
  }

  public long resetStep(long rev, Scene scene) {
    return commands.change(
        rev,
        s -> {
          check(scene != null && scene != Scene.END, "scene", "초기화할 단계를 선택해 주세요.");
          enter(s, scene, null, Move.RESET_STEP);
        });
  }

  public long resetAll(long rev, boolean confirmed) {
    return commands.change(
        rev,
        s -> {
          check(confirmed, "confirmed", "행사 전체 초기화를 확인해 주세요.");
          prompts.leave(s);
          for (Scene scene : Scene.values()) if (scene.prompt()) prompts.clear(scene);
          records.clearGame(1);
          records.clearGame(3);
          sessions.resetAdmissions();
          var fresh = ShowState.Progress.fresh();
          fresh.joinUrl = s.progress.joinUrl;
          fresh.lastDrawId = latestDrawId(s);
          s.progress = fresh;
          s.activePromptId = null;
          s.activeRoundNo = null;
          s.quizLockedAt = null;
          s.scene = Scene.LOBBY;
          s.show("READY", Map.of());
        });
  }

  private void clearStep(ShowState s, Scene scene) {
    var p = s.progress;
    if (scene == Scene.LOBBY || scene == Scene.ATTENDANCE) {
      sessions.resetAdmissions();
      p.completedScenes.removeIf(slide -> slide.scene() == Scene.ATTENDANCE);
    }
    if (scene == Scene.CHOICE_4) p.chances.clear();
    if (scene.prompt()) {
      prompts.clear(scene);
      p.promptExclusions.remove(scene.name());
    }
    if (scene == Scene.PRACTICE) scores.clearPractice(s);
    if (scene == Scene.VOTE_2) p.appointees.clear();
    if (scene.vote()) {
      p.confirmedVotes.remove(scene.name());
      p.votes.remove(scene.name());
      if (scene == Scene.VOTE_3) {
        p.quizMethod = null;
        scores.invalidate(s, 2);
      }
    }
    if (scene == Scene.PLATFORM || scene == Scene.SILENT_ORDER || scene == Scene.QUIZ) {
      int game = scene.game();
      p.members.remove(game);
      p.roundNumbers.remove(game);
      p.gameEnds.remove(game);
      if (game == 2) {
        // Resetting the whole quiz starts a new score sheet. Already judged
        // order rounds retain their saved answer keys and marks.
        s.quizLockedAt = null;
        p.quizNumber = 0;
        p.quizTotals.clear();
      } else {
        records.clearGame(game);
        if (game == 3) {
          p.chances.clear();
          s.quizLockedAt = null;
        }
      }
      scores.invalidate(s, game);
    }
    if (scene.result()) {
      p.pendingResults.add(scene == Scene.FINAL ? "final" : String.valueOf(scene.game()));
      if (scene == Scene.FINAL) p.completedScenes.removeIf(previous -> previous.scene() == Scene.END);
    }
    if (scene.draw()) {
      p.lastDrawId = latestDrawId(s);
      p.draws.removeIf(d -> d.bonusNo == 0 && d.slot == scene.drawSlot());
    }
  }

  private void enter(ShowState s, Scene scene) {
    enter(s, scene, null, Move.RESUME);
  }

  private void enter(ShowState s, Scene scene, Integer number, Move move) {
    if (move == Move.RESTART_ITEM && s.quizLockedAt != null && scene == Scene.QUIZ)
      throw RuleViolation.locked();
    boolean restart = move == Move.RESTART_ITEM;
    prompts.leave(s);
    if (s.scene != scene) {
      if (s.scene == Scene.ATTENDANCE)
        s.display.put("attendance", sessions.attendance(s));
      s.rememberScene(scores.board(s));
    }
    if (move != Move.RESUME)
      s.progress.completedScenes.removeIf(previous -> previous.scene() == scene);
    if (restart && scene.game() != 0) scores.forgetResultScreens(s, scene.game());
    if (s.activeRoundNo != null) s.progress.roundNumbers.put(s.scene.game(), s.activeRoundNo);
    // Clear after saving the outgoing position, including a reset of the current scene.
    if (move == Move.RESET_STEP) clearStep(s, scene);
    s.progress.reviewing = null;
    s.scene = scene;
    s.activePromptId = null;
    s.activeRoundNo = null;
    s.show("READY", Map.of());
    if (scene == Scene.CHOICE_4) {
      RoundService.showChoices(s);
      return;
    }
    if (scene.draw()) {
      var draw = s.currentDraw();
      if (draw == null) addDraw(s, 0);
      else resumeDraw(s, draw);
      return;
    }
    if (scene.result() || scene == Scene.END) {
      scores.restorePublished(s);
      if (scene == Scene.RESULT_2 && "READY".equals(s.progress.phase)
          && !s.progress.pendingResults.contains("2") && scores.quizFinished(s))
        scores.showIndividuals(s);
      if (scene == Scene.END) s.display.put("method", s.progress.quizMethod);
      return;
    }
    if (scene == Scene.QUIZ || scene == Scene.PLATFORM || scene == Scene.SILENT_ORDER) {
      int game = scene.game();
      if (scene == Scene.QUIZ) {
        int q = number == null ? Math.max(1, s.progress.quizNumber) : number;
        check(q > 0 && q <= s.config.quizItems().size(), "number", "문항 번호를 확인해 주세요.");
        s.progress.quizNumber = q;
        if (s.progress.quizTotals.isEmpty()) {
          check(!restart, "scene", "출전자 확인 후 퀴즈를 시작해 주세요.");
          s.show("SETUP", Map.of());
          sessions.refreshCandidates(s);
          return;
        }
      } else {
        var list = records.all(game);
        int limit =
            list.isEmpty()
                ? game == 1 ? s.config.platformUnits().size() : s.config.orderRounds().size()
                : list.size();
        int n = number == null ? s.progress.roundNumbers.getOrDefault(game, 1) : number;
        check(n > 0 && n <= limit, "number", "라운드 번호를 확인해 주세요.");
        s.progress.roundNumbers.put(game, n);
        if (list.isEmpty()) {
          check(!restart, "scene", "출전자 확인 후 게임을 시작해 주세요.");
          s.show("SETUP", Map.of());
          sessions.refreshCandidates(s);
        } else {
          if (game == 3) lockPublishedQuiz(s);
          if (restart) rounds.restart(s, n);
          else rounds.select(s, n);
        }
        return;
      }
    }
    if (scene.prompt()) {
      prompts.resume(s);
      if (restart) prompts.restart(s);
    }
  }

  private void lockPublishedQuiz(ShowState s) {
    if (s.quizLockedAt == null
        && s.progress.published.containsKey("2")
        && !s.progress.dirty.contains("2")) s.quizLockedAt = System.currentTimeMillis();
  }

  private void start(ShowState s) {
    int game = s.scene.game();
    sessions.refreshCandidates(s);
    check(s.cap(game) > 0, "participantIds", "네 조 모두 출전자가 한 명 이상 필요해요.");
    if (game == 2) {
      if (s.quizLockedAt != null) throw RuleViolation.locked();
      s.members(2).forEach(p -> s.progress.quizTotals.put(p.id(), 0));
      s.show("READY", Map.of());
      return;
    }
    if (game == 3) {
      check(!s.progress.dirty.contains("2"), "scope", "퀴즈 정정 결과와 순위를 먼저 공개해 주세요.");
      lockPublishedQuiz(s);
    }
    rounds.startGame(s, game);
  }

  public long setExcluded(long rev, long id, boolean excluded) {
    return commands.change(rev, s -> {
      boolean prompt = (s.scene.vote() || s.scene == Scene.PRACTICE)
          && Set.of("READY", "OPEN", "CLOSED").contains(s.progress.phase);
      if (s.progress.reviewing != null
          || !(s.scene == Scene.LOBBY || s.scene == Scene.ATTENDANCE || prompt || s.preparingGame()))
        throw RuleViolation.phase();
      var p = people.get(id);
      if (s.preparingGame() && p.teamNo() == null) throw RuleViolation.ineligible();
      if (!p.attending() && !s.progress.exclusions.contains(id)
          && (s.activePromptId == null || !prompts.hasAnswer(s.activePromptId, id)))
        throw RuleViolation.ineligible();
      s.setExcluded(id, excluded);
      sessions.refreshCandidates(s);
      prompts.refreshTally(s);
    });
  }

  public long setMembers(long rev, int game, List<Long> ids) {
    return commands.change(rev, s -> {
      if (s.progress.reviewing != null || !s.preparingGame() || s.scene.game() != game)
        throw RuleViolation.phase();
      var available = people.all().stream().filter(p -> p.attending() && p.teamNo() != null)
          .map(Participant::id).toList();
      check(ids != null && new HashSet<>(ids).size() == ids.size() && available.containsAll(ids),
          "participantIds", "중복 여부와 참석 상태, 소속 조를 확인해 주세요.");
      for (long id : available) s.setExcluded(id, !ids.contains(id));
      sessions.refreshCandidates(s);
    });
  }

  public long review(long rev, Integer index) {
    return commands.change(
        rev,
        s -> {
          check(
              index == null || index >= 0 && index < s.progress.completedScenes.size(),
              "index",
              "저장된 이전 화면을 선택해 주세요.");
          s.progress.reviewing = index;
          s.display.remove("qrLarge");
        });
  }

  public long toggleQr(long rev) {
    return commands.changeAllowingDraw(
        rev,
        s -> {
          check(s.progress.joinUrl != null, "url", "입장 주소를 먼저 등록해 주세요.");
          s.display.put("qrLarge", !Boolean.TRUE.equals(s.display.get("qrLarge")));
        });
  }

  public long setJoinUrl(long rev, String url) {
    return commands.changeAllowingDraw(
        rev,
        s -> {
          if (url != null && url.isBlank()) {
            s.progress.joinUrl = null;
            s.display.remove("qrLarge");
            return;
          }
          try {
            var u = URI.create(url.trim());
            if (!"https".equalsIgnoreCase(u.getScheme())
                || u.getHost() == null
                || u.getUserInfo() != null) throw new IllegalArgumentException();
            s.progress.joinUrl =
                new URI("https", null, u.getHost(), u.getPort(), "/play", null, null).toString();
          } catch (Exception e) {
            throw RuleViolation.invalid("url", "행사용 HTTPS 주소를 입력해 주세요.");
          }
        });
  }

  // Awards never navigate, close a prompt or alter a running draw.
  public long award(long rev, UUID id, Award input) {
    return commands.changeAllowingDraw(rev, s -> scores.award(s, id, input));
  }

  public long cancelAward(long rev, UUID id) {
    return commands.changeAllowingDraw(rev, s -> scores.cancelAward(s, id));
  }

  public long setTies(long rev, String scope, List<List<Integer>> groups) {
    return commands.change(rev, s -> scores.setTies(s, scope, groups));
  }

  public long publish(long rev, String scope) {
    return commands.change(rev, s -> scores.publish(s, scope));
  }

  private Draw currentDraw(ShowState s) {
    return Optional.ofNullable(s.currentDraw()).orElseThrow(RuleViolation::phase);
  }

  private int latestDrawId(ShowState s) {
    return Math.max(s.progress.lastDrawId,
        s.progress.draws.stream().mapToInt(d -> d.id).max().orElse(0));
  }

  private void prepareDraw(ShowState s, Draw d) {
    d.id = latestDrawId(s) + 1;
    s.progress.lastDrawId = d.id;
    d.members =
        people.all().stream().filter(Participant::attending).map(Participant::member).toList();
    d.excluded = exclusionsFor(s, d);
  }

  private Draw addDraw(ShowState s, int bonusNo) {
    Draw d = new Draw();
    prepareDraw(s, d);
    d.bonusNo = bonusNo;
    d.game = bonusNo > 0 ? 0 : s.scene.game();
    d.slot = bonusNo > 0 ? 0 : s.scene.drawSlot();
    if (bonusNo == 0) PrizeSeries.prepare(d);
    s.progress.draws.add(d);
    drawDisplay(s, d);
    return d;
  }

  private Set<Long> exclusionsFor(ShowState s, Draw d) {
    var ids = new LinkedHashSet<Long>();
    for (var m : d.members) if (s.progress.exclusions.contains(m.id())) ids.add(m.id());
    return ids;
  }

  // A bonus or another slot can change the checkboxes while this draw is on hold.
  private void resumeDraw(ShowState s, Draw d) {
    if (!d.finished() && !d.running() && (d.series == null || d.series.initial())) {
      var ids = exclusionsFor(s, d);
      if (!ids.equals(d.excluded)) {
        d.excluded = ids;
        d.setupVersion++;
      }
    }
    drawDisplay(s, d);
  }

  // Store only the regular public summary. Bonus draws leave the interrupted screen untouched.
  private void drawDisplay(ShowState s, Draw d) {
    if (d.slot > 0) s.show("DRAW", drawSummary(s, d));
  }

  private Map<String, Object> drawSummary(ShowState s, Draw d) {
    var data = new LinkedHashMap<String, Object>();
    data.put("drawId", d.id);
    if (d instanceof CollapseTest test) {
      data.put("drawKind", "COLLAPSE_TEST");
      data.put("testGame", test.testGame.name());
      if (test.testGame == TestGame.RPS) {
        data.put("rpsRules", test.rpsRules);
        data.put("survivorLimit", test.survivors.size());
      } else data.put("survivorLimit", test.survivorLimit);
      if (test.noWinner) data.put("noWinner", true);
      if (!test.survivors.isEmpty()) {
        var labels = drawLabels(test);
        // Preserve the order on the beam, particularly for a race with multiple finishers.
        var results = new HashMap<Long, Survivor>();
        for (var m : test.members) results.put(m.id(), new Survivor(labels.get(m.id()), m.teamNo()));
        data.put("survivors", test.survivors.stream().map(results::get).toList());
      }
    } else if (d.bonusNo > 0) {
      data.put("drawKind", "BONUS");
      data.put("bonusNo", d.bonusNo);
    } else {
      data.put("drawKind", "REGULAR");
      data.put("game", d.game);
      data.put("round", d.slot - (d.game - 1) * 2);
      data.put("slot", d.slot);
    }
    int count = d.series != null && !d.series.qualified.isEmpty()
        ? d.series.qualified.size() : d.members.size() - d.excluded.size();
    if (d.series != null) PrizeViews.add(data, d, count);
    data.put("count", count);
    data.put("courseIndex", d.courseIndex);
    if (Boolean.TRUE.equals(s.display.get("qrLarge"))) data.put("qrLarge", true);
    if (d.winner != null) {
      data.put("winner", drawLabels(d).get(d.winner));
      d.members.stream().filter(m -> m.id() == d.winner).findFirst()
          .ifPresent(m -> data.put("winnerTeamNo", m.teamNo()));
    }
    return data;
  }

  MobileGame.Phone mobile(ShowState s, long playerId, MobileGame.Input input) {
    var d = s.currentDraw();
    var game = mobileGame;
    if (d != null && d.running() && game != null && game.matches(d.runId))
      return game.phone(playerId, input, System.currentTimeMillis());
    if (input != null) throw RuleViolation.phase();
    return null;
  }

  RpsGame.View rpsView(ShowState s) {
    var d = s.currentDraw();
    var game = mobileGame;
    return d != null && d.running() && game != null && game.matches(d.runId) && game.rps != null
        ? game.rps.view(System.currentTimeMillis()) : null;
  }

  // Keep the final responses visible to the operator until the test is reset or closed.
  ChallengeGame.AdminView challengeView(ShowState s) {
    var d = s.currentDraw();
    var game = mobileGame;
    return drawGame(d) != null && drawGame(d).timedChallenge() && game != null && game.matches(d.runId)
        ? game.challengeView(System.currentTimeMillis()) : null;
  }

  Map<String, Object> liveDraw(ShowState s) {
    var d = currentDraw(s);
    var data = drawSummary(s, d);
    data.put("drawState", d.drawState());
    data.put("setupVersion", d.setupVersion);
    if (!d.finished() && (d.series == null || d.series.step == PrizeSeries.Step.READY)) {
      data.put("entries", drawEntries(d));
      data.put("runId", d.runId);
      data.put("displayId", d.displayId);
      var game = mobileGame;
      if (d.running() && game != null && game.matches(d.runId))
        data.put("live", game.rps != null ? game.rps.view(System.currentTimeMillis())
                                         : game.board(System.currentTimeMillis()));
    }
    return data;
  }

  public static Map<Long, String> drawLabels(Draw d) {
    Map<Long, String> labels = new LinkedHashMap<>();
    Map<String, Integer> counts = new HashMap<>();
    for (var m : d.members) counts.merge(m.name(), 1, Integer::sum);
    for (var m : d.members) {
      String name = m.name();
      if (counts.get(name) > 1) {
        name += " (" + (m.teamNo() == null ? "미배정" : m.teamNo() + "조");
        if (d.members.stream()
                .filter(p -> p.name().equals(m.name()) && Objects.equals(p.teamNo(), m.teamNo()))
                .count()
            > 1) name += "·" + m.id();
        name += ")";
      }
      labels.put(m.id(), name);
    }
    return labels;
  }

  public long openDraw(long rev) {
    return commands.change(rev, s -> {
      if (!s.scene.draw() || s.progress.reviewing != null ||
          currentDraw(s).winner == null || s.scene.drawSlot() % 2 == 0) throw RuleViolation.phase();
      enter(s, Scene.values()[s.scene.ordinal() + 1]);
    });
  }

  public long openBonus(long rev, TestGame testGame) {
    return commands.changeAllowingDraw(rev, s -> {
      var p = s.progress;
      if (s.scene.prompt() && "OPEN".equals(p.phase))
        throw new RuleViolation(409, "PROMPT_OPEN", "응답을 마감한 뒤 추첨해 주세요.", null);
      if (p.collapseTest != null && testGame != null) {
        var old = p.collapseTest;
        if (old.running() || old.testGame == testGame) throw RuleViolation.phase();
        var next = new CollapseTest();
        prepareDraw(s, next);
        mobileGame = null;
        next.testGame = testGame;
        next.survivorLimit = Math.min(old.survivorLimit, next.maxLimit());
        next.rpsRules = old.rpsRules;
        p.collapseTest = next;
        p.activeBonusId = next.id;
        return;
      }
      if (p.activeBonusId != null) {
        if (testGame != null || p.collapseTest != null || currentDraw(s).winner == null)
          throw RuleViolation.phase();
      } else if (s.scene.draw() && currentDraw(s).running()) {
        throw RuleViolation.phase();
      }
      if (testGame != null) {
        p.collapseTest = new CollapseTest();
        p.collapseTest.testGame = testGame;
        prepareDraw(s, p.collapseTest);
        p.activeBonusId = p.collapseTest.id;
        return;
      }
      int number = 1 + (int) p.draws.stream()
          .filter(x -> x.bonusNo > 0 && x.winner != null).count();
      p.activeBonusId = addDraw(s, number).id;
    });
  }

  public long closeBonus(long rev, int id) {
    return commands.changeAllowingDraw(rev, s -> {
      if (!Objects.equals(s.progress.activeBonusId, id) ||
          currentDraw(s).running()) throw RuleViolation.phase();
      mobileGame = null;
      s.progress.collapseTest = null;
      s.progress.activeBonusId = null;
      if (s.scene.draw()) resumeDraw(s, currentDraw(s));
      else {
        sessions.refreshCandidates(s);
        prompts.refreshTally(s);
      }
    });
  }

  public record Entry(long id, String label) {}

  public record Survivor(String label, Integer teamNo) {}

  public static List<Entry> drawEntries(Draw d) {
    var labels = drawLabels(d);
    return d.members.stream()
        .filter(m -> !d.excluded.contains(m.id()))
        .filter(m -> d.series == null || d.series.qualified.isEmpty() || d.series.qualified.contains(m.id()))
        .map(m -> new Entry(m.id(), labels.get(m.id())))
        .toList();
  }

  private Draw editable(ShowState s, int id) {
    var d = currentDraw(s);
    if ((s.progress.activeBonusId == null && s.progress.reviewing != null) ||
        d.id != id || !"READY".equals(d.drawState()) ||
        (d.series != null && d.series.step != PrizeSeries.Step.READY))
      throw RuleViolation.phase();
    return d;
  }

  private void checkCourse(Draw d, Integer index) {
    // Course 6 is the four-part relay after the black hole or in a bonus draw. New pairs use 7–10.
    check(index != null && index >= 0 && index <= 10 && (index != 6 || d.bonusNo > 0 ||
        d.slot == 5 && d.series != null && d.series.kind == null && !d.series.qualified.isEmpty()),
        "courseIndex", "이번 추첨에서 사용할 수 있는 코스를 선택해 주세요.");
  }

  public long selectCourse(long rev, int id, Integer index) {
    return commands.changeAllowingDraw(rev, s -> {
      var d = editable(s, id);
      if (d == s.progress.collapseTest) throw RuleViolation.phase();
      checkCourse(d, index);
      // Retain the operator's manual roulette fallback only before the first qualifying run.
      if (d.series != null) {
        if (!d.series.initial()) throw RuleViolation.phase();
        d.series = null;
      }
      if (!Objects.equals(index, d.courseIndex)) {
        d.courseIndex = index;
        d.setupVersion++;
      }
      drawDisplay(s, d);
    });
  }

  public long setSurvivorLimit(long rev, int id, Integer limit) {
    return commands.changeAllowingDraw(rev, s -> {
      if (!(editable(s, id) instanceof CollapseTest test) || test.testGame == TestGame.RPS)
        throw RuleViolation.phase();
      check(limit != null && limit >= 1 && limit <= test.maxLimit(),
          "survivorLimit", "최종 선정 인원을 1명부터 " + test.maxLimit() + "명 사이로 선택해 주세요.");
      if (limit != test.survivorLimit) {
        test.survivorLimit = limit;
        test.setupVersion++;
      }
    });
  }

  public long rpsRules(long rev, int id, RpsGame.Rules rules) {
    return commands.changeAllowingDraw(rev, s -> {
      if (!(editable(s, id) instanceof CollapseTest test) || test.testGame != TestGame.RPS)
        throw RuleViolation.phase();
      test.rpsRules = rules;
      test.setupVersion++;
    });
  }

  public long rpsCommand(long rev, int id, RpsGame.Command command) {
    return commands.changeAllowingDraw(rev, s -> {
      var test = currentDraw(s);
      var game = mobileGame;
      if (drawGame(test) != TestGame.RPS || test.id != id || !test.running() || game == null
          || !game.matches(test.runId) || game.rps == null) throw RuleViolation.phase();
      var winners = game.rps.command(command, System.currentTimeMillis());
      if (!winners.isEmpty()) {
        if (test instanceof CollapseTest single) {
          single.survivors = winners;
          if (winners.size() == 1) test.winner = winners.getFirst();
        } else {
          test.series.receive(test, winners, null);
          drawDisplay(s, test);
        }
      }
    });
  }

  public long finishChallenge(long rev, int id, FinishChallenge body) {
    return commands.changeAllowingDraw(rev, s -> {
      var test = currentDraw(s);
      var game = mobileGame;
      if (test.id != id || drawGame(test) == null || !drawGame(test).timedChallenge() || !test.running()
          || game == null || !game.matches(test.runId)) throw RuleViolation.phase();
      game.finishChallenge(body.runId(), body.round(), System.currentTimeMillis());
    });
  }

  public long series(long rev, int id, PrizeSeries.Command body) {
    return commands.changeAllowingDraw(rev, s -> {
      var d = currentDraw(s);
      if (s.progress.reviewing != null || d.id != id || d.series == null) throw RuleViolation.phase();
      d.series.command(d, body);
      drawDisplay(s, d);
    });
  }

  public long startDraw(long rev, int id, DrawStart body) {
    return commands.changeAllowingDraw(rev, s -> {
      var d = editable(s, id);
      int count = drawEntries(d).size();
      var kind = drawGame(d);
      if (kind != null)
        check(count <= CollapseTest.CAPACITY, "members", "테스트 게임은 최대 225명까지 참여할 수 있어요.");
      else checkCourse(d, d.courseIndex);
      if (d.series != null && (d.slot == 4 || d.slot == 6))
        check(count > 3, "members", "세 명이면 바로 무대로 진행하고, 예선은 네 명 이상으로 시작해 주세요.");
      check(count >= (kind == TestGame.RPS || d.slot == 2 && d.series != null ? 1 : 2),
          "members", "출전 인원을 확인해 주세요.");
      if (body.displayId() == null || !Objects.equals(body.setupVersion(), d.setupVersion))
        throw RuleViolation.phase();
      d.displayId = body.displayId();
      d.runId = UUID.randomUUID();
      if (kind != null && kind.interactive()) {
        int limit = d.series != null ? d.series.target(count) : ((CollapseTest)d).survivorLimit;
        var rules = d.series != null ? STAGE_RULES : ((CollapseTest)d).rpsRules;
        mobileGame = new MobileGame(d.runId, kind, drawEntries(d).stream().map(Entry::id).toList(),
            limit, System.currentTimeMillis(), rules, d.slot);
      }
      drawDisplay(s, d);
    });
  }

  public long exclude(long rev, int id, List<Long> excluded) {
    return commands.changeAllowingDraw(rev, s -> {
      var d = editable(s, id);
      if (d.series != null && !d.series.initial()) throw RuleViolation.phase();
      check(excluded != null && d.members.stream().map(Member::id).toList().containsAll(excluded),
          "ids", "이번 회차 대상자를 선택해 주세요.");
      var next = new LinkedHashSet<>(excluded);
      if (!next.equals(d.excluded)) {
        d.excluded = next;
        // Only touch participants listed in this draw. Keep IDs of temporarily absent people.
        for (var member : d.members) s.setExcluded(member.id(), next.contains(member.id()));
        if (d instanceof CollapseTest test && test.testGame != TestGame.RPS)
          check(test.survivorLimit <= test.maxLimit(), "ids",
              "최종 선정 인원이 " + test.survivorLimit + "명입니다. 인원을 더 제외하려면 먼저 이 설정을 낮춰 주세요.");
        d.setupVersion++;
      }
      drawDisplay(s, d);
    });
  }

  public long abortDraw(long rev, int id, UUID runId) {
    return commands.changeAllowingDraw(rev, s -> {
      var d = currentDraw(s);
      if (d.id != id || !d.running() || !d.runId.equals(runId)) throw RuleViolation.phase();
      mobileGame = null;
      d.runId = d.displayId = null;
      d.setupVersion++;
      drawDisplay(s, d);
    });
  }

  public long winner(long rev, int id, Long person) {
    return commands.changeAllowingDraw(rev, s -> {
      var d = currentDraw(s);
      if ((s.progress.activeBonusId == null && s.progress.reviewing != null) || d.id != id || d.running())
        throw RuleViolation.phase();
      if (d.series != null) {
        if (!d.series.initial() && !(d.slot == 5 && d.series.kind == null)) throw RuleViolation.phase();
        if (person == null && d.series.initial()) throw RuleViolation.phase();
        if (person != null && d.series.initial()) d.series = null; // Emergency manual draw.
      }
      check(person == null || drawEntries(d).stream().anyMatch(e -> e.id() == person),
          "participantId", "이번 추첨 대상자를 선택해 주세요.");
      if (d instanceof CollapseTest test) {
        if (person != null && (test.testGame == TestGame.RPS || drawEntries(d).size() != 1))
          throw RuleViolation.phase();
        test.survivors = person == null ? List.of() : List.of(person);
        test.noWinner = false;
      } else if (person == null && d.series == null) d.excluded = exclusionsFor(s, d);
      d.winner = person;
      d.runId = d.displayId = null;
      d.setupVersion++;
      drawDisplay(s, d);
    });
  }

  public long finishDraw(int id, DrawResult body) {
    return commands.completeDraw(s -> {
      var d = currentDraw(s);
      if (d.id == id && d.series != null && d.series.lastRun != null
          && d.series.lastRun.equals(body.runId()) && d.series.lastDisplay.equals(body.displayId())
          && body.participantId()==null && d.series.lastResult.equals(body.survivorIds())) return false;
      if ((s.progress.activeBonusId == null && s.progress.reviewing != null) || d.id != id ||
          d.runId == null || !d.runId.equals(body.runId()) ||
          d.displayId == null || !d.displayId.equals(body.displayId()))
        throw RuleViolation.phase();

      if (d.series != null && d.series.kind != null) {
        var series = d.series;
        if (series.step != PrizeSeries.Step.READY || series.kind == TestGame.RPS) throw RuleViolation.phase();
        var ids = body.survivorIds();
        var eligible = drawEntries(d).stream().map(Entry::id).toList();
        check(ids != null && body.participantId() == null && new HashSet<>(ids).size() == ids.size()
            && eligible.containsAll(ids) && (d.slot == 2 || ids.size() == series.target(eligible.size())),
            "survivorIds", "출전자와 선발 인원을 확인해 주세요.");
        var game = mobileGame;
        if (series.kind.interactive() && (game == null || !game.matches(d.runId) || !game.agrees(ids)))
          throw RuleViolation.phase();
        series.receive(d, ids, d.slot == 2 ? game.result() : null);
        drawDisplay(s,d);
        return true;
      }
      if (d instanceof CollapseTest test) {
        if (test.testGame == TestGame.RPS) throw RuleViolation.phase();
        var ids = body.survivorIds();
        if (test.finished()) {
          if (test.survivors.equals(ids)) return false;
          throw RuleViolation.phase();
        }
        var eligible = drawEntries(test).stream().map(Entry::id).toList();
        // Early finish can leave fewer valid entries. The game verifies the exact list below.
        check(body.participantId() == null && ids != null
                && (test.testGame.timedChallenge() ? ids.size() <= test.survivorLimit : ids.size() == test.survivorLimit)
                && new HashSet<>(ids).size() == ids.size()
                && eligible.containsAll(ids),
            "survivorIds", "참가자 중 정확히 " + test.survivorLimit + "명이 남아야 합니다.");
        var game = mobileGame;
        if (test.testGame.interactive() && (game == null || !game.matches(d.runId) || !game.agrees(ids)))
          throw RuleViolation.phase();
        test.survivors = List.copyOf(ids);
        test.noWinner = ids.isEmpty();
        if (ids.size() == 1) test.winner = ids.getFirst();
        return true;
      }
      Long person = body.participantId();
      if (d.winner != null) {
        if (d.winner.equals(person)) return false;  // 응답 유실 후 동일 요청
        throw RuleViolation.phase();
      }
      check(person != null && drawEntries(d).stream().anyMatch(e -> e.id() == person),
          "participantId", "이번 회차 출전자만 당첨될 수 있어요.");
      d.winner = person;
      drawDisplay(s, d);
      return true;
    });
  }
}
