package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.EventConfig.*;
import io.github.woojaejang.stephensplan.domain.PromptRun.*;
import io.github.woojaejang.stephensplan.dto.response.AnswerReceipt;
import io.github.woojaejang.stephensplan.game.QuizScoring;
import io.github.woojaejang.stephensplan.game.Ranking;
import io.github.woojaejang.stephensplan.repository.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PromptService {
  private final ParticipantService participants;
  private final ParticipantStore people;
  private final PromptStore prompts;
  private final ShowStore shows;
  private final ShowCommands commands;
  private final ScoreService scores;

  public PromptService(
      ParticipantService participants,
      ParticipantStore people,
      PromptStore prompts,
      ShowStore shows,
      ShowCommands commands,
      ScoreService scores) {
    this.participants = participants;
    this.people = people;
    this.prompts = prompts;
    this.shows = shows;
    this.commands = commands;
    this.scores = scores;
  }

  @Transactional
  public AnswerReceipt submit(PlayerSession player, long id, String optionId) {
    var person = participants.current(player);
    var run = prompts.get(id, true);
    if (prompts.hasAnswer(id, person.id())) return new AnswerReceipt(id, true);
    var state = shows.read();
    if (!run.open() || !Objects.equals(state.activePromptId, id)) throw RuleViolation.closed();
    if (!participants.eligible(person, state)) throw RuleViolation.ineligible();
    if (run.content().options().stream().noneMatch(o -> o.id().equals(optionId)))
      throw RuleViolation.invalid("optionId", "보기 중 하나를 선택해 주세요.");
    prompts.accept(id, person.id(), optionId, run.lastSeq() + 1);
    return new AnswerReceipt(id, true);
  }

  public void leave(ShowState s) {
    // Serialize a change of active prompt with any submission already in flight.
    if (s.activePromptId != null) prompts.get(s.activePromptId, true);
  }

  public void resume(ShowState s) {
    String key =
        switch (s.scene) {
          case QUIZ -> s.config.quizItems().get(s.progress.quizNumber - 1).key();
          case PRACTICE -> s.config.practice().key();
          default -> s.scene.name();
        };
    var run = prompts.latest(s.scene.name(), key).orElse(null);
    if (s.scene == Scene.QUIZ && s.quizLockedAt != null && run != null && run.open())
      throw RuleViolation.locked();
    if (run == null) {
      s.activePromptId = null;
      s.show(s.progress.confirmedVotes.contains(s.scene.name()) ? "VOTERS_CONFIRMED" : "READY", Map.of());
      return;
    }
    s.activePromptId = run.id();
    if ("REVEALED".equals(run.status())) showResult(s, run);
    else {
      s.show(run.status(), question(s, run));
      refreshTally(s);
    }
  }

  void clear(Scene scene) {
    prompts.clearKind(scene.name());
  }

  public void restart(ShowState s) {
    if (s.scene == Scene.PRACTICE) scores.clearPractice(s);
    if (s.scene.vote()) throw RuleViolation.phase();
    openCurrent(s, true);
    if (s.scene == Scene.QUIZ) recalculateQuiz(s);
  }

  // Browsing a question is read-only. Actually starting a later question resumes the quiz.
  private void resumeBeyondEnd(ShowState s) {
    if (s.scene == Scene.QUIZ && s.progress.quizNumber > s.progress.gameEnds.getOrDefault(2, Integer.MAX_VALUE)) {
      if (s.quizLockedAt != null) throw RuleViolation.locked();
      s.progress.gameEnds.remove(2);
      recalculateQuiz(s);
      scores.forgetResultScreens(s, 2);
    }
  }

  void endQuiz(ShowState s) {
    if (s.quizLockedAt != null) return; // Only replay of the saved endpoint is allowed.
    if ("OPEN".equals(s.progress.phase)) closeCurrent(s);
    if ("CLOSED".equals(s.progress.phase)) revealCurrent(s);
    if (!"REVEALED".equals(s.progress.phase)) throw RuleViolation.phase();
    int last = s.progress.quizNumber;
    int previous = s.progress.gameEnds.getOrDefault(2, s.config.quizItems().size());
    s.progress.gameEnds.put(2, last);
    if (previous != last) {
      recalculateQuiz(s);
      scores.forgetResultScreens(s, 2);
    }
  }

  public void openCurrent(ShowState s, boolean retry) {
    if (s.scene.vote() && !(retry ? "TIED" : "VOTERS_CONFIRMED").equals(s.progress.phase))
      throw RuleViolation.phase();
    if (s.scene == Scene.QUIZ && s.progress.quizNumber == 0) s.progress.quizNumber = 1;
    if (s.scene == Scene.QUIZ && !retry && "REVEALED".equals(s.progress.phase)) {
      s.progress.quizNumber++;
      resumeBeyondEnd(s);
      resume(s);
      if (s.activePromptId != null) return;
    }
    if (s.quizLockedAt != null && s.scene == Scene.QUIZ)
      throw RuleViolation.locked();
    resumeBeyondEnd(s);
    PromptRun previous =
        retry && s.activePromptId != null ? prompts.get(s.activePromptId, true) : null;
    int attempt = previous == null ? 1 : previous.attempt() + 1;
    if (previous != null) prompts.supersede(previous.id());
    String kind = s.scene.name(), key = kind, correct = null;
    Content content;
    if (s.scene.vote()) {
      content =
          switch (s.scene) {
            case VOTE_1 ->
                new Content(
                    "어떤 방식으로 함께할까요?", List.of(new Option("A", "평등"), new Option("B", "경쟁")));
            case VOTE_2 ->
                new Content(
                    "운명을 고르세요", List.of(new Option("A", "장전된 총"), new Option("B", "러시안 룰렛")));
            case VOTE_3 -> aggregationQuestion(s.config);
            default -> throw RuleViolation.phase();
          };
    } else {
      Item item =
          s.scene == Scene.PRACTICE
              ? s.config.practice()
              : s.config.quizItems().get(s.progress.quizNumber - 1);
      key = item.key();
      correct = previous != null ? previous.correctId() : item.correctId();
      content = new Content(item.text(), item.options());
    }
    s.progress.promptExclusions.remove(kind);
    s.activePromptId = prompts.open(kind, key, content, correct, attempt);
    if (s.scene.vote()) s.progress.confirmedVotes.remove(kind);
    s.show("OPEN", question(s, prompts.get(s.activePromptId, false)));
  }

  private Content aggregationQuestion(EventConfig config) {
    return new Content(
        "다음 퀴즈의 조별 점수를 어떻게 정할까요?",
        config.aggregationVote().stream().map(c -> new Option(c.id(), c.label())).toList());
  }

  private Map<String, Object> question(ShowState s, PromptRun run) {
    var data = new LinkedHashMap<String, Object>();
    data.put("promptId", run.id());
    data.put("text", run.content().text());
    data.put("options", run.content().options());
    data.put("attempt", run.attempt());
    data.put("number", s.progress.quizNumber);
    return data;
  }

  private Result summarize(PromptRun run, String correct, Set<Long> excluded) {
    Map<String, Integer> counts = new LinkedHashMap<>();
    run.content().options().forEach(o -> counts.put(o.id(), 0));
    String fastest = null;
    for (var a : prompts.answers(run.id())) {
      if (excluded.contains(a.participantId())) continue;
      counts.merge(a.optionId(), 1, Integer::sum);
      if (run.kind().equals("PRACTICE") && fastest == null && a.optionId().equals(correct))
        fastest = people.get(a.participantId()).name();
    }
    if (!run.kind().startsWith("VOTE")) return new Result(counts, null, correct, fastest, false);
    int max = Collections.max(counts.values());
    var winners = counts.keySet().stream().filter(id -> counts.get(id) == max).toList();
    return new Result(
        counts, winners.size() == 1 ? winners.getFirst() : null, null, null, winners.size() != 1);
  }

  public void closeCurrent(ShowState s) {
    resumeBeyondEnd(s);
    var run = prompts.get(s.activePromptId, true);
    if (!run.open()) throw RuleViolation.phase();
    var result = summarize(run, run.correctId(), s.scene == Scene.QUIZ ? Set.of() : s.progress.exclusions);
    if (s.scene.vote() && empty(result))
      throw RuleViolation.invalid("answers", "집계할 표가 없습니다. 참가자 화면에서 투표해 주세요.");
    prompts.close(run.id(), result);
    if (s.scene == Scene.QUIZ) recalculateQuiz(s);
    s.show("CLOSED", question(s, run));
  }

  private boolean empty(Result result) {
    return result != null && result.counts().values().stream().allMatch(n -> n == 0);
  }

  boolean hasAnswer(long promptId, long id) {
    return prompts.hasAnswer(promptId, id);
  }

  // A paused ballot can be resumed after exclusions changed in another scene.
  void refreshTally(ShowState s) {
    if (!(s.scene.vote() || s.scene == Scene.PRACTICE) || !"CLOSED".equals(s.progress.phase)) return;
    var run = prompts.get(s.activePromptId, true);
    var result = summarize(run, run.correctId(), s.progress.exclusions);
    if (s.scene.vote() && empty(result)) reopen(s, run);
    else if (!result.equals(run.result())) prompts.updateResult(run.id(), result);
  }

  private void reopen(ShowState s, PromptRun run) {
    prompts.reopen(run.id());
    s.show("OPEN", question(s, run));
  }

  // Older databases also store the wording in the last ballot and in beam snapshots.
  // Only update the copy. Votes stay attached to their original prompt and option IDs.
  private void refreshAggregationQuestion(ShowState state) {
    var run = prompts.latest("VOTE_3", "VOTE_3").orElse(null);
    if (run == null || !"어느 쪽을 선택하시겠어요?".equals(run.content().text())) return;
    var content = aggregationQuestion(state.config);
    prompts.updateContent(run.id(), content);
    if (state.scene == Scene.VOTE_3) refreshAggregationSlide(state.display, content, state.config);
    for (var slide : state.progress.completedScenes)
      if (slide.scene() == Scene.VOTE_3) refreshAggregationSlide(slide.data(), content, state.config);
    if (state.progress.votes.containsKey("VOTE_3"))
      state.config.aggregationVote().stream()
          .filter(c -> c.method().equals(state.progress.quizMethod))
          .findFirst().ifPresent(c -> state.progress.votes.put("VOTE_3", c.label()));
    shows.saveNext(state);
  }

  private void refreshAggregationSlide(Map<String, Object> data, Content content, EventConfig config) {
    if (!data.containsKey("options")) return;
    data.put("text", content.text());
    data.put("options", content.options());
    if (data.containsKey("methods")) data.put("methods", config.aggregationVote());
  }

  public void restoreLegacyVote() {
    var previous = shows.read();
    refreshAggregationQuestion(previous);
    // A rehearsal may be resumed while an older result screen is still on the beam.
    if (previous.scene == Scene.RESULT_2 && "PUBLISHED".equals(previous.progress.phase)
        && !previous.display.containsKey("players")) {
      var state = shows.lockForChange(previous.revision);
      scores.restorePublished(state);
      if (Boolean.TRUE.equals(previous.display.get("qrLarge"))) state.display.put("qrLarge", true);
      shows.saveNext(state);
      return;
    }
    if (previous.activePromptId != null && "REVEALED".equals(previous.progress.phase)
        && switch (previous.scene) {
          case VOTE_1 -> !previous.display.containsKey("rules");
          case VOTE_2 -> previous.display.containsKey("leaders");
          case VOTE_3 -> !previous.display.containsKey("methods");
          case QUIZ -> !previous.display.containsKey("top");
          case PRACTICE -> !previous.display.containsKey("practice");
          default -> false;
        }) {
      var state = shows.lockForChange(previous.revision);
      showResult(state, prompts.get(state.activePromptId, false));
      if (Boolean.TRUE.equals(previous.display.get("qrLarge"))) state.display.put("qrLarge", true);
      shows.saveNext(state);
      return;
    }
    if (!previous.scene.vote()
        || previous.activePromptId == null
        || !Set.of("TIED", "CLOSED").contains(previous.progress.phase)) return;
    var state = shows.lockForChange(previous.revision);
    var run = prompts.get(state.activePromptId, true);
    if (run.lastSeq() != 0 || !empty(run.result())) return;
    reopen(state, run);
    if (state.progress.completedScenes.isEmpty()) {
      state.progress.completedScenes.add(new ShowState.PublicScene(Scene.LOBBY, "READY", Map.of()));
      prompts
          .latestRevealed("PRACTICE")
          .ifPresent(
              practice -> {
                var data = question(state, practice);
                data.put("result", practice.result());
                state.progress.completedScenes.add(
                    new ShowState.PublicScene(Scene.PRACTICE, "REVEALED", data));
              });
    }
    shows.saveNext(state);
  }

  public void revealCurrent(ShowState s) {
    var run = prompts.get(s.activePromptId, true);
    if (s.scene != Scene.QUIZ)
      s.progress.promptExclusions.put(s.scene.name(), new LinkedHashSet<>(s.progress.exclusions));
    prompts.reveal(run.id());
    showResult(s, run);
    // Only a live reveal grants points. Reopening a result never pays again.
    if (s.scene == Scene.PRACTICE) scores.awardPractice(s);
  }

  private void showResult(ShowState s, PromptRun run) {
    var data = question(s, run);
    data.put("result", run.result());
    if (s.scene == Scene.QUIZ || s.scene == Scene.PRACTICE) addQuestionLeaders(s, run, data);
    if (s.scene.vote() && !run.result().tied()) {
      String winner = run.result().winner();
      String label =
          run.content().options().stream()
              .filter(o -> o.id().equals(winner))
              .findFirst()
              .orElseThrow()
              .label();
      s.progress.votes.put(s.scene.name(), label);
      if (s.scene == Scene.VOTE_3) {
        s.progress.quizMethod =
            s.config.aggregationVote().stream()
                .filter(c -> c.id().equals(winner))
                .findFirst()
                .orElseThrow()
                .method();
        data.put("method", s.progress.quizMethod);
        data.put("methods", s.config.aggregationVote());
      }
      if (s.scene == Scene.VOTE_1) {
        data.put("rules", Map.of("A", s.config.equalityText(), "B", s.config.competitionText()));
        if ("B".equals(winner) && s.progress.practice.isEmpty() && !s.progress.published.containsKey("1"))
          prompts.latestRevealed("PRACTICE").ifPresent(p -> addQuestionLeaders(s, p, new HashMap<>()));
      }
    }
    s.show(run.result().tied() ? "TIED" : "REVEALED", data);
  }

  private List<Participant> exchangeMembers() {
    return people.all().stream()
        .filter(p -> p.attending() && p.groupType() == GroupType.EXCHANGE
            && p.exchangeTeamNo() != null && TEAMS.contains(p.exchangeTeamNo()))
        .toList();
  }

  void showElection(ShowState s) {
    var run = prompts.get(s.activePromptId, false);
    var exchange = exchangeMembers().stream()
        .map(p -> Map.of("teamNo", p.exchangeTeamNo(), "name", p.name(), "leader", p.actingLeader()))
        .toList();
    s.show("ELECTION", Map.of(
        "leaders", exchange,
        "role", "A".equals(run.result().winner()) ? "부조장" : "조장",
        "choice", s.progress.votes.get("VOTE_2")));
  }

  public long appoint(long rev, int team, long id) {
    return commands.change(rev, s -> {
      if (s.scene != Scene.VOTE_2 || !"ELECTION".equals(s.progress.phase)
          || s.progress.reviewing != null) throw RuleViolation.phase();
      RuleViolation.check(exchangeMembers().stream().anyMatch(p ->
              p.exchangeTeamNo() == team && !p.actingLeader() && p.id() == id),
          "participantId", "해당 교류조에서 임시조장을 제외한 참석자를 선택해 주세요.");
      s.progress.appointees.put(team, id);
    });
  }

  void showOfficers(ShowState s) {
    var exchange = exchangeMembers();
    boolean actingIsLeader = "A".equals(prompts.get(s.activePromptId, false).result().winner());
    var officers = TEAMS.stream().map(team -> {
      var members = exchange.stream().filter(p -> team.equals(p.exchangeTeamNo())).toList();
      var acting = members.stream().filter(Participant::actingLeader).toList();
      RuleViolation.check(acting.size() == 1, "actingLeader",
          team + "조의 참석 교류조원 중 임시조장을 한 명 지정해 주세요.");
      var selected = members.stream().filter(p -> !p.actingLeader()
              && Objects.equals(s.progress.appointees.get(team), p.id()))
          .findFirst().orElseThrow(() -> RuleViolation.invalid("participantId",
              team + "조에서 새로 뽑은 사람을 선택해 주세요."));
      String fixed = acting.getFirst().name();
      return Map.of("teamNo", team, "leader", actingIsLeader ? fixed : selected.name(),
          "deputy", actingIsLeader ? selected.name() : fixed);
    }).toList();
    s.show("APPOINTED", Map.of("officers", officers, "choice", s.progress.votes.get("VOTE_2")));
  }

  private void addQuestionLeaders(ShowState s, PromptRun run, Map<String, Object> data) {
    boolean practice = "PRACTICE".equals(run.kind());
    if (practice && s.progress.practice.stream().anyMatch(t -> t.count() > 0)) {
      data.put("top", s.progress.practiceTop);
      data.put("practice", s.progress.practice);
      return;
    }
    var members = new HashMap<Long, Participant.Member>();
    if (practice) {
      var excluded = s.progress.promptExclusions.getOrDefault("PRACTICE", Set.of());
      people.all().stream().filter(p -> p.attending() && !excluded.contains(p.id()))
          .forEach(p -> members.put(p.id(), p.member()));
    } else s.members(2).forEach(m -> members.put(m.id(), m));
    var answers = prompts.answers(run.id());
    var points = new HashMap<Long, Integer>();
    members.keySet().forEach(id -> points.put(id, 0));
    QuizScoring.addQuestion(points, answers, run.correctId(),
        s.config.quizFirstPoints(), s.config.quizStep());
    var correct = answers.stream().filter(a -> a.optionId().equals(run.correctId())
        && members.containsKey(a.participantId())).toList();
    var top = correct.stream().limit(10).map(a -> {
      var m = members.get(a.participantId());
      return new ShowState.QuestionLeader(m.name(), m.teamNo(), points.get(m.id()));
    }).toList();
    data.put("top", top);
    if (practice) {
      s.progress.practice.clear();
      s.progress.practiceTop = top;
      var counts = new HashMap<Integer, Integer>();
      for (var m : members.values())
        if (m.teamNo() != null) counts.merge(m.teamNo(), 1, Integer::sum);
      // Count every correct response, including the ones outside the ten shown.
      var sums = new HashMap<Integer, Integer>();
      var first = new HashMap<Integer, Long>();
      for (var a : correct) {
        Integer team = members.get(a.participantId()).teamNo();
        if (team == null) continue;
        sums.merge(team, points.get(a.participantId()), Integer::sum);
        first.putIfAbsent(team, a.seq());
      }
      // Rank on exact averages. Incorrect and missing answers contribute zero.
      var order = TEAMS.stream().sorted(Comparator
          .<Integer, Boolean>comparing(t -> !counts.containsKey(t))
          .thenComparing(t -> new Ranking.Value(sums.getOrDefault(t, 0), counts.getOrDefault(t, 1)),
              Comparator.reverseOrder())
          .thenComparingLong(t -> first.getOrDefault(t, Long.MAX_VALUE))
          .thenComparingInt(s.progress.tiePriority::indexOf)).toList();
      for (int i = 0; i < order.size(); i++) {
        int team = order.get(i);
        int count = counts.getOrDefault(team, 0);
        int bonus = count == 0 || sums.isEmpty() ? 0 : (3 - i) * 10;
        s.progress.practice.add(new ShowState.PracticeTeam(team, sums.getOrDefault(team, 0), count, bonus));
      }
      data.put("practice", s.progress.practice);
    }
  }

  public void recalculateQuiz(ShowState s) {
    var totals = new LinkedHashMap<Long, Integer>();
    s.members(2).forEach(m -> totals.put(m.id(), 0));
    for (var run : scores.scoredQuiz(s))
      QuizScoring.addQuestion(
          totals,
          prompts.answers(run.id()),
          run.correctId(),
          s.config.quizFirstPoints(),
          s.config.quizStep());
    s.progress.quizTotals = totals;
    scores.changed(s, "2");
  }

  public long correctQuizKey(long rev, long id, String correct) {
    return commands.change(
        rev,
        s -> {
          if (s.quizLockedAt != null) throw RuleViolation.locked();
          var run = prompts.get(id, true);
          if (!run.kind().equals("QUIZ") || run.open() || "REPLACED".equals(run.status()))
            throw RuleViolation.phase();
          RuleViolation.check(
              run.content().options().stream().anyMatch(o -> o.id().equals(correct)),
              "correctId",
              "보기에서 정답을 선택해 주세요.");
          prompts.correct(id, correct, summarize(run, correct, Set.of()));
          recalculateQuiz(s);
        });
  }

  public long publishQuestion(long rev, long id) {
    return commands.change(
        rev,
        s -> {
          if (s.quizLockedAt != null) throw RuleViolation.locked();
          if (s.scene != Scene.RESULT_2
              && !(s.scene == Scene.QUIZ && "REVEALED".equals(s.progress.phase)))
            throw RuleViolation.phase();
          var run = prompts.get(id, false);
          if (!"QUIZ".equals(run.kind()) || !"REVEALED".equals(run.status()))
            throw RuleViolation.phase();
          var data = question(s, run);
          data.put(
              "number",
              s.config.quizItems().stream().map(Item::key).toList().indexOf(run.key()) + 1);
          data.put("result", run.result());
          data.put("corrected", true);
          addQuestionLeaders(s, run, data);
          s.display = data;
          if (s.scene == Scene.RESULT_2) {
            s.progress.phase = "READY";
            s.progress.dirty.add("2");
          }
        });
  }
}
