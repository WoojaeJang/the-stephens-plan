package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static org.assertj.core.api.Assertions.*;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import io.github.woojaejang.stephensplan.StephensPlanApplication;
import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.dto.response.*;
import io.github.woojaejang.stephensplan.game.Ranking;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

class EventRehearsalTest {
  @TempDir Path temporary;
  private ConfigurableApplicationContext app;
  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private JsonMapper json;
  private String base, operator;
  private long rev;
  private List<String> players = new ArrayList<>();

  private void boot() {
    boot("rehearsal");
  }

  private void boot(String folder) {
    String dir = temporary.resolve(folder).toAbsolutePath().toString().replace('\\', '/');
    app =
        new SpringApplicationBuilder(StephensPlanApplication.class)
            .run("--server.port=0", "--app.data-dir=" + dir, "--app.operator-key=test-show");
    json = app.getBean(JsonMapper.class);
    base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port");
    operator = login("operator", Map.of("key", "test-show"));
    rev = admin().revision();
  }

  private HttpResponse<String> request(
      String path, String method, Object body, String cookie, Long revision) {
    try {
      var b =
          HttpRequest.newBuilder(URI.create(base + path)).timeout(java.time.Duration.ofSeconds(15));
      if (cookie != null) b.header("Cookie", cookie);
      if (revision != null) b.header("X-Admin-Revision", revision.toString());
      if (body != null) b.header("Content-Type", "application/json");
      b.method(
          method,
          body == null
              ? HttpRequest.BodyPublishers.noBody()
              : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
      return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    } catch (Exception e) {
      throw new AssertionError(path, e);
    }
  }

  private String login(String role, Object body) {
    var r = request("/api/" + role + "/session", "POST", body, null, null);
    assertThat(r.statusCode()).as(r.body()).isEqualTo(204);
    return r.headers().firstValue("set-cookie").orElseThrow().split(";")[0];
  }

  private AdminStateResponse admin() {
    return read("/api/admin/state", operator, AdminStateResponse.class);
  }

  private DisplayStateResponse display() {
    return read("/api/display/state", operator, DisplayStateResponse.class);
  }

  private <T> T read(String path, String cookie, Class<T> type) {
    var r = request(path, "GET", null, cookie, null);
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    return json.readValue(r.body(), type);
  }

  private void change(String method, String endpoint, Object body) {
    var r = request("/api/admin" + endpoint, method, body, operator, rev);
    assertThat(r.statusCode()).as(endpoint + " " + r.body()).isEqualTo(200);
    rev = json.readValue(r.body(), RevisionResponse.class).revision();
  }

  private void flow(Action a) {
    change("POST", "/flow", Map.of("action", a));
  }

  private void finishLineup(int size) {
    for (int turn = 1; turn < size; turn++) flow(Action.NEXT_ENTRANT);
    flow(Action.OPEN_CHANCE);
  }

  private void startGame() {
    assertThat(admin().phase()).isEqualTo("SETUP");
    flow(Action.SHOW_RULES);
    var rules = display();
    assertThat(rules.phase()).isEqualTo("RULES");
    assertThat(rules.data()).containsKey("rounds").doesNotContainKeys("options", "result")
        .containsEntry("rankPoints", EventConfig.DEFAULT_POINTS.get(String.valueOf(rules.scene().game())));
    if (rules.scene() == Scene.QUIZ) {
      var state = admin();
      assertThat(rules.data())
          .containsEntry("rounds", state.config().quizItems().size())
          .containsEntry("firstPoints", state.config().quizFirstPoints())
          .containsEntry("step", state.config().quizStep());
      if (state.progress().quizMethod == null) assertThat(rules.data()).doesNotContainKey("method");
      else assertThat(rules.data()).containsEntry("method", state.progress().quizMethod);
    } else assertThat(rules.data()).doesNotContainKey("method");
    flow(Action.START_GAME);
  }

  private void resetStep(Scene scene) {
    change("POST", "/reset-step", Map.of("scene", scene));
  }

  private void navigate(Scene scene, Integer number, boolean restart) {
    change(
        "POST",
        "/navigation",
        new io.github.woojaejang.stephensplan.dto.request.ShowRequests.Navigation(
            scene, number, restart));
  }

  private HttpResponse<String> answer(int i, long id, String option) {
    return request(
        "/api/play/prompts/" + id + "/answers",
        "POST",
        Map.of("optionId", option),
        players.get(i),
        null);
  }

  private void vote(String option) {
    flow(Action.CONFIRM_VOTERS);
    flow(Action.OPEN_PROMPT);
    long id = admin().activePromptId();
    assertThat(answer(0, id, option).statusCode()).isEqualTo(200);
    flow(Action.CLOSE_PROMPT);
    flow(Action.REVEAL);
    flow(Action.NEXT);
  }

  private void appointOfficers() {
    assertThat(admin().phase()).isEqualTo("ELECTION");
    assertThat(admin().allowedActions()).doesNotContain(Action.NEXT);
    var role = display().data().get("role");
    for (long invalid : List.of(1L, 6L, 29L))
      assertThat(request("/api/admin/election/1", "PUT", Map.of("participantId", invalid),
          operator, rev).statusCode()).isEqualTo(400);
    for (int team : TEAMS)
      change("PUT", "/election/" + team, Map.of("participantId", team + 4));
    assertThat(display().data()).doesNotContainKey("officers");
    flow(Action.NEXT);
    assertThat(display().phase()).isEqualTo("APPOINTED");
    var rows = (List<?>) display().data().get("officers");
    assertThat(rows).hasSize(4);
    assertThat(json.writeValueAsString(rows.getFirst())).contains(
        "부조장".equals(role) ? "\"deputy\":\"가온 02\"" : "\"leader\":\"가온 02\"");
  }

  private void playMinute() {
    long before = System.currentTimeMillis();
    flow(Action.START_TIMER);
    assertThat(display().phase()).isEqualTo("ROUND_RUNNING");
    long end = ((Number) display().data().get("endsAt")).longValue();
    assertThat(end).isBetween(before + 60000, System.currentTimeMillis() + 60000);
    assertThat(OfflineRound.effectiveStatus("ROUND_RUNNING", before)).isEqualTo("ROUND_ENDED");
    flow(Action.STOP_TIMER);
    assertThat(display().phase()).isEqualTo("ROUND_ENDED");
  }

  @Test
  void attendanceTracksFirstLoginWithoutLeakingDetailsOrLosingExclusions() {
    boot();
    try {
      assertThat(display().board()).doesNotContainKey("tiePriority");
      var db = app.getBean(JdbcTemplate.class);
      db.update("UPDATE participant SET first_login_at=TIMESTAMP '2020-12-27 15:01:00' WHERE team_no=2");
      db.update("UPDATE participant SET first_login_at=TIMESTAMP '2020-12-27 15:00:00' WHERE team_no=1 AND id<>1");
      flow(Action.NEXT);
      assertThat(display().scene()).isEqualTo(Scene.ATTENDANCE);
      assertThat(admin().attendance().first()).containsExactly(2);
      exclude(1, true);
      var before = admin().attendance();
      assertThat(before.first()).containsExactly(1);
      assertThat(before.total()).isEqualTo(41);
      assertThat(json.writeValueAsString(display().data()))
          .doesNotContain("firstLoginAt", "phone", "birthDate", admin().participants().getFirst().person().name());
      exclude(1, false);
      login("play", Map.of("phone", "01000000001"));
      assertThat(admin().attendance().first()).containsExactly(2);
      assertThat(admin().attendance().entered()).isEqualTo(before.entered() + 1);
      var snapshot = display();
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.PRACTICE);
      login("play", Map.of("phone", "01000000003"));
      change("PUT", "/screen-review", Map.of("index", 1));
      assertThat(display()).isEqualTo(snapshot);
      change("PUT", "/screen-review", Collections.singletonMap("index", null));
      navigate(Scene.ATTENDANCE, null, false);
      assertThat(admin().attendance().entered()).isEqualTo(before.entered() + 2);
      resetStep(Scene.ATTENDANCE);
      assertThat(admin().attendance().entered()).isZero();
      assertThat(admin().attendance().first()).isEmpty();
    } finally {
      app.close();
    }
  }

  @Test
  void practiceAwardsAreOnceOnlyAndResetSeparatelyFromManualPoints() {
    boot();
    try {
      var legacy = json.readValue("{\"teamNo\":1,\"points\":100}", ShowState.PracticeTeam.class);
      assertThat(legacy.count()).isZero();
      change("POST", "/extra-points", Map.of("teams", List.of(2), "points", 7));
      exclude(5, true);
      navigate(Scene.PRACTICE, null, false);
      flow(Action.OPEN_PROMPT);
      for (int i = 1; i <= 4; i++) {
        players.add(login("play", Map.of("phone", "0100000%04d".formatted(i))));
        answer(i - 1, admin().activePromptId(), i == 4 ? "X" : "O");
      }
      flow(Action.CLOSE_PROMPT);
      assertThat(admin().progress().extraPoints).hasSize(1);
      flow(Action.REVEAL);
      var result = admin().progress().practice;
      assertThat(result).extracting(ShowState.PracticeTeam::teamNo).containsExactly(1, 3, 2, 4);
      assertThat(result).extracting(ShowState.PracticeTeam::count).containsExactly(10, 10, 11, 10);
      assertThat(result).extracting(ShowState.PracticeTeam::bonus).containsExactly(30, 20, 10, 0);
      assertThat(admin().progress().practiceAwards).hasSize(3);
      assertThat(admin().scoreboard().extras()).containsExactlyInAnyOrderEntriesOf(Map.of(1, 30L, 2, 17L, 3, 20L, 4, 0L));
      rejected("/flow", "POST", Map.of("action", "REVEAL"), 409);
      flow(Action.NEXT);
      exclude(5, false);
      app.close();
      boot();
      navigate(Scene.PRACTICE, null, false);
      assertThat(admin().progress().practice).isEqualTo(result);
      assertThat(admin().progress().extraPoints).hasSize(4);
      navigate(Scene.PRACTICE, null, true);
      assertThat(admin().progress().extraPoints).hasSize(1);
      assertThat(admin().scoreboard().extras().get(2)).isEqualTo(7L);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(admin().progress().practiceAwards).isEmpty();
      resetStep(Scene.PRACTICE);
      assertThat(admin().progress().practice).isEmpty();
      assertThat(admin().progress().extraPoints).hasSize(1);
    } finally {
      app.close();
    }
  }

  @Test
  void practiceIncludesAllCorrectAnswersAndSetsGroupsOnlyUntilGameOne() {
    boot();
    try {
      navigate(Scene.PRACTICE, null, false);
      flow(Action.OPEN_PROMPT);
      for (int i = 1; i <= 11; i++) {
        players.add(login("play", Map.of("phone", String.format(Locale.ROOT, "010%08d", i))));
        answer(i - 1, admin().activePromptId(), "O");
      }
      flow(Action.CLOSE_PROMPT);
      assertThat(display().data()).doesNotContainKeys("top", "result");
      flow(Action.REVEAL);
      assertThat((List<?>) display().data().get("top")).hasSize(10);
      assertThat(admin().progress().practice).extracting(ShowState.PracticeTeam::points)
          .containsExactly(282, 288, 285, 190);
      assertThat(admin().progress().quizTotals).isEmpty();
      flow(Action.NEXT);
      vote("B");
      assertThat(display().board()).containsEntry("order", List.of(3, 1, 2, 4)).containsEntry("source", "연습");
      navigate(Scene.PLATFORM, 1, false);
      startGame();
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(7));
      assertThat(request("/api/admin/platform/rounds/1", "PUT",
          Map.of("operation", "CONFIRM_RESULTS", "teams", teamCounts(7, 0, 1, 2, 3)), operator, rev)
          .statusCode()).isEqualTo(409);
      playMinute();
      platform("CONFIRM_RESULTS", 1, teamCounts(7, 0, 1, 2, 3));
      assertThat(display().board()).containsKeys("rounds", "order");
      flow(Action.END_GAME);
      resolve("1");
      assertThat(admin().progress().practice).hasSize(4);
      assertThat(display().board()).containsEntry("order", List.of(4, 3, 2, 1))
          .containsEntry("source", "게임 1").doesNotContainKeys("games", "extraPoints");
      flow(Action.NEXT);
      assertThat(display().phase()).isEqualTo("CUMULATIVE");
      assertThat(display().board()).containsKeys("games", "extraPoints");
      navigate(Scene.QUIZ, null, false);
      assertThat(display().board()).containsOnlyKeys("source", "order");
      resetStep(Scene.VOTE_1);
      vote("A");
      assertThat(display().board()).doesNotContainKey("order");
    } finally {
      app.close();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"A", "B"})
  void gameResultsAndRunningTotalsAreSeparateAndSurviveReviewAndRestart(String choice) {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      navigate(Scene.VOTE_1, null, false);
      vote(choice);
      navigate(Scene.PLATFORM, 1, false);
      startGame();
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(7));
      playMinute();
      platform("CONFIRM_RESULTS", 1, teamCounts(7, 7, 5, 6, 4));
      flow(Action.END_GAME);
      rejected("/flow", "POST", Map.of("action", "NEXT"), 409);
      resolve("1");
      var result = display();
      assertThat(result.phase()).isEqualTo("PUBLISHED");
      assertThat(result.board()).doesNotContainKeys("games", "extraPoints");
      if ("B".equals(choice)) assertThat(result.board()).containsEntry("order", List.of(1, 3, 2, 4));
      else assertThat(result.board()).doesNotContainKeys("order", "source");
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.RESULT_1);
      assertThat(admin().progress().draws).isEmpty();
      change("POST", "/extra-points", Map.of("teams", List.of(4), "points", 60, "reason", "내부 메모"));
      var table = display();
      assertThat(table.phase()).isEqualTo("CUMULATIVE");
      assertThat(table.board().get("games")).isEqualTo(Map.of("1", Map.of("1", 80, "2", 48, "3", 64, "4", 32)));
      assertThat(table.board().get("extraPoints")).isEqualTo(Map.of("1", 0, "2", 0, "3", 0, "4", 60));
      assertThat(table.board().get("order")).isEqualTo(result.board().get("order"));
      assertThat(table.toString()).doesNotContain("내부 메모");
      int previous = admin().progress().completedScenes.size() - 1;
      change("PUT", "/screen-review", Map.of("index", previous));
      assertThat(display()).isEqualTo(result);
      change("PUT", "/screen-review", Collections.singletonMap("index", null));
      assertThat(display()).isEqualTo(table);
      app.close();
      boot();
      assertThat(display()).isEqualTo(table);
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_1);
      assertThat(admin().progress().completedScenes).filteredOn(step -> step.scene() == Scene.RESULT_1)
          .extracting(ShowState.PublicScene::phase).containsExactly("PUBLISHED", "CUMULATIVE");
      resetStep(Scene.RESULT_1);
      assertThat(display().board()).doesNotContainKeys("games", "extraPoints");
      assertThat(admin().progress().completedScenes).noneMatch(step -> step.scene() == Scene.RESULT_1);
    } finally {
      app.close();
    }
  }

  private void resolve(String scope) {
    var result = admin().standings().get(scope);
    assertThat(result.result().rows()).extracting("rank").containsExactly(1, 2, 3, 4);
    change("POST", "/results/" + scope + "/publish", null);
    assertThat(admin().progress().published.get(scope))
        .extracting("rank")
        .containsExactly(1, 2, 3, 4);
  }

  private void drawOverOfflineRound(int number) {
    var before = display();
    var current = admin();
    change("POST", "/draws/bonus", null);
    int id = admin().progress().activeBonusId;
    assertThat(display().data()).containsEntry("bonusNo", number)
        .doesNotContainKeys("teams", "penalties", "summary");
    rejected("/screen-review", "PUT", Map.of("index", 0), 409);
    change("PUT", "/draws/" + id + "/winner", Map.of("participantId", 1));
    change("POST", "/draws/" + id + "/return", null);
    var after = admin();
    assertThat(display()).isEqualTo(before);
    assertThat(after.activeRoundNo()).isEqualTo(current.activeRoundNo());
    assertThat(after.progress().quizTotals).isEqualTo(current.progress().quizTotals);
    assertThat(after.progress().completedScenes).isEqualTo(current.progress().completedScenes);
  }

  private void draw() {
    int id = admin().progress().draws.getLast().id;
    change("PUT", "/draws/" + id + "/winner", Map.of("participantId", 1));
    if (!admin().allowedActions().contains(Action.NEXT)) {
      change("POST", "/draws", null);
      id = admin().progress().draws.getLast().id;
      change("PUT", "/draws/" + id + "/winner", Map.of("participantId", 2));
    }
    flow(Action.NEXT);
  }

  private void rejected(String path, String method, Object body, int status) {
    var r = request("/api/admin" + path, method, body, operator, rev);
    assertThat(r.statusCode()).as(path + " " + r.body()).isEqualTo(status);
    assertThat(admin().revision()).isEqualTo(rev);
  }

  private void exclude(long person, boolean value) {
    change("PUT", "/participants/" + person + "/excluded", Map.of("excluded", value));
  }

  @Test
  void lobbyExclusionsApplyToPracticeAndVotingWithoutChangingRevealedScores() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      players.add(login("play", Map.of("phone", "01000000002")));
      exclude(1, true);
      flow(Action.NEXT);
      flow(Action.NEXT);
      flow(Action.OPEN_PROMPT);
      long id = admin().activePromptId();
      assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen()).isEqualTo("WAIT");
      assertThat(answer(0, id, "O").statusCode()).isEqualTo(403);
      exclude(1, false);
      assertThat(answer(0, id, "O").statusCode()).isEqualTo(200);
      assertThat(answer(1, id, "O").statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      exclude(1, true);
      var practice = admin();
      assertThat(practice.prompt().result().counts()).containsEntry("O", 1);
      assertThat(practice.participants().getFirst().questionPoints()).isNull();
      assertThat(practice.participants().get(1).questionPoints()).isEqualTo(100);
      flow(Action.REVEAL);
      var top = display().data().get("top");
      assertThat((List<?>) top).hasSize(1);
      assertThat(admin().progress().practice.getFirst().points()).isEqualTo(100);
      flow(Action.NEXT);
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      long ballot = admin().activePromptId();
      assertThat(answer(0, ballot, "A").statusCode()).isEqualTo(200);
      assertThat(answer(1, ballot, "B").statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      var vote = display().data().get("result");
      assertThat(admin().prompt().result().counts()).containsEntry("A", 0).containsEntry("B", 1);
      flow(Action.NEXT);
      exclude(1, false);
      navigate(Scene.PRACTICE, null, false);
      assertThat(display().data().get("top")).isEqualTo(top);
      assertThat(admin().participants().get(1).questionPoints()).isEqualTo(100);
      navigate(Scene.VOTE_1, null, false);
      assertThat(display().data().get("result")).isEqualTo(vote);
      assertThat(admin().progress().exclusions).isEmpty();
      assertThat(admin().progress().promptExclusions.get("VOTE_1")).containsExactly(1L);
      resetStep(Scene.VOTE_1);
      assertThat(admin().progress().promptExclusions).doesNotContainKey("VOTE_1");
    } finally {
      app.close();
    }
  }

  @Test
  void gameSetupsFollowTheSharedRosterButStartedGamesKeepTheirMembers() {
    boot();
    try {
      exclude(2, true);
      navigate(Scene.QUIZ, null, false);
      assertThat(admin().progress().members.get(2)).hasSize(41);
      navigate(Scene.PLATFORM, null, false);
      change("PUT", "/games/1/members",
          Map.of("participantIds", IntStream.rangeClosed(3, 42).boxed().toList()));
      assertThat(admin().progress().exclusions).containsExactlyInAnyOrder(1L, 2L);
      startGame();
      rejected("/participants/1/excluded", "PUT", Map.of("excluded", false), 409);
      navigate(Scene.QUIZ, null, false);
      assertThat(admin().progress().members.get(2)).hasSize(40);
      change("POST", "/draws/bonus", null);
      var draw = admin().progress().draws.getLast();
      assertThat(draw.excluded).containsExactlyInAnyOrder(1L, 2L);
      change("PUT", "/draws/" + draw.id + "/excluded", Map.of("participantIds", List.of(1)));
      change("POST", "/draws/" + draw.id + "/return", null);
      assertThat(admin().progress().members.get(2)).hasSize(41);
      startGame();
      rejected("/participants/1/excluded", "PUT", Map.of("excluded", false), 409);
      navigate(Scene.SILENT_ORDER, null, false);
      assertThat(admin().progress().members.get(3)).hasSize(41);
      exclude(1, false);
      exclude(2, true);
      app.close();
      boot();
      assertThat(admin().progress().exclusions).containsExactly(2L);
      assertThat(admin().progress().members.get(3)).extracting(Participant.Member::id)
          .contains(1L).doesNotContain(2L);
      navigate(Scene.QUIZ, null, false);
      assertThat(admin().progress().members.get(2)).extracting(Participant.Member::id)
          .contains(2L).doesNotContain(1L);
      assertThat(admin().progress().members.get(1)).hasSize(40);
      resetStep(Scene.QUIZ);
      assertThat(admin().progress().members.get(2)).extracting(Participant.Member::id)
          .contains(1L).doesNotContain(2L);
      resetStep(Scene.LOBBY);
      assertThat(admin().progress().exclusions).containsExactly(2L);
      change("POST", "/reset-all", Map.of("confirmed", true));
      assertThat(admin().progress().exclusions).isEmpty();
      navigate(Scene.SILENT_ORDER, null, false);
      assertThat(admin().progress().members.get(3)).hasSize(42);
    } finally {
      app.close();
    }
  }

  @Test
  void everyChoiceWaitsForConfirmationAndResetRemovesOnlyThatChoice() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      players.add(login("play", Map.of("phone", "01000000002")));
      navigate(Scene.PRACTICE, null, false);
      flow(Action.OPEN_PROMPT);
      long practice = admin().activePromptId();
      assertThat(answer(0, practice, "O").statusCode()).isEqualTo(200);
      for (var scene : List.of(Scene.VOTE_1, Scene.VOTE_2, Scene.VOTE_3)) {
        navigate(scene, null, false);
        assertThat(admin().allowedActions()).containsExactly(Action.CONFIRM_VOTERS);
        rejected("/flow", "POST", Map.of("action", "OPEN_PROMPT"), 409);
        assertThat(display().data()).isEmpty();
        assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen())
            .isEqualTo("WAIT");
        change("PUT", "/votes/excluded/1", Map.of("excluded", true));
        flow(Action.CONFIRM_VOTERS);
        assertThat(display().phase()).isEqualTo("VOTERS_CONFIRMED");
        assertThat(display().data()).doesNotContainKeys("text", "options");
        navigate(Scene.LOBBY, null, false);
        navigate(scene, null, false);
        assertThat(admin().phase()).isEqualTo("VOTERS_CONFIRMED");
        assertThat(admin().progress().exclusions).containsExactly(1L);
        flow(Action.RECHECK_VOTERS);
        assertThat(admin().phase()).isEqualTo("READY");
        flow(Action.CONFIRM_VOTERS);
        change("PATCH", "/participants/2", Map.of("name", "리허설 참가자"));
        assertThat(admin().phase()).isEqualTo("READY");
        rejected("/flow", "POST", Map.of("action", "OPEN_PROMPT"), 409);
        flow(Action.CONFIRM_VOTERS);
        flow(Action.OPEN_PROMPT);
        long id = admin().activePromptId();
        if (scene == Scene.VOTE_3) {
          var ballot = read("/api/play/state", players.getFirst(), PlayStateResponse.class).prompt();
          assertThat(ballot.text()).contains("다음 퀴즈", "조별 점수").doesNotContain("평균", "중앙값");
          assertThat(ballot.options()).extracting(EventConfig.Option::label).containsExactly("나눔", "중심");
          assertThat(display().data()).containsEntry("text", ballot.text()).doesNotContainKeys("method", "methods");
        }
        assertThat(answer(0, id, "A").statusCode()).isEqualTo(200);
        assertThat(answer(1, id, "B").statusCode()).isEqualTo(200);
        flow(Action.CLOSE_PROMPT);
        flow(Action.REVEAL);
        assertThat(admin().prompt().result().counts()).containsEntry("A", 0).containsEntry("B", 1);
        if (scene == Scene.VOTE_1) assertThat(display().data()).containsKey("rules");
        if (scene == Scene.VOTE_2) assertThat(display().data()).doesNotContainKeys("leaders", "role");
        if (scene == Scene.VOTE_3) {
          assertThat(display().data()).containsEntry("method", "MEDIAN").containsKey("methods");
          assertThat(admin().progress().votes).containsEntry("VOTE_3", "중심");
        }
        resetStep(scene);
        assertThat(admin().phase()).isEqualTo("READY");
        assertThat(admin().activePromptId()).isNull();
        assertThat(admin().progress().exclusions).containsExactly(1L);
        assertThat(admin().progress().votes).doesNotContainKey(scene.name());
        assertThat(display().data()).isEmpty();
        assertThat(answer(0, id, "A").statusCode()).isNotEqualTo(200);
      }
      navigate(Scene.PRACTICE, null, false);
      assertThat(admin().activePromptId()).isEqualTo(practice);
      assertThat(admin().prompt().lastSeq()).isOne();
      resetStep(Scene.PRACTICE);
      assertThat(admin().phase()).isEqualTo("READY");
      assertThat(admin().prompt()).isNull();
      flow(Action.OPEN_PROMPT);
      assertThat(admin().activePromptId()).isNotEqualTo(practice);
      assertThat(answer(0, admin().activePromptId(), "X").statusCode()).isEqualTo(403);
      exclude(1, false);
      assertThat(answer(0, admin().activePromptId(), "X").statusCode()).isEqualTo(200);
    } finally {
      app.close();
    }
  }

  @Test
  void changingAggregationMidQuizPreservesTheOpenQuestionAndRanksOnlyCorrectAnswers() {
    boot();
    try {
      for (int i = 1; i <= 13; ++i)
        players.add(login("play", Map.of("phone", "0100000%04d".formatted(i))));
      navigate(Scene.VOTE_3, null, false);
      vote("A");
      startGame();
      flow(Action.OPEN_PROMPT);
      var first = admin().prompt();
      for (int i = 0; i < 13; ++i)
        assertThat(answer(i, first.id(), i == 0 ? "X" : first.correctId()).statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      assertThat(display().data()).doesNotContainKeys("result", "top");
      flow(Action.REVEAL);
      var top = (List<?>) display().data().get("top");
      assertThat(top).hasSize(10);
      assertThat(json.writeValueAsString(top.getFirst())).contains("누리 01", "\"points\":100");
      assertThat(json.writeValueAsString(top.getLast())).contains("\"points\":91");
      flow(Action.OPEN_PROMPT);
      var before = admin();
      long question = before.activePromptId();
      assertThat(answer(1, question, before.prompt().correctId()).statusCode()).isEqualTo(200);
      resetStep(Scene.VOTE_3);
      assertThat(display().data()).isEmpty();
      vote("B");
      assertThat(admin().progress().quizMethod).isEqualTo("MEDIAN");
      assertThat(admin().progress().quizTotals).isEqualTo(before.progress().quizTotals);
      assertThat(admin().activePromptId()).isEqualTo(question);
      assertThat(admin().phase()).isEqualTo("OPEN");
      assertThat(read("/api/play/state", players.get(1), PlayStateResponse.class).submitted()).isTrue();
    } finally {
      app.close();
    }
  }

  @Test
  void platformCanResetOneRoundOrGoBackFromRoundThreeToANewGame() {
    boot();
    try {
      navigate(Scene.PLATFORM, null, false);
      startGame();
      for (int i = 1; i <= 2; i++) {
        platform("CONFIRM_ATTEMPTS", i, teamCounts(7));
        playMinute();
        platform("CONFIRM_RESULTS", i, teamCounts(7, 7, 6, 5, 4));
        flow(Action.NEXT);
      }
      assertThat(admin().activeRoundNo()).isEqualTo(3);
      navigate(Scene.PLATFORM, 2, true);
      assertThat(admin().platform().getFirst().confirmed).isNotNull();
      var retry = admin().platform().get(1);
      assertThat(retry.confirmed).isNull();
      assertThat(retry.draft.teams.get(4).attemptCount()).isEqualTo(4);
      assertThat(retry.draft.teams.get(4).successCount()).isNull();
      navigate(Scene.PLATFORM, 3, false);
      change("POST", "/platform/rounds", Map.of("unitPoints", 10));
      resetStep(Scene.PLATFORM);
      assertThat(admin().phase()).isEqualTo("SETUP");
      assertThat(admin().activeRoundNo()).isNull();
      assertThat(admin().platform()).isEmpty();
      assertThat(admin().progress().roundNumbers).containsEntry(1, 1);
      startGame();
      assertThat(admin().activeRoundNo()).isEqualTo(1);
      assertThat(admin().platform()).hasSize(admin().config().platformUnits().size())
          .allMatch(r -> r.confirmed == null && r.status.equals("DRAFT"));
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(6));
    } finally {
      app.close();
    }
  }

  @Test
  void testGamesCanSwitchWhenReadyAndFinishedAndKeepSettings() {
    boot();
    try {
      var before = display();
      var one = login("play", Map.of("phone", "01000000001"));
      var two = login("play", Map.of("phone", "01000000002"));
      for (var game : List.of("UNKNOWN", "VAULT", "INVITATION", "STARS"))
        rejected("/draws/test?game=" + game, "POST", null, 400);
      change("POST", "/draws/test?game=GATE", null);
      int id = admin().progress().activeBonusId;
      change("PUT", "/draws/" + id + "/excluded", Map.of("participantIds", List.of(2)));
      change("PUT", "/draws/" + id + "/survivor-limit", Map.of("survivorLimit", 3));
      for (var game : List.of("RACE", "GATE", "BLACK_HOLE", "TAIL", "ESCAPE", "CROWN",
          "STRIKE", "STOPWATCH", "GREED", "UNIQUE", "TERRITORY")) {
        change("POST", "/draws/test?game=" + game, null);
        var test = admin().progress().collapseTest;
        String path = "/draws/" + test.id;
        assertThat(display().data()).containsEntry("testGame", game)
            .containsEntry("count", 41).containsEntry("survivorLimit", 3);
        var owner = UUID.randomUUID();
        change("POST", path + "/start", Map.of("displayId", owner, "setupVersion", 0));
        rejected("/draws/test?game=COLLAPSE", "POST", null, 409);
        var runId = admin().progress().collapseTest.runId;
        var ids = List.of(8L, 4L, 1L);
        var result = Map.of("displayId", owner, "runId", runId, "survivorIds", ids);
        if (test.testGame.interactive()) {
          assertThat(read("/api/play/state", one, PlayStateResponse.class).game().kind().name()).isEqualTo(game);
          assertThat(read("/api/play/state", two, PlayStateResponse.class).game()).isNull();
          if (test.testGame.timedChallenge()) {
            assertThat(admin().challenge().choices()).isEmpty();
            assertThat(display().data()).doesNotContainKey("choices");
          } else {
            assertThat(admin().challenge()).isNull();
            rejected(path + "/challenge/finish","POST",Map.of("runId",runId,"round",1),409);
          }
          assertThat(request("/api/display" + path + "/result", "PUT", result, operator, null)
              .statusCode()).isEqualTo(409);
          change("POST", path + "/abort", Map.of("runId", runId));
          assertThat(admin().challenge()).isNull();
          assertThat(request("/api/play/random", "POST",
              Map.of("runId", runId, "round", 1, "door", 1), one, null).statusCode()).isEqualTo(409);
        } else {
          assertThat(read("/api/play/state", one, PlayStateResponse.class).game()).isNull();
          for (int attempt = 0; attempt < 2; attempt++)
            assertThat(request("/api/display" + path + "/result", "PUT", result, operator, null)
                .statusCode()).isEqualTo(200);
          assertThat(admin().revision()).isEqualTo(++rev);
          assertThat(admin().progress().collapseTest.survivors).isEqualTo(ids);
        }
      }
      change("POST", "/draws/test?game=COLLAPSE", null);
      assertThat(display().data()).containsEntry("count", 41).containsEntry("survivorLimit", 3)
          .doesNotContainKeys("survivors", "winner");
      change("POST", "/draws/" + admin().progress().activeBonusId + "/return", null);
      assertThat(display()).isEqualTo(before);
      assertThat(admin().progress().draws).isEmpty();
    } finally {
      app.close();
    }
  }

  @Test
  void rpsUsesTheServerRosterAndWaitsForTheOperatorToFinish() {
    boot();
    try {
      var before = display();
      var one = login("play", Map.of("phone", "01000000001"));
      var two = login("play", Map.of("phone", "01000000002"));
      var outside = login("play", Map.of("phone", "01000000003"));
      change("POST", "/draws/test?game=RPS", null);
      var test = admin().progress().collapseTest;
      String path = "/draws/" + test.id;
      var rules = Map.of("tiesSurvive", true, "randomHost", false);
      change("PUT", path + "/rps", rules);
      change("PUT", path + "/excluded", Map.of("participantIds", IntStream.rangeClosed(3,42).boxed().toList()));
      var owner = UUID.randomUUID();
      change("POST", path + "/start", Map.of("displayId", owner, "setupVersion", 2));
      UUID run = admin().progress().collapseTest.runId;
      assertThat(admin().rps().phase()).isEqualTo("HOST");
      rejected(path + "/rps", "PUT", rules, 409);
      rejected("/draws/test?game=TAIL", "POST", null, 409);
      change("POST", path + "/rps", Map.of("runId",run,"round",0,"action","OPEN","hand","ROCK"));
      var tie = Map.of("runId",run,"round",1,"hand","ROCK");
      var win = Map.of("runId",run,"round",1,"hand","PAPER");
      assertThat(request("/api/play/random","POST",win,outside,null).statusCode()).isEqualTo(403);
      assertThat(request("/api/play/random","POST",tie,one,null).statusCode()).isEqualTo(200);
      assertThat(request("/api/play/random","POST",win,two,null).statusCode()).isEqualTo(200);
      assertThat(admin().rps().responded()).containsExactlyInAnyOrder(1L,2L);
      assertThat(read("/api/play/state",two,PlayStateResponse.class).game().rps().host()).isNull();
      assertThat(json.writeValueAsString(display().data())).doesNotContain("ROCK","PAPER");
      change("POST", path + "/rps", Map.of("runId",run,"round",1,"action","CLOSE"));
      assertThat(admin().rps().players()).containsExactlyInAnyOrder(1L,2L);
      assertThat(admin().progress().collapseTest.survivors).isEmpty();
      var fake = Map.of("displayId",owner,"runId",run,"survivorIds",List.of(1L));
      assertThat(request("/api/display"+path+"/result","PUT",fake,operator,null).statusCode()).isEqualTo(409);
      change("POST", path + "/rps", Map.of("runId",run,"round",1,"action","FINISH"));
      assertThat(admin().progress().collapseTest.survivors).containsExactlyInAnyOrder(1L,2L);
      assertThat(display().data()).containsEntry("survivorLimit",2);
      assertThat(admin().rps()).isNull();
      change("PUT", path + "/winner", Map.of());
      change("PUT", path + "/excluded", Map.of("participantIds", IntStream.rangeClosed(2,42).boxed().toList()));
      change("POST", path + "/start", Map.of("displayId",owner,
          "setupVersion",admin().progress().collapseTest.setupVersion));
      assertThat(admin().rps().players()).containsExactly(1L);
      change("POST", path + "/abort", Map.of("runId",admin().progress().collapseTest.runId));
      change("POST", path + "/return", null);
      assertThat(display()).isEqualTo(before);
      assertThat(admin().progress().draws).isEmpty();
    } finally {
      app.close();
    }
  }

  @Test
  void collapseTestUsesOnlyEligiblePlayersAndLeavesNoPrizeHistory() {
    boot();
    try {
      navigate(Scene.DRAW_1, null, false);
      change("PUT", "/draws/1/course", Map.of("courseIndex", 4));
      var before = display();
      change("POST", "/draws/collapse-test", null);
      int id = admin().progress().activeBonusId;
      String path = "/draws/" + id;
      assertThat(display().data()).containsEntry("drawKind", "COLLAPSE_TEST").containsEntry("testGame", "COLLAPSE")
          .containsEntry("count", 42).doesNotContainKeys("bonusNo", "slot", "winner");
      rejected("/draws/bonus", "POST", null, 409);
      rejected(path + "/course", "PUT", Map.of("courseIndex", 0), 409);
      rejected(path + "/winner", "PUT", Map.of("participantId", 1), 409);
      change("PUT", path + "/excluded", Map.of("participantIds", List.of(2, 3)));
      assertThat(display().data()).containsEntry("count", 40).containsEntry("survivorLimit", 1);
      rejected(path + "/survivor-limit", "PUT", Map.of("survivorLimit", 0), 400);
      rejected(path + "/survivor-limit", "PUT", Map.of("survivorLimit", 40), 400);
      change("PUT", path + "/survivor-limit", Map.of("survivorLimit", 3));
      rejected(path + "/excluded", "PUT",
          Map.of("participantIds", IntStream.rangeClosed(4, 42).boxed().toList()), 400);
      assertThat(display().data()).containsEntry("survivorLimit", 3);
      var owner = UUID.randomUUID();
      rejected(path + "/start", "POST", Map.of("displayId", owner, "setupVersion", 1), 409);
      change("POST", path + "/start", Map.of("displayId", owner, "setupVersion", 2));
      var first = admin().progress().collapseTest.runId;
      rejected(path + "/survivor-limit", "PUT", Map.of("survivorLimit", 2), 409);
      rejected(path + "/return", "POST", null, 409);
      change("POST", path + "/abort", Map.of("runId", first));
      change("POST", path + "/start", Map.of("displayId", owner, "setupVersion", 3));
      var body = new HashMap<String, Object>();
      body.put("displayId", owner);
      body.put("runId", first);
      body.put("survivorIds", List.of(1));
      String result = "/api/display" + path + "/result";
      assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(409);
      body.put("runId", admin().progress().collapseTest.runId);
      for (var ids : List.of(List.of(), List.of(1, 4), List.of(1, 2, 4), List.of(1, 4, 4), List.of(1, 4, 5, 6))) {
        body.put("survivorIds", ids);
        assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(400);
      }
      body.put("survivorIds", List.of(1, 4, 5));
      for (int n = 0; n < 2; n++)
        assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(200);
      assertThat(admin().revision()).isEqualTo(++rev);
      assertThat(display().data()).containsKey("survivors").doesNotContainKeys("winner", "entries");
      assertThat(admin().progress().collapseTest.survivors).containsExactly(1L, 4L, 5L);
      assertThat(admin().progress().draws).hasSize(1);
      rejected("/draws/bonus", "POST", null, 409);
      change("PUT", path + "/winner", Map.of());
      assertThat(display().data()).containsEntry("count", 40).containsEntry("survivorLimit", 3)
          .doesNotContainKeys("winner", "survivors");
      change("POST", path + "/return", null);
      assertThat(admin().progress().collapseTest).isNull();
      assertThat(display().scene()).isEqualTo(before.scene());
      assertThat(display().data()).containsEntry("drawId", before.data().get("drawId"))
          .containsEntry("courseIndex", 4).containsEntry("count", 40);
      assertThat(admin().progress().exclusions).containsExactlyInAnyOrder(2L, 3L);
      change("POST", "/draws/bonus", null);
      assertThat(display().data()).containsEntry("bonusNo", 1);
    } finally {
      app.close();
    }
  }

  @Test
  void bonusLocksPromptsAndPreservesTheLiveScreen() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      for (var scene : List.of(Scene.PRACTICE, Scene.VOTE_1, Scene.VOTE_2, Scene.VOTE_3, Scene.QUIZ)) {
        navigate(scene, null, false);
        if (scene == Scene.QUIZ) startGame();
        if (scene.vote()) flow(Action.CONFIRM_VOTERS);
        flow(Action.OPEN_PROMPT);
        var original = admin().activePromptId();
        rejected("/draws/collapse-test", "POST", null, 409);
        rejected("/draws/bonus", "POST", null, 409);
        var option = admin().prompt().content().options().getFirst().id();
        assertThat(answer(0, original, option).statusCode()).isEqualTo(200);
        rejected("/draws/bonus", "POST", null, 409);
        flow(Action.CLOSE_PROMPT);
        var closed = display();
        change("POST", "/draws/bonus", null);
        int id = admin().progress().activeBonusId;
        assertThat(display().data()).containsEntry("drawKind", "BONUS")
            .containsEntry("bonusNo", 1).doesNotContainKeys("question", "slot", "game", "winner");
        rejected("/draws/bonus", "POST", null, 409);
        rejected("/flow", "POST", Map.of("action", "REVEAL"), 409);
        rejected("/navigation", "POST", Map.of("scene", "END", "restart", false), 409);
        rejected("/reset-step", "POST", Map.of("scene", "LOBBY"), 409);
        rejected("/reset-all", "POST", Map.of("confirmed", true), 409);
        change("POST", "/draws/" + id + "/return", null);
        assertThat(display()).isEqualTo(closed);
        assertThat(admin().activePromptId()).isEqualTo(original);
        assertThat(admin().prompt().lastSeq()).isEqualTo(1);
      }
    } finally {
      app.close();
    }
  }

  @Test
  void prizeSeriesPersistsStandingsAndLimitsTheFourCourseRelayToTheQualifiers() {
    boot();
    try {
      navigate(Scene.DRAW_1, null, false);
      assertThat(display().data()).containsEntry("courseIndex",4);
      navigate(Scene.DRAW_3, null, false);
      assertThat(display().data()).containsEntry("courseIndex",5);
      navigate(Scene.DRAW_2, null, false);
      var beam = UUID.randomUUID();
      change("POST", "/draws/3/start", Map.of("displayId",beam,"setupVersion",0));
      var draw = admin().progress().draws.getLast();
      var run = draw.runId;
      var game = (io.github.woojaejang.stephensplan.game.MobileGame)
          org.springframework.test.util.ReflectionTestUtils.getField(app.getBean(ShowService.class),"mobileGame");
      var now = System.currentTimeMillis();
      for (long id = 1; id <= 12; id++)
        game.phone(id, new io.github.woojaejang.stephensplan.game.MobileGame.Input(run,1,null,100),
            now + 9000 + id);
      var winners = game.board(now + 40000).winners();
      String path = "/api/display/draws/3/result";
      var report = Map.of("displayId",beam,"runId",run,"survivorIds",winners);
      assertThat(request(path,"PUT",report,operator,null).statusCode()).isEqualTo(200);
      rev = admin().revision();
      assertThat(request(path,"PUT",report,operator,null).statusCode()).isEqualTo(200);
      assertThat(admin().revision()).isEqualTo(rev);
      assertThat(display().data()).containsEntry("step","RESULT").doesNotContainKeys("winner","entries");
      assertThat((List<?>)display().data().get("rows")).hasSize(10);
      change("POST", "/draws/3/series",Map.of("action","NEXT"));
      assertThat(display().data()).containsEntry("step","TOTAL");
      app.close();
      boot();
      assertThat(display().data()).containsEntry("step","TOTAL");
      change("POST", "/draws/3/series",Map.of("action","NEXT"));
      assertThat(display().data()).containsEntry("testGame","STRIKE").doesNotContainKey("rows");
      draw = admin().progress().draws.getLast();
      assertThat(draw.series.totals.getFirst().points()).isEqualTo(100);
      change("POST", "/draws/3/start",Map.of("displayId",beam,"setupVersion",draw.setupVersion));
      change("POST", "/draws/3/abort",Map.of("runId",admin().progress().draws.getLast().runId));
      assertThat(admin().progress().draws.getLast().series.rounds).hasSize(1);

      navigate(Scene.DRAW_5,null,false);
      int count = (int)display().data().get("count");
      change("POST", "/draws/4/start", Map.of("displayId",beam,"setupVersion",0));
      run = admin().progress().draws.getLast().runId;
      var selected = IntStream.rangeClosed(1,(count+1)/2).boxed().toList();
      String result = "/api/display/draws/4/result";
      assertThat(request(result,"PUT", Map.of("displayId",beam,"runId",run,
          "survivorIds",List.of(1)), operator,null).statusCode()).isEqualTo(400);
      assertThat(request(result,"PUT", Map.of("displayId",beam,"runId",run,
          "survivorIds",selected), operator,null).statusCode()).isEqualTo(200);
      rev = admin().revision();
      assertThat(display().data()).containsEntry("step","QUALIFIED");
      change("POST", "/draws/4/series",Map.of("action","NEXT"));
      assertThat(display().data()).containsEntry("courseIndex",6).containsEntry("count",selected.size());
      rejected("/draws/4/winner","PUT",Map.of("participantId",count),400);
      change("POST", "/draws/4/start",Map.of("displayId",beam,
          "setupVersion",admin().progress().draws.getLast().setupVersion));
      run = admin().progress().draws.getLast().runId;
      assertThat(request(result,"PUT", Map.of("displayId",beam,"runId",run,
          "participantId",1),operator,null).statusCode()).isEqualTo(200);
      rev = admin().revision();
      assertThat(display().data()).containsKey("winner");
      resetStep(Scene.DRAW_2);
      assertThat(display().data()).containsEntry("testGame","RACE").containsEntry("number",1)
          .doesNotContainKey("rows");
      assertThat(display().data()).containsEntry("count",count);
    } finally {
      app.close();
    }
  }

  @Test
  void numberedDrawsCanBeVisitedOutOfOrderAndResetIndividually() {
    boot();
    try {
      navigate(Scene.DRAW_6, null, false);
      assertThat(display().data()).containsEntry("slot", 6).containsEntry("game", 3).containsEntry("round", 2);
      change("PUT", "/draws/1/course", Map.of("courseIndex", 4));
      change("PUT", "/draws/1/winner", Map.of("participantId", 1));
      var sixth = display();
      navigate(Scene.DRAW_5, null, false);
      change("PUT", "/draws/2/winner", Map.of("participantId", 2));
      change("POST", "/draws", null);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_6);
      assertThat(display()).isEqualTo(sixth);
      assertThat(admin().progress().draws).hasSize(2);
      resetStep(Scene.DRAW_5);
      assertThat(display().data()).containsEntry("slot", 5).doesNotContainKey("winner");
      change("PUT", "/draws/3/winner", Map.of("participantId", 3));
      change("POST", "/draws", null);
      assertThat(display()).isEqualTo(sixth);
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.FINAL);
      app.close();
      boot();
      navigate(Scene.DRAW_6, null, false);
      assertThat(display()).isEqualTo(sixth);
    } finally {
      app.close();
    }
  }

  @Test
  void olderExtraAttemptsCannotTakeOverAnotherGamesDrawSlot() {
    var s = new ShowState();
    for (int game : List.of(1, 1, 1, 2, 2, 3, 3, 3)) {
      var d = new ShowState.Draw();
      d.game = game;
      d.id = s.progress.draws.size() + 1;
      d.winner = (long) d.id;
      s.progress.draws.add(d);
    }
    s.scene = Scene.DRAW_3;
    s.display.put("slot", 7);
    s.restoreDrawSlots();
    s.restoreDrawSlots();
    assertThat(s.scene).isEqualTo(Scene.DRAW_6);
    assertThat(s.currentDraw().winner).isEqualTo(8L);
    assertThat(s.progress.draws).extracting(d -> d.slot).containsExactly(1, 0, 2, 3, 4, 5, 0, 6);
    assertThat(s.progress.draws).allMatch(d -> d.winner != null);
  }

  @Test
  void oldGameBasedDrawsKeepWinnersAndOriginalSlotAfterReboot() {
    boot();
    try {
      navigate(Scene.DRAW_3, null, false);
      change("PUT", "/draws/1/winner", Map.of("participantId", 1));
      change("POST", "/draws/bonus", null);
      change("PUT", "/draws/2/winner", Map.of("participantId", 2));
      change("POST", "/draws/2/return", null);
      change("POST", "/draws", null);
      change("PUT", "/draws/3/winner", Map.of("participantId", 3));
      var fourth = display();
      var p = admin().progress();
      p.draws.forEach(d -> d.slot = 0);
      p.completedScenes.replaceAll(old -> old.scene().draw()
          ? new ShowState.PublicScene(Scene.DRAW_2, old.phase(), old.data()) : old);
      app.getBean(JdbcTemplate.class).update(
          "UPDATE event_state SET scene='DRAW_2',progress_json=? WHERE id=1", json.writeValueAsString(p));
      app.close();
      boot();
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_4);
      assertThat(display()).isEqualTo(fourth);
      assertThat(admin().progress().completedScenes.getLast().scene()).isEqualTo(Scene.DRAW_3);
      assertThat(admin().progress().draws).extracting(d -> d.slot).containsExactly(3, 0, 4);
      navigate(Scene.DRAW_3, null, false);
      assertThat(display().data()).containsEntry("drawId", 1).containsKey("winner");
      change("POST", "/draws", null);
      assertThat(display()).isEqualTo(fourth);
      assertThat(admin().progress().draws).hasSize(3);
    } finally {
      app.close();
    }
  }

  @Test
  void previousGameSetupBecomesTheDefaultOnceAndDoesNotOverrideLaterEdits() {
    boot();
    try {
      navigate(Scene.PLATFORM, null, false);
      exclude(2, true);
      var db = app.getBean(JdbcTemplate.class);
      var old = json.readValue(db.queryForObject("SELECT progress_json FROM event_state", String.class),
          new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
      old.remove("exclusions");
      old.remove("promptExclusions");
      old.put("drawExclusions", List.of(7));
      old.put("savedVoteExclusions", Map.of("VOTE_1", List.of(3)));
      db.update("UPDATE event_state SET progress_json=?", json.writeValueAsString(old));
      app.close();
      boot();
      assertThat(admin().progress().exclusions).containsExactly(2L);
      assertThat(admin().progress().promptExclusions.get("VOTE_1")).containsExactly(3L);
      exclude(2, false);
      app.close();
      boot();
      navigate(Scene.DRAW_1, null, false);
      assertThat(admin().progress().draws.getFirst().excluded).isEmpty();
    } finally {
      app.close();
    }
  }

  @Test
  void changesOnOtherScreensRecheckVotersAndRefreshClosedBallots() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      navigate(Scene.VOTE_1, null, false);
      flow(Action.CONFIRM_VOTERS);
      navigate(Scene.LOBBY, null, false);
      exclude(3, true);
      navigate(Scene.VOTE_1, null, false);
      assertThat(admin().phase()).isEqualTo("READY");
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      var ballot = admin().activePromptId();
      assertThat(answer(0, ballot, "B").statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      change("POST", "/draws/bonus", null);
      var id = admin().progress().activeBonusId;
      change("PUT", "/draws/" + id + "/excluded", Map.of("participantIds", List.of(1, 3)));
      change("POST", "/draws/" + id + "/return", null);
      assertThat(admin().phase()).isEqualTo("OPEN");
      assertThat(admin().activePromptId()).isEqualTo(ballot);
      assertThat(admin().allowedActions()).doesNotContain(Action.CLOSE_PROMPT);
      exclude(1, false);
      flow(Action.CLOSE_PROMPT);
      assertThat(admin().prompt().result().counts()).containsEntry("B", 1);
      assertThat(admin().progress().exclusions).containsExactly(3L);
    } finally {
      app.close();
    }
  }

  @Test
  void olderDrawsSeedTheSharedExclusionsOnlyOnce() {
    var s = new ShowState();
    var first = new ShowState.Draw();
    first.slot = 1;
    first.excluded.add(7L);
    s.progress.draws.add(first);
    s.progress.draws.add(new ShowState.Draw());
    s.scene = Scene.DRAW_1;
    s.restoreExclusions();
    assertThat(s.progress.exclusions).containsExactly(7L);
    s.progress.exclusions.clear();
    s.restoreExclusions();
    assertThat(s.progress.exclusions).isEmpty();
    assertThat(first.excluded).containsExactly(7L);
  }

  @Test
  void exclusionsFollowParticipantsAcrossRegularBonusAndTestDraws() {
    boot();
    try {
      navigate(Scene.DRAW_1, null, false);
      change("PUT", "/draws/1/course", Map.of("courseIndex", 4));
      change("PUT", "/draws/1/excluded", Map.of("participantIds", List.of(2, 5)));
      var first = admin().progress().draws.getFirst();
      change("POST", "/draws/bonus", null);
      assertThat(admin().progress().draws.getLast().excluded).containsExactlyInAnyOrder(2L, 5L);
      change("PUT", "/draws/2/excluded", Map.of("participantIds", List.of(5)));
      change("POST", "/draws/2/return", null);
      var resumed = admin().progress().draws.getFirst();
      assertThat(resumed.excluded).containsExactly(5L);
      assertThat(resumed.setupVersion).isGreaterThan(first.setupVersion);
      assertThat(display().data()).containsEntry("count", first.members.size() - 1).containsEntry("courseIndex", 4);
      rejected("/draws/1/start", "POST", Map.of("displayId", UUID.randomUUID(), "setupVersion", first.setupVersion), 409);
      change("POST", "/draws/test?game=GATE", null);
      assertThat(admin().progress().collapseTest.excluded).containsExactly(5L);
      change("PUT", "/draws/3/excluded", Map.of("participantIds", List.of(1, 5)));
      change("POST", "/draws/3/return", null);
      assertThat(admin().progress().draws.getFirst().excluded).containsExactlyInAnyOrder(1L, 5L);
      change("PUT", "/draws/1/excluded", Map.of("participantIds", List.of(5)));
      assertThat(admin().progress().draws.getFirst().excluded).containsExactly(5L);
      change("PUT", "/draws/1/winner", Map.of("participantId", 2));
      change("PATCH", "/participants/5", Map.of("attendance", "ABSENT"));
      navigate(Scene.DRAW_5, null, false);
      assertThat(admin().progress().draws.getLast().excluded).isEmpty();
      assertThat(display().data()).containsEntry("count", first.members.size() - 1);
      change("PUT", "/draws/4/excluded", Map.of("participantIds", List.of(2)));
      change("PATCH", "/participants/5", Map.of("attendance", "CONFIRMED"));
      resetStep(Scene.DRAW_5);
      assertThat(admin().progress().draws.getLast().excluded).containsExactlyInAnyOrder(2L, 5L);
      navigate(Scene.DRAW_1, null, false);
      var saved = admin().progress().draws.getFirst();
      assertThat(saved.winner).isEqualTo(2L);
      assertThat(saved.excluded).containsExactly(5L);
      change("PUT", "/draws/1/winner", Collections.singletonMap("participantId", null));
      assertThat(admin().progress().draws.getFirst().excluded).containsExactlyInAnyOrder(2L, 5L);
      change("PUT", "/draws/1/excluded", Map.of("participantIds", List.of()));
      navigate(Scene.DRAW_5, null, false);
      assertThat(admin().progress().draws.getLast().excluded).isEmpty();
    } finally {
      app.close();
    }
  }

  @Test
  void linkedDrawsSaveOnceAndReturnToRegularSlotsEvenAfterReboot() {
    boot();
    try {
      navigate(Scene.DRAW_1, null, false);
      for (int index : List.of(-1, 6, 11)) {
        rejected("/draws/1/course", "PUT", Map.of("courseIndex", index), 400);
      }
      for (int index : List.of(4, 5, 7, 8, 9, 10)) {
        change("PUT", "/draws/1/course", Map.of("courseIndex", index));
        assertThat(display().data()).containsEntry("courseIndex", index);
      }
      change("PUT", "/draws/1/course", Map.of("courseIndex", 0));
      change("PUT", "/draws/1/winner", Map.of("participantId", 1));
      assertThat(admin().allowedActions()).doesNotContain(Action.NEXT);
      var first = display();
      change("POST", "/draws/bonus", null);
      change("PUT", "/draws/2/course", Map.of("courseIndex", 6));
      change("PUT", "/draws/2/excluded", Map.of("participantIds", List.of(2)));
      var owner = UUID.randomUUID();
      rejected("/draws/2/start", "POST", Map.of("displayId", owner, "setupVersion", 1), 409);
      change("POST", "/draws/2/start", Map.of("displayId", owner, "setupVersion", 2));
      var run = admin().progress().draws.getLast().runId;
      assertThat(admin().scoreboard().canAnnounce()).isFalse();
      change("POST", "/extra-points", Map.of("teams", List.of(3), "points", 5));
      assertThat(admin().progress().draws.getLast().runId).isEqualTo(run);
      assertThat(display().board()).doesNotContainKey("pointsNotice");
      rejected("/draws/2/return", "POST", null, 409);
      rejected("/draws/2/winner", "PUT", Map.of("participantId", 1), 409);
      rejected("/draws/2/excluded", "PUT", Map.of("participantIds", List.of()), 409);
      String result = "/api/display/draws/2/result";
      var body = new HashMap<String,Object>();
      body.put("runId", run);
      body.put("displayId", owner);
      body.put("participantId", 1);
      change("POST", "/draws/2/abort", Map.of("runId", run));
      change("POST", "/draws/2/start", Map.of("displayId", owner, "setupVersion", 3));
      assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(409);
      body.put("runId", admin().progress().draws.getLast().runId);
      body.put("displayId", UUID.randomUUID());
      assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(409);
      body.put("displayId", owner);
      body.put("participantId", 2);
      assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(400);
      body.put("participantId", 1);
      for (int i = 0; i < 2; i++)
        assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(200);
      assertThat(admin().revision()).isEqualTo(++rev);
      assertThat(display().data()).containsKey("winner").doesNotContainKeys("entries", "url");
      change("PUT", "/draws/2/winner", Map.of("participantId", 3));
      assertThat(request(result, "PUT", body, operator, null).statusCode()).isEqualTo(409);
      app.close();
      boot();
      assertThat(admin().progress().activeBonusId).isEqualTo(2);
      assertThat(admin().progress().draws.getLast().winner).isEqualTo(3);
      change("POST", "/draws/bonus", null);
      assertThat(display().data()).containsEntry("bonusNo", 2);
      assertThat(admin().progress().draws.getLast().excluded).containsExactly(2L);
      change("PUT", "/draws/3/winner", Map.of("participantId", 1));
      change("POST", "/draws/3/return", null);
      assertThat(display()).isEqualTo(first);
      change("POST", "/draws", null);
      assertThat(display().data()).containsEntry("slot", 2);
      assertThat(admin().progress().draws.getLast().excluded).containsExactly(2L);
      rejected("/draws/4/winner", "PUT", Map.of("participantId", 2), 400);
      change("PUT", "/draws/4/excluded", Map.of("participantIds", List.of()));
      change("PUT", "/draws/4/winner", Map.of("participantId", 2));
      rejected("/draws", "POST", null, 409);
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.VOTE_3);
    } finally {
      app.close();
    }
  }

  private List<Map<String, Object>> teamCounts(int attempts, Integer... successes) {
    var rows = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < 4; i++) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("teamNo", i + 1);
      row.put("attemptCount", attempts);
      row.put("attemptSource", "MANUAL");
      row.put("successCount", successes.length > i ? successes[i] : null);
      rows.add(row);
    }
    return rows;
  }

  private void platform(String operation, int n, List<Map<String, Object>> rows) {
    change("PUT", "/platform/rounds/" + n, Map.of("operation", operation, "teams", rows));
  }

  private void runTogether(java.util.function.IntConsumer task, int count) {
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var gate = new CountDownLatch(1);
      var jobs =
          IntStream.range(0, count)
              .mapToObj(
                  i ->
                      pool.submit(
                          () -> {
                            gate.await();
                            task.accept(i);
                            return null;
                          }))
              .toList();
      gate.countDown();
      for (var job : jobs) job.get(20, TimeUnit.SECONDS);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private void firstChoice() {
    flow(Action.NEXT);
    flow(Action.NEXT);
    flow(Action.OPEN_PROMPT);
    flow(Action.CLOSE_PROMPT);
    flow(Action.REVEAL);
    flow(Action.NEXT);
    flow(Action.CONFIRM_VOTERS);
    flow(Action.OPEN_PROMPT);
  }

  @Test
  void voteTallyUsesOnlyIncludedAnswersAndOnlyARealTieCanRequestARevote() {
    boot();
    try {
      firstChoice();
      var id = admin().activePromptId();
      assertThat(admin().allowedActions()).doesNotContain(Action.CLOSE_PROMPT, Action.REVOTE);
      assertThat(
              request("/api/admin/flow", "POST", Map.of("action", "CLOSE_PROMPT"), operator, rev)
                  .statusCode())
          .isEqualTo(400);
      assertThat(admin().phase()).isEqualTo("OPEN");
      players.add(login("play", Map.of("phone", "01000000001")));
      players.add(login("play", Map.of("phone", "01000000002")));
      change("PUT", "/votes/excluded/1", Map.of("excluded", true));
      assertThat(answer(0, id, "A").statusCode()).isEqualTo(200);
      assertThat(admin().participants().getFirst().answer().optionId()).isEqualTo("A");
      assertThat(admin().allowedActions()).doesNotContain(Action.CLOSE_PROMPT);
      assertThat(answer(1, id, "B").statusCode()).isEqualTo(200);
      assertThat(admin().allowedActions()).contains(Action.CLOSE_PROMPT);
      flow(Action.CLOSE_PROMPT);
      assertThat(admin().prompt().result().counts()).containsEntry("A", 0).containsEntry("B", 1);
      change("PUT", "/votes/excluded/2", Map.of("excluded", true));
      assertThat(admin().phase()).isEqualTo("OPEN");
      assertThat(admin().activePromptId()).isEqualTo(id);
      change("PUT", "/votes/excluded/1", Map.of("excluded", false));
      flow(Action.CLOSE_PROMPT);
      change("PUT", "/votes/excluded/2", Map.of("excluded", false));
      assertThat(admin().prompt().result().tied()).isTrue();
      assertThat(display().data()).doesNotContainKey("result");
      flow(Action.REVEAL);
      assertThat(admin().allowedActions()).containsExactly(Action.REVOTE);
      flow(Action.REVOTE);
      assertThat(admin().activePromptId()).isNotEqualTo(id);
      change("PUT", "/votes/excluded/1", Map.of("excluded", true));
      assertThat(answer(1, admin().activePromptId(), "B").statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(admin().allowedActions()).containsExactly(Action.NEXT);
      var result = display();
      flow(Action.NEXT);
      assertThat(admin().progress().exclusions).containsExactly(1L);
      int previous = admin().progress().completedScenes.size() - 1;
      change("PUT", "/screen-review", Map.of("index", previous));
      assertThat(display()).isEqualTo(result);
      assertThat(admin().scene()).isEqualTo(Scene.VOTE_2);
      assertThat(admin().allowedActions()).isEmpty();
      Map<String, Object> live = new HashMap<>();
      live.put("index", null);
      change("PUT", "/screen-review", live);
      assertThat(display().scene()).isEqualTo(Scene.VOTE_2);
    } finally {
      app.close();
    }
  }

  @Test
  void legacyQuizVoteKeepsTheBallotAndSubmittedVotesWhenItsLabelsChange() {
    boot();
    try {
      navigate(Scene.VOTE_3, null, false);
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      var id = admin().activePromptId();
      players.add(login("play", Map.of("phone", "01000000001")));
      assertThat(answer(0, id, "A").statusCode()).isEqualTo(200);
      var db = app.getBean(JdbcTemplate.class);
      for (var column : List.of("config_json", "display_json")) {
        db.update("UPDATE event_state SET " + column + "=REPLACE(REPLACE(" + column
            + ",'나눔','굴뚝'),'중심','양말') WHERE id=1");
      }
      db.update("UPDATE prompt_run SET options_json=? WHERE id=?", json.writeValueAsString(
          new PromptRun.Content("어느 쪽을 선택하시겠어요?", List.of(
              new EventConfig.Option("A", "굴뚝"), new EventConfig.Option("B", "양말")))), id);
      app.close();
      boot();
      assertThat(admin().activePromptId()).isEqualTo(id);
      assertThat(admin().prompt().content().options()).extracting(EventConfig.Option::label)
          .containsExactly("나눔", "중심");
      assertThat(display().data().get("options").toString()).contains("나눔", "중심");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(admin().prompt().result().counts()).containsEntry("A", 1);
      assertThat(admin().progress().votes).containsEntry("VOTE_3", "나눔");
      assertThat(display().data()).containsEntry("method", "MEAN");
    } finally {
      app.close();
    }
  }

  @Test
  void reopeningLegacyEmptyVotePreservesItsIdAndPastAnswersOnRestart() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      flow(Action.NEXT);
      flow(Action.NEXT);
      flow(Action.OPEN_PROMPT);
      var practice = admin().activePromptId();
      answer(0, practice, "O");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      flow(Action.NEXT);
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      var id = admin().activePromptId();
      var db = app.getBean(JdbcTemplate.class);
      var progress = admin().progress();
      progress.phase = "TIED";
      progress.completedScenes.clear();
      db.update(
          "UPDATE event_state SET progress_json=? WHERE id=1", json.writeValueAsString(progress));
      db.update(
          "UPDATE prompt_run SET status='REVEALED', result_json=? WHERE id=?",
          json.writeValueAsString(
              new PromptRun.Result(Map.of("A", 0, "B", 0), null, null, null, true)),
          id);
      app.close();
      boot();
      assertThat(admin().activePromptId()).isEqualTo(id);
      assertThat(admin().phase()).isEqualTo("OPEN");
      assertThat(admin().prompt().attempt()).isEqualTo(1);
      assertThat(display().data()).doesNotContainKey("result");
      assertThat(admin().progress().completedScenes)
          .extracting(ShowState.PublicScene::scene)
          .containsExactly(Scene.LOBBY, Scene.PRACTICE);
      assertThat(
              app.getBean(JdbcTemplate.class)
                  .queryForObject(
                      "SELECT COUNT(*) FROM answer WHERE prompt_id=?", Integer.class, practice))
          .isEqualTo(1);
      players.set(0, login("play", Map.of("phone", "01000000001")));
      assertThat(answer(0, id, "A").statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.VOTE_2);
    } finally {
      if (app != null) app.close();
    }
  }

  private String readAdmissionQr() throws Exception {
    return readQr("/api/display/qr");
  }

  private String readQr(String path) throws Exception {
    var response =
        http.send(
            HttpRequest.newBuilder(URI.create(base + path))
                .header("Cookie", operator)
                .build(),
            HttpResponse.BodyHandlers.ofByteArray());
    assertThat(response.statusCode()).isEqualTo(200);
    var png = ImageIO.read(new ByteArrayInputStream(response.body()));
    int w = png.getWidth(), h = png.getHeight();
    var pixels = new RGBLuminanceSource(w, h, png.getRGB(0, 0, w, h, null, 0, w));
    return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(pixels))).getText();
  }

  @Test
  void quizScriptOnlyShowsTheCurrentCueAndRevealedExplanation() throws Exception {
    var dir = Files.createDirectory(temporary.resolve("rehearsal"));
    var mapper = JsonMapper.builder().build();
    try (var in = getClass().getResourceAsStream("/rehearsal/event.json")) {
      var config = mapper.readTree(in).asObject();
      var notes = config.putObject("quizNotes");
      notes.putObject("Q01").put("cue", "첫 안내").put("explanation", "첫 해설").put("after", "마무리");
      notes.putObject("Q02").put("explanation", "다음 해설");
      Files.writeString(dir.resolve("event.json"), mapper.writeValueAsString(config));
    }
    boot();
    try {
      var host = operator;
      var path = "/api/mc/state";
      var phone = login("play", Map.of("phone", "01000000001"));
      navigate(Scene.QUIZ, null, false);
      startGame();
      flow(Action.OPEN_PROMPT);
      var first = admin().activePromptId();
      assertThat(request(path, "GET", null, host, null).body())
          .contains("첫 안내").doesNotContain("첫 해설", "다음 해설", "마무리", "correct");
      assertThat(request("/api/play/state", "GET", null, phone, null).body())
          .doesNotContain("첫 안내", "첫 해설", "마무리");
      assertThat(json.writeValueAsString(display())).doesNotContain("첫 안내", "첫 해설");
      flow(Action.CLOSE_PROMPT);
      assertThat(request(path, "GET", null, host, null).body()).doesNotContain("첫 해설", "마무리");
      flow(Action.REVEAL);
      assertThat(request(path, "GET", null, host, null).body())
          .contains("첫 해설", "마무리", "correct").doesNotContain("다음 해설");
      assertThat(json.writeValueAsString(display())).doesNotContain("첫 안내", "첫 해설", "마무리");
      flow(Action.OPEN_PROMPT);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(request(path, "GET", null, host, null).body()).contains("다음 해설").doesNotContain("첫 해설");
      change("PUT", "/quiz/prompts/" + first + "/key", Map.of("correctId", "X"));
      change("POST", "/quiz/prompts/" + first + "/publish", null);
      var fixed = request(path, "GET", null, host, null).body();
      assertThat(json.readTree(fixed).get("correct").asString()).isEqualTo("X");
      assertThat(fixed).doesNotContain("첫 해설", "다음 해설", "마무리");
    } finally {
      app.close();
    }
  }

  @Test
  void scriptInvitationOnlyGrantsLiveCues() throws Exception {
    boot();
    try {
      change("PUT", "/join-url", Map.of("url", "https://first.example/play"));
      var uri = URI.create(readQr("/api/admin/mc-qr"));
      assertThat(uri.getPath()).isEqualTo("/mc");
      assertThat(uri.getHost()).isEqualTo("first.example");
      assertThat(uri.getFragment()).isNotEmpty().isNotEqualTo("test-show");
      var player = login("play", Map.of("phone", "01000000001"));
      assertThat(request("/api/mc/state", "GET", null, player, null).statusCode()).isEqualTo(401);
      assertThat(request("/api/mc/session", "POST", Map.of("code", "invalid"), null, null)
          .statusCode()).isEqualTo(401);
      var host = login("mc", Map.of("code", uri.getFragment()));
      assertThat(request("/api/admin/state", "GET", null, host, null).statusCode()).isEqualTo(401);
      assertThat(request("/api/display/state", "GET", null, host, null).statusCode()).isEqualTo(401);
      assertThat(request("/api/admin/flow", "POST", Map.of("action", "NEXT"), host, rev)
          .statusCode()).isEqualTo(401);
      flow(Action.NEXT);
      var check = request("/api/mc/state", "GET", null, host, null);
      assertThat(check.statusCode()).isEqualTo(200);
      assertThat(check.body()).contains("ATTENDANCE", "entered")
          .doesNotContain("name", "phone", "firstLoginAt", "participants", "quizItems", "correct");
      flow(Action.NEXT);
      flow(Action.OPEN_PROMPT);
      assertThat(request("/api/mc/state", "GET", null, host, null).body())
          .contains("PRACTICE", "options").doesNotContain("correct");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(request("/api/mc/state", "GET", null, host, null).body()).contains("correct");
      assertThat(readAdmissionQr()).isEqualTo("https://first.example/play");

      change("PUT", "/join-url", Map.of("url", "https://second.example/"));
      assertThat(readAdmissionQr()).isEqualTo("https://second.example/play");
      var newScript = URI.create(readQr("/api/admin/mc-qr?u=https%3A%2F%2Fsecond.example%2Fplay"));
      assertThat(newScript.getHost()).isEqualTo("second.example");
      assertThat(newScript.getPath()).isEqualTo("/mc");
      assertThat(newScript.getFragment()).isEqualTo(uri.getFragment());
      assertThat(admin().phase()).isEqualTo("REVEALED");
      change("PUT", "/join-url", Map.of("url", ""));
      assertThat(request("/api/admin/mc-qr", "GET", null, operator, null).statusCode()).isEqualTo(404);
    } finally {
      app.close();
    }
  }

  @Test
  void phonesUseTheJoinAddressAndTheProjectorKeepsTheLatestQrAcrossScenes() throws Exception {
    boot();
    try {
      for (var path :
          List.of(
              "/play",
              "/admin",
              "/api/admin/state",
              "/display",
              "/api/display/qr",
              "/api/operator/session")) {
        var response =
            http.send(
                HttpRequest.newBuilder(URI.create(base + path))
                    .header("CF-Connecting-IP", "192.0.2.1")
                    .header("Cookie", operator)
                    .method(
                        path.equals("/api/operator/session") ? "POST" : "GET",
                        HttpRequest.BodyPublishers.noBody())
                    .build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).as(path).isEqualTo(path.equals("/play") ? 200 : 404);
      }
      change("PUT", "/join-url", Map.of("url", "https://first.example/"));
      assertThat(readAdmissionQr()).isEqualTo("https://first.example/play");
      change("POST", "/display/qr-toggle", null);
      assertThat(admin().qrLarge()).isTrue();
      firstChoice();
      assertThat(admin().qrLarge()).isFalse();
      assertThat(display().qrUrl()).isEqualTo("https://first.example/play");
      change("PUT", "/screen-review", Map.of("index", 0));
      change("PUT", "/join-url", Map.of("url", "https://next.example/path?unused=1"));
      assertThat(display().scene()).isEqualTo(Scene.LOBBY);
      assertThat(readAdmissionQr()).isEqualTo("https://next.example/play");
      assertThat(display().qrUrl()).isEqualTo("https://next.example/play");
      change("PUT", "/join-url", Map.of("url", ""));
      assertThat(display().qrUrl()).isNull();
      assertThat(request("/api/display/qr", "GET", null, operator, null).statusCode())
          .isEqualTo(404);
    } finally {
      app.close();
    }
  }

  @Test
  void closeAndDuplicateRequestsSerializeOnThePrompt() {
    boot();
    try {
      for (int i = 1; i <= 16; i++)
        players.add(login("play", Map.of("phone", "0100000%04d".formatted(i))));
      flow(Action.NEXT);
      flow(Action.NEXT);
      flow(Action.OPEN_PROMPT);
      long id = admin().activePromptId();
      runTogether(
          i -> assertThat(answer(0, id, i % 2 == 0 ? "O" : "X").statusCode()).isEqualTo(200), 12);
      var accepted = java.util.concurrent.ConcurrentHashMap.<Long>newKeySet();
      accepted.add(1L);
      runTogether(
          i -> {
            if (i == 15) {
              flow(Action.CLOSE_PROMPT);
              return;
            }
            int status = answer(i, id, "O").statusCode();
            assertThat(status).isIn(200, 409);
            if (status == 200) accepted.add((long) i + 1);
          },
          16);
      var db = app.getBean(JdbcTemplate.class);
      var stored =
          db.queryForList(
              "SELECT participant_id FROM answer WHERE prompt_id=? ORDER BY accepted_seq",
              Long.class,
              id);
      assertThat(stored).hasSameSizeAs(accepted).containsExactlyInAnyOrderElementsOf(accepted);
      assertThat(
              db.queryForList(
                  "SELECT accepted_seq FROM answer WHERE prompt_id=? ORDER BY accepted_seq",
                  Long.class,
                  id))
          .containsExactlyElementsOf(
              java.util.stream.LongStream.rangeClosed(1, stored.size()).boxed().toList());
      assertThat(answer(15, id, "O").statusCode()).isEqualTo(409);
      assertThat(answer(0, id, "O").statusCode()).isEqualTo(200);
    } finally {
      app.close();
    }
  }

  @Test
  void reviewAfterJumpShowsTheLastProjectorSceneAndKeepsPracticeLive() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      navigate(Scene.SILENT_ORDER, 1, false);
      var prior = display();
      navigate(Scene.PRACTICE, null, false);
      flow(Action.OPEN_PROMPT);
      var practice = display();
      var live = admin();
      int index = live.progress().completedScenes.size() - 1;
      change("PUT", "/screen-review", Map.of("index", index));
      assertThat(display()).isEqualTo(prior);
      assertThat(admin().scene()).isEqualTo(Scene.PRACTICE);
      assertThat(admin().activePromptId()).isEqualTo(live.activePromptId());
      assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen())
          .isEqualTo("ANSWER");
      assertThat(answer(0, live.activePromptId(), live.prompt().correctId()).statusCode())
          .isEqualTo(200);
      change("PUT", "/screen-review", Collections.singletonMap("index", null));
      assertThat(display()).isEqualTo(practice);
      assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen())
          .isEqualTo("SUBMITTED");
    } finally {
      app.close();
    }
  }

  @Test
  void restartingEachCompletedPracticeOrVoteReopensOnlyThatPromptForTheSamePhone() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      var steps = List.of(Scene.PRACTICE, Scene.VOTE_1, Scene.VOTE_2, Scene.VOTE_3);
      var original = new EnumMap<Scene, Long>(Scene.class);
      for (Scene step : steps) {
        navigate(step, null, false);
        if (step.vote()) flow(Action.CONFIRM_VOTERS);
        flow(Action.OPEN_PROMPT);
        long id = admin().activePromptId();
        original.put(step, id);
        if (step.vote()) change("PUT", "/votes/excluded/2", Map.of("excluded", true));
        assertThat(answer(0, id, step.vote() ? "A" : "O").statusCode()).isEqualTo(200);
        flow(Action.CLOSE_PROMPT);
        flow(Action.REVEAL);
      }
      navigate(Scene.SILENT_ORDER, null, false);
      for (Scene step : steps) {
        navigate(step, null, false);
        var saved = admin();
        assertThat(saved.activePromptId()).isEqualTo(original.get(step));
        assertThat(saved.phase()).isEqualTo("REVEALED");
        assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen())
            .isEqualTo("WAIT");
        var otherVotes = new LinkedHashMap<>(saved.progress().votes);
        otherVotes.remove(step.name());
        navigate(step, null, true);
        if (step.vote()) {
          assertThat(admin().activePromptId()).isNull();
          assertThat(admin().allowedActions()).containsExactly(Action.CONFIRM_VOTERS);
          flow(Action.CONFIRM_VOTERS);
          flow(Action.OPEN_PROMPT);
        }
        var retry = admin();
        var phone = read("/api/play/state", players.getFirst(), PlayStateResponse.class);
        assertThat(phone.screen()).isEqualTo("ANSWER");
        assertThat(phone.prompt().scene()).isEqualTo(step);
        assertThat(phone.prompt().number()).isNull();
        assertThat(phone.prompt().text()).isEqualTo(step.vote() ? retry.prompt().content().text() : null);
        assertThat(phone.prompt().options()).isEqualTo(retry.prompt().content().options());
        assertThat(phone.prompt().id())
            .isEqualTo(retry.activePromptId())
            .isNotEqualTo(original.get(step));
        assertThat(retry.prompt().lastSeq()).isZero();
        assertThat(retry.progress().votes).isEqualTo(otherVotes);
        assertThat(retry.progress().exclusions).containsExactly(2L);
        assertThat(retry.progress().completedScenes)
            .noneMatch(previous -> previous.scene() == step);
        assertThat(display().phase()).isEqualTo("OPEN");
        assertThat(display().data())
            .containsKeys("options", "text")
            .doesNotContainKeys("result", "leaders");
        if (step == Scene.VOTE_3) assertThat(retry.progress().quizMethod).isNull();
        assertThat(answer(0, retry.activePromptId(), step.vote() ? "B" : "X").statusCode())
            .isEqualTo(200);
        flow(Action.CLOSE_PROMPT);
        flow(Action.REVEAL);
        assertThat(admin().prompt().result().counts())
            .containsEntry(step.vote() ? "B" : "X", 1)
            .containsEntry(step.vote() ? "A" : "O", 0);
        flow(Action.NEXT);
        if (step == Scene.VOTE_2) {
          assertThat(display().phase()).isEqualTo("ELECTION");
          assertThat(display().data()).containsEntry("role", "조장");
          appointOfficers();
          flow(Action.NEXT);
        }
        assertThat(admin().scene()).isEqualTo(Scene.values()[step.ordinal() + 1]);
      }
      app.close();
      boot();
      for (Scene step : steps) {
        navigate(step, null, false);
        assertThat(admin().prompt().attempt()).isEqualTo(step.vote() ? 1 : 2);
        assertThat(admin().progress().exclusions).containsExactly(2L);
        assertThat(admin().prompt().result().counts()).containsEntry(step.vote() ? "B" : "X", 1);
      }
    } finally {
      app.close();
    }
  }

  @Test
  void eventTestUsesSeparateDatabaseAndAcceptsAll46PhonesAtOnce() throws Exception {
    Path dir = Files.createDirectory(temporary.resolve("event-test"));
    try (var template = getClass().getResourceAsStream("/rehearsal/event.json")) {
      Files.copy(template, dir.resolve("event.json"));
    }
    var roster = IntStream.rangeClosed(1, 46).mapToObj(i -> Map.of(
        "name", "가상 " + i, "teamNo", (i - 1) % 4 + 1,
        "phone", "0100000%04d".formatted(i))).toList();
    Files.writeString(dir.resolve("roster.json"), JsonMapper.builder().build().writeValueAsString(roster));
    boot("event-test");
    try {
      assertThat(admin().participants()).hasSize(46);
      for (var person : roster) players.add(login("play", Map.of("phone", person.get("phone"))));
      flow(Action.NEXT);
      flow(Action.NEXT);
      flow(Action.OPEN_PROMPT);
      var id = admin().activePromptId();
      var elapsed = new long[players.size()];
      runTogether(i -> {
        long start = System.nanoTime();
        assertThat(answer(i, id, "O").statusCode()).isEqualTo(200);
        elapsed[i] = (System.nanoTime() - start) / 1_000_000;
      }, players.size());
      Arrays.sort(elapsed);
      System.out.printf("46 sessions, simultaneous submission p95 %d ms%n", elapsed[43]);
      assertThat(admin().participants()).allMatch(AdminStateResponse.PersonStatus::submitted);
      assertThat(app.getBean(JdbcTemplate.class).queryForObject(
          "SELECT COUNT(DISTINCT accepted_seq) FROM answer WHERE prompt_id=?", Integer.class, id))
          .isEqualTo(46);
      change("POST", "/reset-all", Map.of("confirmed", true));
      assertThat(admin().participants()).hasSize(46).noneMatch(AdminStateResponse.PersonStatus::submitted);
      assertThat(temporary.resolve("event")).doesNotExist();
    } finally {
      app.close();
    }
  }

  @Test
  void eventFolderRestoresRosterQuizAndScoresWithoutReimportingJson() throws Exception {
    Path dir = Files.createDirectory(temporary.resolve("event"));
    try (var template = getClass().getResourceAsStream("/rehearsal/event.json")) {
      Files.copy(template, dir.resolve("event.json"));
    }
    Path roster = dir.resolve("roster.json");
    Files.writeString(
        roster,
        """
        [
          {"name":"가상 1","teamNo":1,"phone":"01000000001"},
          {"name":"가상 2","teamNo":2,"phone":"01000000002"},
          {"name":"가상 3","teamNo":3,"phone":"01000000003"},
          {"name":"가상 4","teamNo":4,"phone":"01000000004"}
        ]
        """);
    boot("event");
    try {
      assertThat(admin().sampleQuiz()).isTrue();
      players.add(login("play", Map.of("phone", "01000000001")));
      navigate(Scene.QUIZ, 1, false);
      startGame();
      flow(Action.OPEN_PROMPT);
      var question = admin().prompt();
      assertThat(answer(0, question.id(), question.correctId()).statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      var saved = admin();
      var screen = display();
      assertThat(saved.progress().quizTotals.get(1L)).isEqualTo(100);
      app.close();
      assertThat(dir.resolve("stephens.mv.db")).isRegularFile();
      Files.writeString(roster, "[]");
      Files.delete(dir.resolve("event.json"));
      boot("event");
      var restored = admin();
      assertThat(restored.sampleQuiz()).isTrue();
      assertThat(restored.participants()).hasSize(4);
      assertThat(restored.participants().getFirst().answer())
          .isEqualTo(saved.participants().getFirst().answer());
      assertThat(restored.activePromptId()).isEqualTo(question.id());
      assertThat(restored.progress().quizTotals).isEqualTo(saved.progress().quizTotals);
      assertThat(display()).isEqualTo(screen);
    } finally {
      app.close();
    }
  }

  @Test
  void platformPrefillsOnlyTheAdminDraftUntilResultsArePublished() {
    boot();
    try {
      navigate(Scene.PLATFORM, 1, false);
      startGame();
      var attempts = teamCounts(7);
      attempts.get(1).put("attemptCount", 5);
      attempts.get(3).put("attemptCount", 0);
      platform("CONFIRM_ATTEMPTS", 1, attempts);
      var first = admin().platform().getFirst();
      assertThat(first.draft.teams.values()).extracting(OfflineRound.TeamCount::successCount)
          .containsExactly(7, 5, 7, 0);
      assertThat(first.confirmed.teams.values()).allMatch(row -> row.successCount() == null);
      var projection = display();
      assertThat(projection.phase()).isEqualTo("ATTEMPTS_SHOWN");
      var edits = teamCounts(7, 6, 5, 7, 0);
      edits.get(1).put("attemptCount", 5);
      edits.get(3).put("attemptCount", 0);
      platform("SAVE_DRAFT", 1, edits);
      assertThat(display()).isEqualTo(projection);
      edits.get(1).put("attemptCount", 4);
      platform("CONFIRM_ATTEMPTS", 1, edits);
      first = admin().platform().getFirst();
      assertThat(first.draft.teams.values()).extracting(OfflineRound.TeamCount::successCount)
          .containsExactly(6, 4, 7, 0);
      assertThat(first.confirmed.teams.values()).allMatch(row -> row.successCount() == null);
      edits.get(1).put("successCount", 4);
      playMinute();
      platform("CONFIRM_RESULTS", 1, edits);
      assertThat(display().phase()).isEqualTo("RESULTS_SHOWN");
      assertThat(admin().platform().get(1).draft.teams.values()).extracting(OfflineRound.TeamCount::attemptCount)
          .containsExactly(6, 4, 7, 0);
    } finally {
      app.close();
    }
  }

  @Test
  void navigatingBetweenGamesResumesPromptsAndRestartsOnlyOneRound() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      navigate(Scene.PLATFORM, 1, false);
      startGame();
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(7));
      navigate(Scene.SILENT_ORDER, 2, false);
      assertThat(admin().phase()).isEqualTo("SETUP");
      change(
          "PUT",
          "/order/chances",
          Map.of(
              "choices",
              Map.of("1", "AUTHORITY", "2", "AUTHORITY", "3", "AUTHORITY", "4", "AUTHORITY")));
      startGame();
      assertThat(admin().activeRoundNo()).isEqualTo(2);
      assertThat(admin().quizLockedAt()).isNull();
      navigate(Scene.VOTE_2, null, false);
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      long original = admin().activePromptId();
      assertThat(answer(0, original, "B").statusCode()).isEqualTo(200);
      change("PUT", "/votes/excluded/2", Map.of("excluded", true));
      navigate(Scene.PLATFORM, null, false);
      assertThat(display().phase()).isEqualTo("ATTEMPTS_SHOWN");
      assertThat(display().data()).containsKey("teams");
      assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen())
          .isEqualTo("WAIT");
      playMinute();
      platform("CONFIRM_RESULTS", 1, teamCounts(7, 7, 6, 5, 4));
      flow(Action.NEXT);
      platform("CONFIRM_ATTEMPTS", 2, teamCounts(5));
      playMinute();
      platform("CONFIRM_RESULTS", 2, teamCounts(5, 5, 4, 3, 2));
      navigate(Scene.VOTE_2, null, false);
      assertThat(admin().activePromptId()).isEqualTo(original);
      assertThat(admin().progress().exclusions).containsExactly(2L);
      assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen())
          .isEqualTo("SUBMITTED");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      navigate(Scene.VOTE_2, null, true);
      assertThat(admin().phase()).isEqualTo("READY");
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      assertThat(admin().activePromptId()).isNotEqualTo(original);
      assertThat(admin().progress().exclusions).containsExactly(2L);
      assertThat(admin().progress().votes).doesNotContainKey("VOTE_2");
      assertThat(admin().prompt().lastSeq()).isZero();
      assertThat(answer(0, admin().activePromptId(), "A").statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      flow(Action.NEXT);
      assertThat(display().phase()).isEqualTo("ELECTION");
      appointOfficers();
      flow(Action.NEXT);
      assertThat(admin().activeRoundNo()).isEqualTo(2);
      assertThat(admin().phase()).isEqualTo("RESULTS_SHOWN");
      flow(Action.END_GAME);
      resolve("1");
      navigate(Scene.PLATFORM, 1, true);
      assertThat(admin().progress().dirty).contains("1");
      assertThat(admin().progress().completedScenes).noneMatch(old -> old.scene() == Scene.RESULT_1);
      assertThat(admin().platform().getFirst().confirmed).isNull();
      assertThat(admin().platform().get(1).confirmed.teams.get(1).successCount()).isEqualTo(5);
      assertThat(display().data()).doesNotContainKey("teams");
      navigate(Scene.DRAW_1, null, false);
      change("PUT", "/draws/1/winner", Map.of("participantId", 1));
      navigate(Scene.DRAW_3, null, false);
      navigate(Scene.DRAW_1, null, false);
      assertThat(display().data()).containsEntry("drawId", 1).containsKey("winner");
      assertThat(admin().progress().draws).hasSize(2);
      navigate(Scene.FINAL, null, false);
      assertThat(display().data()).doesNotContainKey("rows");
      assertThat(
              request(
                      "/api/admin/navigation",
                      "POST",
                      Map.of("scene", "PLATFORM", "number", 0),
                      operator,
                      rev)
                  .statusCode())
          .isEqualTo(400);
    } finally {
      if (app != null) app.close();
    }
  }

  @Test
  void endingTheQuizIncludesTheOpenQuestionAndCanBeResumedOrReset() {
    boot();
    try {
      for (int i = 1; i <= 3; i++) players.add(login("play",Map.of("phone","0100000%04d".formatted(i))));
      navigate(Scene.VOTE_3,null,false);
      vote("A");
      startGame();
      rejected("/flow", "POST", Map.of("action","END_GAME"),409);
      flow(Action.OPEN_PROMPT);
      var first = admin().prompt();
      assertThat(answer(0,first.id(),first.correctId()).statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      assertThat(admin().allowedActions()).contains(Action.END_GAME,Action.REVEAL);
      flow(Action.REVEAL);
      assertThat(admin().allowedActions()).contains(Action.END_GAME,Action.OPEN_PROMPT);
      flow(Action.OPEN_PROMPT);
      var second = admin().prompt();
      assertThat(answer(1,second.id(),second.correctId()).statusCode()).isEqualTo(200);
      flow(Action.END_GAME);
      assertThat(answer(2,second.id(),second.correctId()).statusCode()).isNotEqualTo(200);
      assertThat(admin().scene()).isEqualTo(Scene.RESULT_2);
      assertThat(display().phase()).isEqualTo("INDIVIDUAL");
      assertThat(display().data()).containsEntry("questionCount",2);
      assertThat(admin().progress().quizTotals).containsEntry(1L,100).containsEntry(2L,100).containsEntry(3L,0);
      assertThat(admin().quiz()).hasSize(2).allMatch(q -> "REVEALED".equals(q.status()));
      resolve("2");
      assertThat(display().data()).containsEntry("questionCount",2).containsEntry("method","MEAN");
      app.close();
      boot();
      assertThat(admin().progress().gameEnds).containsEntry(2,2);
      assertThat(admin().standings()).containsKey("2");
      assertThat(display().data()).containsEntry("questionCount",2);
      navigate(Scene.QUIZ,1,false);
      flow(Action.END_GAME);
      assertThat(admin().progress().quizTotals).containsEntry(1L,100).containsEntry(2L,0);
      assertThat(admin().quiz()).hasSize(2);
      resolve("2");
      assertThat(admin().progress().published.get("2").getFirst().teamNo()).isEqualTo(1);
      navigate(Scene.QUIZ,1,false);
      flow(Action.OPEN_PROMPT);
      assertThat(admin().activePromptId()).isEqualTo(second.id());
      assertThat(admin().progress().quizTotals).containsEntry(2L,100);
      flow(Action.OPEN_PROMPT);
      flow(Action.CLOSE_PROMPT);
      flow(Action.END_GAME);
      assertThat(display().data()).containsEntry("questionCount",3);
      resolve("2");
      navigate(Scene.QUIZ, 3, true);
      assertThat(admin().standings()).doesNotContainKey("2");
      flow(Action.END_GAME);
      assertThat(display().data()).containsEntry("questionCount", 3);
      resolve("2");
      flow(Action.NEXT);
      assertThat(display().phase()).isEqualTo("CUMULATIVE");
      assertThat(((Map<?, ?>) display().board().get("games")).keySet()).isEqualTo(Set.of("2"));
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_3);
      navigate(Scene.SILENT_ORDER, null, false);
      change("PUT", "/order/chances", Map.of("choices",
          Map.of("1", "AUTHORITY", "2", "AUTHORITY", "3", "AUTHORITY", "4", "AUTHORITY")));
      startGame();
      var frozen = admin().progress().quizTotals;
      navigate(Scene.QUIZ, 1, false);
      rejected("/flow", "POST", Map.of("action", "END_GAME"), 409);
      flow(Action.OPEN_PROMPT);
      flow(Action.OPEN_PROMPT);
      assertThat(admin().allowedActions()).containsExactly(Action.END_GAME);
      flow(Action.END_GAME);
      assertThat(admin().progress().gameEnds).containsEntry(2, 3);
      assertThat(admin().progress().quizTotals).isEqualTo(frozen);
      resetStep(Scene.QUIZ);
      assertThat(admin().progress().gameEnds).doesNotContainKey(2);
      assertThat(admin().progress().quizTotals).isEmpty();
      assertThat(admin().quiz()).isEmpty();
      assertThat(admin().standings()).doesNotContainKey("2");
    } finally {
      app.close();
    }
  }

  @Test
  void endingAfterJumpingBackDoesNotCountOrDeleteLaterConfirmedRounds() {
    boot();
    try {
      navigate(Scene.PLATFORM,null,false);
      startGame();
      for (int n = 1; n <= 2; n++) {
        platform("CONFIRM_ATTEMPTS",n,teamCounts(7));
        playMinute();
        platform("CONFIRM_RESULTS",n,teamCounts(7,7,6,5,4));
        if (n == 1) flow(Action.NEXT);
      }
      navigate(Scene.PLATFORM,1,false);
      flow(Action.END_GAME);
      resolve("1");
      var state = admin();
      assertThat(state.platform().get(1).scored()).isTrue();
      assertThat(state.progress().published.get("1").getFirst().score())
          .isEqualTo(7.0 * state.config().platformUnits().getFirst());
      navigate(Scene.PLATFORM,2,false);
      flow(Action.END_GAME);
      resolve("1");
      assertThat(admin().progress().published.get("1").getFirst().score())
          .isEqualTo(7.0 * (state.config().platformUnits().getFirst() + state.config().platformUnits().get(1)));
      navigate(Scene.PLATFORM, 1, false);
      flow(Action.END_GAME);
      navigate(Scene.PLATFORM, 1, true);
      assertThat(admin().allowedActions()).doesNotContain(Action.SKIP_ROUND, Action.END_GAME);
    } finally {
      app.close();
    }
  }

  @Test
  void jumpingAndRetryingAQuestionUsesOnlyTheLatestAttempt() {
    boot();
    try {
      players.add(login("play", Map.of("phone", "01000000001")));
      navigate(Scene.QUIZ, 3, false);
      startGame();
      flow(Action.OPEN_PROMPT);
      assertThat(display().data()).containsEntry("number", 3);
      var question = admin().prompt();
      assertThat(answer(0, question.id(), question.correctId()).statusCode()).isEqualTo(200);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(admin().progress().quizTotals.get(1L)).isEqualTo(100);
      navigate(Scene.QUIZ, 2, false);
      flow(Action.OPEN_PROMPT);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      flow(Action.OPEN_PROMPT);
      assertThat(admin().activePromptId()).isEqualTo(question.id());
      assertThat(admin().phase()).isEqualTo("REVEALED");
      navigate(Scene.QUIZ, 3, true);
      assertThat(admin().progress().quizTotals.get(1L)).isZero();
      long replacement = admin().activePromptId();
      assertThat(replacement).isNotEqualTo(question.id());
      assertThat(answer(0, replacement, question.correctId()).statusCode()).isEqualTo(200);
      navigate(Scene.VOTE_1, null, false);
      app.close();
      boot();
      navigate(Scene.QUIZ, null, false);
      assertThat(admin().activePromptId()).isEqualTo(replacement);
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(admin().quiz()).hasSize(2);
      assertThat(admin().progress().quizTotals.get(1L)).isEqualTo(100);
      assertThat(
              request(
                      "/api/admin/quiz/prompts/" + question.id() + "/key",
                      "PUT",
                      Map.of("correctId", question.correctId()),
                      operator,
                      rev)
                  .statusCode())
          .isEqualTo(409);
    } finally {
      if (app != null) app.close();
    }
  }

  @Test
  void silentOrderTeamSizeCanChangeUntilRevealWithoutResettingTheRound() {
    boot();
    try {
      var members = admin().participants().stream().map(row -> row.person().member()).toList();
      rev =
          app.getBean(ShowCommands.class)
              .change(
                  rev,
                  s -> {
                    s.scene = Scene.SILENT_ORDER;
                    s.show("SETUP", Map.of());
                    s.progress.members.put(3, members);
                    s.progress.published.put("2", List.of());
                    for (int team : TEAMS) s.progress.chances.put(team, ChanceType.AUTHORITY);
                  });
      startGame();
      String path = "/order/rounds/1";
      String url = path + "/lineup";
      Map<Integer, List<Long>> line = new LinkedHashMap<>();
      java.util.function.IntConsumer resize =
          count -> {
            for (int team : TEAMS)
              line.put(
                  team,
                  members.stream()
                      .filter(m -> m.teamNo() == team)
                      .limit(count)
                      .map(Participant.Member::id)
                      .toList());
          };
      var body = Map.of("topic", "AGE", "direction", "ASC", "members", line);
      resize.accept(10);
      change("PUT", url, body);
      for (int count : List.of(0, 11)) {
        resize.accept(count);
        assertThat(request("/api/admin" + url, "PUT", body, operator, rev).statusCode())
            .isEqualTo(400);
      }
      resize.accept(7);
      var validTeam = line.get(4);
      for (var invalid :
          List.of(
              validTeam.subList(1, 7), line.get(2), Collections.nCopies(7, validTeam.getFirst()))) {
        line.put(4, invalid);
        assertThat(request("/api/admin" + url, "PUT", body, operator, rev).statusCode())
            .isEqualTo(400);
      }
      assertThat(display().data()).containsEntry("teamSize", 10);
      line.put(4, validTeam);
      change("PUT", url, body);
      assertThat(display().data())
          .containsEntry("teamSize", 7)
          .doesNotContainKeys("topic", "entries");
      flow(Action.START_ROUND);
      resize.accept(8);
      change("PUT", url, body);
      assertThat(display().data()).containsEntry("teamSize", 8).doesNotContainKey("entries");
      finishLineup(8);
      change("PUT", path + "/chances/1", Map.of("used", true));
      change(
          "PUT",
          path + "/penalties/" + UUID.randomUUID(),
          Map.of("teamNo", 1, "points", 3, "reason", "대화"));
      resize.accept(6);
      change("PUT", url, body);
      var changedTopic = Map.of("topic", "BIRTH_MONTH", "direction", "ASC", "members", line);
      assertThat(request("/api/admin" + url, "PUT", changedTopic, operator, rev).statusCode())
          .isEqualTo(400);
      app.close();
      boot();
      assertThat(display().phase()).isEqualTo("CHANCE");
      assertThat(display().data()).containsEntry("teamSize", 6).doesNotContainKey("entries");
      var draft = admin().order().getFirst().draft;
      assertThat(draft.lineup).isEqualTo(line);
      assertThat(draft.chanceUsed).containsExactly(1);
      assertThat(draft.penalties).hasSize(1);
      flow(Action.REVEAL);
      resize.accept(10);
      assertThat(request("/api/admin" + url, "PUT", body, operator, rev).statusCode())
          .isEqualTo(409);
      for (int team : TEAMS) {
        assertThat(draft.entries.get(team)).hasSize(6);
        change("PUT", path + "/marks", Map.of("teamNo", team, "all", true, "mark", "O"));
      }
      change("POST", path + "/confirm", null);
      flow(Action.NEXT);
      change("PUT", "/order/rounds/2/lineup", body);
      assertThat(admin().order().getFirst().confirmed.entries.get(1)).hasSize(6);
      assertThat(display().data()).containsEntry("teamSize", 10);
      navigate(Scene.SILENT_ORDER, 1, true);
      var reset = admin().order().getFirst();
      assertThat(reset.status).isEqualTo("SETUP");
      assertThat(reset.confirmed).isNull();
      assertThat(reset.draft.chanceUsed).isEmpty();
      assertThat(reset.draft.penalties).isEmpty();
      assertThat(reset.draft.lineup).isEmpty();
      assertThat(admin().allowedActions()).doesNotContain(Action.START_ROUND);
      resize.accept(6);
      change("PUT", url, body);
      flow(Action.START_ROUND);
      finishLineup(6);
      flow(Action.REVEAL);
      assertThat(admin().order().getFirst().draft.entries.get(1)).allMatch(e -> e.mark() == null);
      assertThat(admin().order().get(1).draft.lineup.get(1)).hasSize(10);
    } finally {
      if (app != null) app.close();
    }
  }

  @Test
  void awardsDuringVotingCanBeCorrectedAndCancelledWithoutChangingThePrompt() {
    boot();
    try {
      navigate(Scene.VOTE_1, null, false);
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      var open = display();
      var promptId = admin().activePromptId();
      var path = "/extra-points";
      for (var invalid : List.of(
          Map.of("teams", List.of(), "points", 1),
          Map.of("teams", List.of(1, 1), "points", 1),
          Map.of("teams", List.of(5), "points", 10),
          Map.of("teams", List.of(1), "points", -1),
          Map.of("teams", List.of(1), "points", 0),
          Map.of("teams", List.of(1), "points", 1.5),
          Map.of("teams", List.of(2), "points", 7, "announce", true)))
        rejected(path, "POST", invalid, 400);
      var body = Map.of("teams", List.of(1, 3), "points", 17, "reason", "운영자 전용 사유");
      var stale = rev;
      change("POST", path, body);
      assertThat(request("/api/admin" + path, "POST", body, operator, stale).statusCode()).isEqualTo(409);
      assertThat(admin().scoreboard().extras()).isEqualTo(Map.of(1, 17L, 2, 0L, 3, 17L, 4, 0L));
      assertThat(admin().activePromptId()).isEqualTo(promptId);
      assertThat(display()).isEqualTo(open);
      var original = admin().progress().extraPoints.getFirst();
      var item = path + "/" + original.id();
      change("PUT", item, Map.of("teams", List.of(4), "points", 9, "reason", "정정"));
      assertThat(admin().scoreboard().extras()).isEqualTo(Map.of(1, 0L, 2, 0L, 3, 0L, 4, 9L));
      resetStep(Scene.VOTE_1);
      resetStep(Scene.PLATFORM);
      app.close();
      boot();
      assertThat(admin().progress().extraPoints).singleElement()
          .extracting("id", "points", "createdAt").containsExactly(original.id(), 9L, original.createdAt());
      change("DELETE", item, null);
      assertThat(admin().scoreboard().extras().values()).containsOnly(0L);
      rejected(item, "DELETE", null, 404);
      change("POST", path, Map.of("teams", List.of(2), "points", 8, "announce", true,
          "reason", "관리자 전용 사유"));
      assertThat(display().board()).containsKey("pointsNotice");
      assertThat(json.writeValueAsString(display())).doesNotContain("관리자 전용 사유");
      change("POST", "/reset-all", Map.of("confirmed", true));
      assertThat(admin().progress().extraPoints).isEmpty();
      assertThat(display().board()).doesNotContainKey("pointsNotice");
    } finally {
      app.close();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void legacyRehearsalReweightsPublishedScoresAndKeepsDrawAfterRestart(boolean commonTable) {
    boot();
    try {
      navigate(Scene.PLATFORM, null, false);
      startGame();
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(7));
      playMinute();
      platform("CONFIRM_RESULTS", 1, teamCounts(7, 7, 6, 5, 4));
      flow(Action.END_GAME);
      resolve("1");

      var previous = Map.of("1", List.of(40, 30, 20, 10), "2", List.of(48, 36, 24, 12),
          "3", List.of(60, 45, 30, 15));
      var oldPoints = commonTable ? List.of(10, 8, 6, 4) : previous.get("1");
      var old = admin().progress();
      var savedPriority = old.tiePriority;
      if (commonTable) old.tiePriority = null;
      var rows = old.published.get("1").stream()
          .map(r -> new Ranking.Row(r.teamNo(), r.rank(), r.score(), oldPoints.get(r.rank() - 1)))
          .toList();
      old.published.put("1", rows);
      var config = json.valueToTree(admin().config());
      var legacy = (tools.jackson.databind.node.ObjectNode) config;
      if (commonTable) {
        legacy.remove("rankPointsByGame");
        legacy.set("rankPoints", json.valueToTree(oldPoints));
      } else {
        legacy.set("rankPointsByGame", json.valueToTree(previous));
      }
      var progress = (tools.jackson.databind.node.ObjectNode) json.valueToTree(old);
      progress.remove("scoringVersion");
      progress.remove("extraPoints");
      app.getBean(JdbcTemplate.class).update(
          "UPDATE event_state SET config_json=?,progress_json=?,display_json=? WHERE id=1",
          json.writeValueAsString(legacy), json.writeValueAsString(progress),
          json.writeValueAsString(Map.of("scope", "1", "rows", rows)));
      app.close();
      boot();
      var state = admin();
      assertThat(state.config().rankPointsByGame()).isEqualTo(EventConfig.DEFAULT_POINTS);
      var priority = state.progress().tiePriority;
      assertThat(priority).containsExactlyInAnyOrderElementsOf(TEAMS);
      if (!commonTable) assertThat(priority).isEqualTo(savedPriority);
      assertThat(state.progress().scoringVersion).isEqualTo(ShowState.SCORING_VERSION);
      assertThat(state.progress().extraPoints).isEmpty();
      assertThat(state.progress().published.get("1")).extracting("score")
          .containsExactly(70.0, 60.0, 50.0, 40.0);
      assertThat(state.progress().published.get("1")).extracting("points")
          .containsExactly(80, 64, 48, 32);
      var displayed = json.convertValue(display().data().get("rows"), Ranking.Row[].class);
      assertThat(displayed).containsExactlyElementsOf(state.progress().published.get("1"));
      app.close();
      boot();
      assertThat(admin().progress().tiePriority).isEqualTo(priority);
      assertThat(admin().progress().published).isEqualTo(state.progress().published);
    } finally {
      app.close();
    }
  }

  @Test
  void platformSkipsKeepOriginalWeightsManualCountsAndPublishedRounds() {
    boot();
    try {
      navigate(Scene.PLATFORM, null, false);
      startGame();
      rejected("/flow", "POST", Map.of("action", "END_GAME"), 409);
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(7));
      playMinute();
      platform("CONFIRM_RESULTS", 1, teamCounts(7, 7, 6, 5, 4));
      rejected("/flow", "POST", Map.of("action", "SKIP_ROUND"), 409);
      flow(Action.NEXT);
      var manual = teamCounts(7);
      manual.forEach(t -> t.put("attemptSource", "AUTO"));
      manual.getFirst().put("attemptSource", "MANUAL");
      platform("SAVE_DRAFT", 3, manual);
      platform("CONFIRM_ATTEMPTS", 2, teamCounts(6));
      flow(Action.START_TIMER);
      flow(Action.SKIP_ROUND);
      assertThat(admin().activeRoundNo()).isEqualTo(3);
      assertThat(display().data()).doesNotContainKeys("endsAt", "teams");
      assertThat(admin().platform().get(1).status).isEqualTo("SKIPPED");
      assertThat(admin().platform().get(1).confirmed).isNull();
      assertThat(((Map<?, ?>) display().board().get("rounds")).containsKey("2")).isFalse();
      platform("CORRECT", 1, teamCounts(7, 6, 5, 4, 3));
      var third = admin().platform().get(2);
      assertThat(third.draft.teams.get(1).attemptCount()).isEqualTo(7);
      assertThat(third.draft.teams.get(2).attemptCount()).isEqualTo(5);
      platform("CONFIRM_ATTEMPTS", 3, teamCounts(6));
      playMinute();
      platform("CONFIRM_RESULTS", 3, teamCounts(6, 4, 3, 2, 1));
      flow(Action.NEXT);
      platform("CONFIRM_ATTEMPTS", 4, teamCounts(5));
      flow(Action.START_TIMER);
      flow(Action.END_GAME);
      assertThat(admin().scene()).isEqualTo(Scene.RESULT_1);
      assertThat(admin().platform()).extracting(r -> r.status)
          .containsExactly("RESULTS_SHOWN", "SKIPPED", "RESULTS_SHOWN", "SKIPPED", "SKIPPED");
      resolve("1");
      var units = admin().config().platformUnits();
      assertThat(admin().progress().published.get("1").getFirst().score())
          .isEqualTo(6.0 * units.get(0) + 4.0 * units.get(2));
      navigate(Scene.PLATFORM, 2, false);
      assertThat(display().phase()).isEqualTo("SKIPPED");
      rejected("/platform/rounds/2", "PUT",
          Map.of("operation", "SAVE_DRAFT", "teams", teamCounts(5)), 409);
      navigate(Scene.PLATFORM, 2, true);
      assertThat(admin().platform().get(1).draft.teams.get(1).attemptCount()).isEqualTo(6);
      assertThat(admin().platform().get(2).confirmed.teams.get(1).successCount()).isEqualTo(4);
    } finally {
      app.close();
    }
  }

  @Test
  void orderTurnsResumeAndSkippedRoundsDoNotConsumeChancesOrScore() {
    boot();
    try {
      navigate(Scene.SILENT_ORDER, null, false);
      change("PUT", "/order/chances", Map.of("choices", Map.of(
          "1", "COMMUNICATION", "2", "AUTHORITY", "3", "AUTHORITY", "4", "COMMUNICATION")));
      startGame();
      var members = admin().progress().members.get(3);
      var lineup = new LinkedHashMap<Integer, List<Long>>();
      for (int t : TEAMS) lineup.put(t, members.stream().filter(m -> m.teamNo() == t)
          .limit(3).map(Participant.Member::id).toList());
      for (int n = 1; n <= 4; n++) {
        String path = "/order/rounds/" + n;
        change("PUT", path + "/lineup", Map.of("members", lineup, "topic", "AGE", "direction", "ASC"));
        assertThat(display().data()).doesNotContainKeys("entries", "topic", "turn");
        flow(Action.START_ROUND);
        assertThat(display().data()).containsEntry("turn", 1).doesNotContainKey("entries");
        rejected("/flow", "POST", Map.of("action", "OPEN_CHANCE"), 409);
        flow(Action.NEXT_ENTRANT);
        if (n == 1) {
          app.close();
          boot();
        }
        assertThat(display().data()).containsEntry("turn", 2);
        flow(Action.NEXT_ENTRANT);
        assertThat(display().data()).containsEntry("turn", 3);
        rejected("/flow", "POST", Map.of("action", "NEXT_ENTRANT"), 409);
        flow(Action.OPEN_CHANCE);
        if (n != 4) change("PUT", path + "/chances/1", Map.of("used", true));
        if (n == 4) {
          change("PUT", path + "/chances/2", Map.of("used", true));
          flow(Action.END_GAME);
          break;
        }
        flow(Action.REVEAL);
        for (int t : TEAMS)
          change("PUT", path + "/marks", Map.of("teamNo", t, "all", true, "mark", "O"));
        if (n == 2) {
          change("PUT", path + "/penalties/" + UUID.randomUUID(),
              Map.of("teamNo", 1, "reason", "대화", "points", 8));
          flow(Action.SKIP_ROUND);
          assertThat(admin().activeRoundNo()).isEqualTo(3);
          assertThat(display().data()).doesNotContainKeys("topic", "entries", "turn");
          assertThat(admin().order().get(1).draft.penalties).isEmpty();
          assertThat(admin().order().get(1).draft.chanceUsed).isEmpty();
          rejected(path + "/confirm", "POST", null, 409);
        } else {
          change("POST", path + "/confirm", null);
          flow(Action.NEXT);
        }
      }
      assertThat(admin().scene()).isEqualTo(Scene.RESULT_3);
      assertThat(admin().order()).extracting(r -> r.status)
          .containsExactly("FINAL", "SKIPPED", "FINAL", "SKIPPED", "SKIPPED");
      assertThat(admin().order().get(3).draft.chanceUsed).isEmpty();
      resolve("3");
      var specs = admin().config().orderRounds();
      double expected = 3.0 * (specs.get(0).unitPoints() + specs.get(2).unitPoints());
      assertThat(admin().progress().published.get("3")).allMatch(row -> row.score() == expected);
      navigate(Scene.SILENT_ORDER, 2, false);
      assertThat(display().phase()).isEqualTo("SKIPPED");
      assertThat(display().data()).doesNotContainKeys("topic", "entries", "used");
      rejected("/order/rounds/2/penalties/" + UUID.randomUUID(), "PUT",
          Map.of("teamNo", 1, "reason", "대화", "points", 8), 409);
      navigate(Scene.SILENT_ORDER, 2, true);
      assertThat(admin().phase()).isEqualTo("SETUP");
      flow(Action.SKIP_ROUND);
      assertThat(admin().scene()).isEqualTo(Scene.RESULT_3);
    } finally {
      app.close();
    }
  }

  @Test
  void fullShowWithConcurrentPhonesAndRestart() throws Exception {
    boot();
    try {
      assertThat(request("/api/admin/state", "GET", null, null, null).statusCode()).isEqualTo(401);
      assertThat(request("/api/display/state", "GET", null, null, null).statusCode())
          .isEqualTo(401);
      change("PUT", "/join-url", Map.of("url", "https://rehearsal.example"));
      assertThat(display().qrUrl()).endsWith("/play");
      assertThat(
              http.send(
                      HttpRequest.newBuilder(URI.create(base + "/api/display/qr"))
                          .header("Cookie", operator)
                          .build(),
                      HttpResponse.BodyHandlers.ofByteArray())
                  .body())
          .startsWith((byte) 137, (byte) 80);
      for (int i = 1; i <= 42; i++)
        players.add(login("play", Map.of("phone", "0100000%04d".formatted(i))));
      flow(Action.NEXT);
      flow(Action.NEXT);
      flow(Action.OPEN_PROMPT);
      long opened = System.nanoTime();
      long practice = admin().activePromptId();
      long[] seen = new long[42], elapsed = new long[42];
      runTogether(
          i -> {
            try {
              Thread.sleep((long) i * 1000 / 42);
            } catch (InterruptedException e) {
              throw new AssertionError(e);
            }
            var state = read("/api/play/state", players.get(i), PlayStateResponse.class);
            assertThat(state.prompt().id()).isEqualTo(practice);
            seen[i] = (System.nanoTime() - opened) / 1_000_000;
          },
          42);
      runTogether(
          i -> {
            long start = System.nanoTime();
            assertThat(answer(i, practice, "O").statusCode()).isEqualTo(200);
            elapsed[i] = (System.nanoTime() - start) / 1_000_000;
          },
          42);
      var db = app.getBean(JdbcTemplate.class);
      assertThat(
              db.queryForObject(
                  "SELECT COUNT(DISTINCT accepted_seq) FROM answer WHERE prompt_id=?",
                  Integer.class,
                  practice))
          .isEqualTo(42);
      Arrays.sort(elapsed);
      Arrays.sort(seen);
      System.out.printf(
          "42 sessions, local poll p95 %d ms, simultaneous submission p95 %d ms%n",
          seen[39], elapsed[39]);
      flow(Action.CLOSE_PROMPT);
      assertThat(answer(0, practice, "X").statusCode()).isEqualTo(200);
      flow(Action.REVEAL);
      assertThat(display().data().get("result")).isNotNull();
      flow(Action.NEXT);
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      long original = admin().activePromptId();
      answer(0, original, "A");
      answer(1, original, "B");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      assertThat(admin().allowedActions()).containsExactly(Action.REVOTE);
      flow(Action.REVOTE);
      long retry = admin().activePromptId();
      assertThat(original).isNotEqualTo(retry);
      assertThat(answer(2, original, "A").statusCode()).isEqualTo(409);
      answer(1, retry, "A");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      flow(Action.NEXT);
      assertThat(display().scene()).isEqualTo(Scene.VOTE_2);
      vote("A");
      assertThat(display().data()).containsEntry("role", "부조장").doesNotContainKey("options");
      assertThat((List<?>) display().data().get("leaders")).hasSize(28);
      appointOfficers();
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.PLATFORM);
      startGame();
      platform("CONFIRM_ATTEMPTS", 1, teamCounts(7));
      drawOverOfflineRound(1);
      playMinute();
      var partial = teamCounts(7, 6, 5, 4);
      var previous = display();
      var invalid =
          request(
              "/api/admin/platform/rounds/1",
              "PUT",
              Map.of("operation", "CONFIRM_RESULTS", "teams", partial),
              operator,
              rev);
      assertThat(invalid.statusCode()).isEqualTo(400);
      assertThat(display()).isEqualTo(previous);
      platform("CONFIRM_RESULTS", 1, teamCounts(7, 6, 5, 4, 0));
      assertThat(display().phase()).isEqualTo("RESULTS_SHOWN");
      change("POST", "/platform/rounds", Map.of("unitPoints", 18));
      assertThat(admin().platform()).hasSize(6);
      change("DELETE", "/platform/rounds/6", null);
      flow(Action.NEXT);
      var manual = teamCounts(7);
      manual.forEach(t -> t.put("attemptSource", "AUTO"));
      manual.getFirst().put("attemptSource", "MANUAL");
      platform("SAVE_DRAFT", 2, manual);
      platform("CORRECT", 1, teamCounts(5, 4, 3, 2, 0));
      var second = admin().platform().get(1);
      assertThat(second.draft.teams.get(1).attemptCount()).isEqualTo(7);
      assertThat(second.draft.teams.get(2).attemptCount()).isEqualTo(3);
      assertThat(display().phase()).isEqualTo("DRAFT");
      flow(Action.END_GAME);
      resolve("1");
      flow(Action.NEXT);
      assertThat(display().scene()).isEqualTo(Scene.RESULT_1);
      assertThat(display().phase()).isEqualTo("CUMULATIVE");
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_1);
      int firstDraw = admin().progress().draws.getLast().id;
      change("PUT", "/draws/" + firstDraw + "/excluded", Map.of("participantIds", List.of(4L)));
      change("PUT", "/draws/" + firstDraw + "/winner", Map.of("participantId", 1L));
      change("POST", "/draws", null);
      assertThat(admin().progress().draws.getLast().excluded).containsExactly(4L);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_2);
      draw();
      flow(Action.CONFIRM_VOTERS);
      flow(Action.OPEN_PROMPT);
      assertThat(json.writeValueAsString(display())).doesNotContain("MEAN", "MEDIAN");
      answer(0, admin().activePromptId(), "B");
      flow(Action.CLOSE_PROMPT);
      flow(Action.REVEAL);
      flow(Action.NEXT);
      startGame();
      long firstQuiz = 0;
      for (int i = 0; i < 20; i++) {
        flow(Action.OPEN_PROMPT);
        var current = admin().prompt();
        var mobile = read("/api/play/state", players.getFirst(), PlayStateResponse.class).prompt();
        assertThat(mobile.scene()).isEqualTo(Scene.QUIZ);
        assertThat(mobile.number()).isEqualTo(i + 1);
        assertThat(mobile.text()).isNull();
        assertThat(mobile.options()).isEqualTo(current.content().options());
        assertThat(display().data()).containsEntry("text", current.content().text());
        if (i == 0) {
          firstQuiz = current.id();
          var live = display();
          change("POST", "/extra-points", Map.of("teams", List.of(1), "points", 5));
          assertThat(display()).isEqualTo(live);
          change("DELETE", "/extra-points/" + admin().progress().extraPoints.getLast().id(), null);
        }
        assertThat(answer(0, current.id(), current.correctId()).statusCode()).isEqualTo(200);
        if (i == 0) {
          String old = players.getFirst();
          players.set(0, login("play", Map.of("phone", "01000000001")));
          assertThat(request("/api/play/state", "GET", null, old, null).statusCode())
              .isEqualTo(401);
          var rejoined = read("/api/play/state", players.getFirst(), PlayStateResponse.class);
          assertThat(rejoined.submitted()).isTrue();
          assertThat(rejoined.prompt().text()).isNull();
          change("PATCH", "/participants/1", Map.of("teamNo", 2));
          assertThat(
                  read("/api/play/state", players.getFirst(), PlayStateResponse.class)
                      .me()
                      .teamNo())
              .isEqualTo(1);
        }
        flow(Action.CLOSE_PROMPT);
        flow(Action.REVEAL);
      }
      assertThat(display().data()).containsKey("top");
      flow(Action.END_GAME);
      assertThat(display().phase()).isEqualTo("INDIVIDUAL");
      assertThat((List<?>) display().data().get("players")).hasSize(41);
      assertThat(admin().progress().quizTotals).doesNotContainKey(4L);
      resolve("2");
      assertThat(display().data()).containsKeys("players", "rows", "method");
      change("PUT", "/quiz/prompts/" + firstQuiz + "/key", Map.of("correctId", "X"));
      assertThat(admin().progress().quizTotals.get(1L)).isEqualTo(1900);
      change("POST", "/quiz/prompts/" + firstQuiz + "/publish", null);
      assertThat(json.writeValueAsString(display().data().get("result")))
          .contains("\"correctId\":\"X\"");
      flow(Action.SHOW_INDIVIDUAL);
      resolve("2");
      assertThat(display().board()).doesNotContainKeys("games", "extraPoints");
      flow(Action.NEXT);
      assertThat(display().scene()).isEqualTo(Scene.RESULT_2);
      assertThat(display().phase()).isEqualTo("CUMULATIVE");
      assertThat(display().data()).doesNotContainKeys("players", "rows");
      assertThat(((Map<?, ?>) display().board().get("games")).keySet()).isEqualTo(Set.of("1", "2"));
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_3);
      draw();
      assertThat(admin().scene()).isEqualTo(Scene.CHOICE_4);
      assertThat(admin().allowedActions()).isEmpty();
      assertThat(display().data()).containsKeys("authoritySeconds", "communicationSeconds");
      assertThat(read("/api/play/state", players.getFirst(), PlayStateResponse.class).screen()).isEqualTo("WAIT");
      change(
          "PUT",
          "/order/chances",
          Map.of(
              "choices",
              Map.of(
                  "1", "AUTHORITY", "2", "COMMUNICATION", "3", "AUTHORITY", "4", "COMMUNICATION")));
      assertThat(display().data()).containsKey("chances");
      flow(Action.NEXT);
      startGame();
      long lockedId = firstQuiz;
      assertThat(
              request(
                      "/api/admin/quiz/prompts/" + lockedId + "/key",
                      "PUT",
                      Map.of("correctId", "O"),
                      operator,
                      rev)
                  .statusCode())
          .isEqualTo(409);
      var s = admin();
      int cap =
          s.progress().members.get(3).stream()
              .collect(
                  java.util.stream.Collectors.groupingBy(
                      Participant.Member::teamNo, java.util.stream.Collectors.counting()))
              .values()
              .stream()
              .mapToInt(Long::intValue)
              .min()
              .orElseThrow();
      Map<Integer, List<Long>> line = new LinkedHashMap<>();
      for (int t : TEAMS)
        line.put(
            t,
            s.progress().members.get(3).stream()
                .filter(m -> m.teamNo() == t)
                .limit(cap)
                .map(Participant.Member::id)
                .toList());
      for (int n = 1; n <= 5; n++) {
        String path = "/order/rounds/" + n;
        var spec = s.config().orderRounds().get(n - 1);
        change(
            "PUT",
            path + "/lineup",
            Map.of("topic", spec.topic(), "direction", spec.direction(), "members", line));
        flow(Action.START_ROUND);
        finishLineup(cap);
        if (n <= 2) change("PUT", path + "/chances/1", Map.of("used", true));
        if (n == 3)
          assertThat(
                  request(
                          "/api/admin" + path + "/chances/1",
                          "PUT",
                          Map.of("used", true),
                          operator,
                          rev)
                      .statusCode())
              .isEqualTo(400);
        assertThat(display().data()).doesNotContainKey("entries");
        flow(Action.REVEAL);
        assertThat(
                request("/api/admin" + path + "/confirm", "POST", null, operator, rev).statusCode())
            .isEqualTo(400);
        for (int t : TEAMS)
          change("PUT", path + "/marks", Map.of("teamNo", t, "all", true, "mark", "O"));
        change(
            "PUT",
            path + "/marks",
            Map.of(
                "teamNo", 1, "all", false, "participantId", line.get(1).getFirst(), "mark", "X"));
        var penalty = path + "/penalties/" + UUID.randomUUID();
        change("PUT", penalty, Map.of("teamNo", 1, "points", 3, "reason", "정렬 중 대화"));
        if (n == 5) drawOverOfflineRound(2);
        if (n != 5) change("DELETE", penalty, null);
        change("POST", path + "/confirm", null);
        if (n < 5) flow(Action.NEXT);
      }
      flow(Action.END_GAME);
      resolve("3");
      assertThat(display().data()).containsKey("rows").doesNotContainKeys("games", "extraPoints");
      assertThat(display().board()).doesNotContainKeys("games", "extraPoints");
      flow(Action.NEXT);
      assertThat(admin().scene()).isEqualTo(Scene.DRAW_5);
      assertThat(display().board()).doesNotContainKeys("games", "extraPoints");
      draw();
      var basePoints = new HashMap<>(admin().progress().published);
      var practiceBonus = admin().scoreboard().extras();
      assertThat(practiceBonus.values()).containsExactlyInAnyOrder(30L, 20L, 10L, 0L);
      resolve("final");
      var publicResult = display();
      change("POST", "/extra-points", Map.of("teams", List.of(1, 4), "points", 35, "reason", "비공개 사유"));
      assertThat(admin().progress().dirty).contains("final");
      assertThat(display()).isEqualTo(publicResult);
      resolve("final");
      var updated = admin().progress().published;
      assertThat(updated).containsAllEntriesOf(basePoints);
      for (var row : updated.get("final")) {
        int gamePoints = basePoints.values().stream().flatMap(List::stream)
            .filter(t -> t.teamNo() == row.teamNo()).mapToInt(Ranking.Row::points).sum();
        assertThat(row.score()).isEqualTo(gamePoints + practiceBonus.get(row.teamNo()) + (row.teamNo() == 1 || row.teamNo() == 4 ? 35 : 0));
      }
      assertThat(display().data()).containsKey("extraPoints");
      assertThat(json.writeValueAsString(display())).doesNotContain("비공개 사유");
      flow(Action.NEXT);
      var finalScreen = display();
      assertThat(finalScreen.scene()).isEqualTo(Scene.END);
      app.close();
      boot();
      assertThat(display()).isEqualTo(finalScreen);
      assertThat(admin().progress().draws).hasSize(8).allMatch(d -> d.winner != null);
      assertThat(admin().progress().draws).filteredOn(d -> d.bonusNo == 0)
          .extracting(d -> d.slot).containsExactly(1, 2, 3, 4, 5, 6);
      assertThat(admin().order().getLast().confirmed.penalties).hasSize(1);
      assertThat(admin().quizLockedAt()).isNotNull();
      var saved = admin().progress();
      for (Scene stage : Scene.values()) {
        navigate(stage, null, false);
        assertThat(display().scene()).isEqualTo(stage);
        if (stage.result()) assertThat(display().data()).containsKey("rows");
        if (stage.draw()) assertThat(display().data()).containsKey("winner")
            .containsEntry("slot", stage.drawSlot()).containsEntry("game", stage.game());
      }
      assertThat(display()).isEqualTo(finalScreen);
      assertThat(admin().progress().quizTotals).isEqualTo(saved.quizTotals);
      assertThat(admin().progress().published).isEqualTo(saved.published);
      assertThat(admin().progress().draws).hasSize(saved.draws.size());
      navigate(Scene.QUIZ, 1, false);
      flow(Action.OPEN_PROMPT);
      assertThat(admin().progress().quizNumber).isEqualTo(2);
      assertThat(admin().phase()).isEqualTo("REVEALED");
      assertThat(
                request(
                        "/api/admin/navigation",
                        "POST",
                        Map.of("scene", "QUIZ", "restart", true),
                        operator,
                        rev)
                    .body())
            .contains("QUIZ_LOCKED");
      assertThat(
              request(
                      "/api/admin/quiz/prompts/" + lockedId + "/key",
                      "PUT",
                      Map.of("correctId", "O"),
                      operator,
                      rev)
                  .body())
          .contains("QUIZ_LOCKED");
      assertThat(
              request("/api/admin/flow", "POST", Map.of("action", "NEXT"), operator, rev - 1)
                  .body())
          .contains("STALE_REVISION");

      verifyPostShowResets(saved);
    } finally {
      if (app != null) app.close();
    }
  }

  private void verifyPostShowResets(ShowState.Progress saved) {
    for (Scene result : List.of(Scene.RESULT_1, Scene.RESULT_2, Scene.RESULT_3, Scene.FINAL)) {
      String scope = result == Scene.FINAL ? "final" : String.valueOf(result.game());
      resetStep(result);
      assertThat(display().data()).doesNotContainKey("rows");
      assertThat(admin().allowedActions()).doesNotContain(Action.NEXT);
      assertThat(admin().progress().published).isEqualTo(saved.published);
      navigate(Scene.LOBBY, null, false);
      navigate(result, null, false);
      assertThat(display().data()).doesNotContainKey("rows");
      if (result == Scene.RESULT_2) flow(Action.SHOW_INDIVIDUAL);
      change("POST", "/results/" + scope + "/publish", null);
      assertThat(display().data()).containsKey("rows");
      assertThat(admin().progress().published).isEqualTo(saved.published);
      assertThat(admin().progress().quizTotals).isEqualTo(saved.quizTotals);
    }
    resetStep(Scene.VOTE_3);
    assertThat(admin().progress().quizMethod).isNull();
    assertThat(admin().progress().quizTotals).isEqualTo(saved.quizTotals);
    assertThat(admin().quiz()).hasSize(20);
    players.set(0, login("play", Map.of("phone", "01000000001")));
    vote("A");
    assertThat(admin().progress().quizMethod).isEqualTo("MEAN");
    navigate(Scene.RESULT_2, null, false);
    resolve("2");
    assertThat(display().data()).containsEntry("method", "MEAN");
    assertThat(admin().quizLockedAt()).isNotNull();
    for (Scene draw : List.of(Scene.DRAW_1, Scene.DRAW_3, Scene.DRAW_5)) {
      int maxId = admin().progress().draws.stream().mapToInt(d -> d.id).max().orElseThrow();
      resetStep(draw);
      assertThat(display().data()).containsEntry("round", 1).doesNotContainKey("winner");
      var draws = admin().progress().draws;
      assertThat(draws).filteredOn(d -> d.game == draw.game() && d.bonusNo == 0).hasSize(2);
      assertThat(draws).filteredOn(d -> d.slot == draw.drawSlot() + 1 && d.winner != null).hasSize(1);
      assertThat(draws.getLast().slot).isEqualTo(draw.drawSlot());
      assertThat(draws.getLast().id).isGreaterThan(maxId);
      assertThat(draws.getLast().excluded).containsExactly(4L);
      assertThat(draws).filteredOn(d -> d.bonusNo > 0 && d.winner != null).hasSize(2);
    }
    resetStep(Scene.SILENT_ORDER);
    assertThat(admin().quizLockedAt()).isNull();
    assertThat(admin().order()).isEmpty();
    assertThat(admin().progress().chances).isEmpty();
    assertThat(admin().progress().published).containsOnlyKeys("1", "2");
    assertThat(admin().progress().quizTotals).isEqualTo(saved.quizTotals);
    change("PUT", "/order/chances", Map.of("choices",
        Map.of("1", "AUTHORITY", "2", "AUTHORITY", "3", "AUTHORITY", "4", "AUTHORITY")));
    startGame();
    assertThat(admin().activeRoundNo()).isOne();
    assertThat(admin().order()).allMatch(r -> r.confirmed == null && r.draft.lineup.isEmpty());
    assertThat(admin().quizLockedAt()).isNotNull();
    resetStep(Scene.QUIZ);
    assertThat(admin().quizLockedAt()).isNull();
    assertThat(admin().order()).hasSize(5);
    assertThat(admin().progress().quizTotals).isEmpty();
    assertThat(admin().progress().quizNumber).isOne();
    assertThat(admin().progress().quizMethod).isEqualTo("MEAN");
    assertThat(admin().quiz()).isEmpty();
    assertThat(admin().phase()).isEqualTo("SETUP");
    assertThat(admin().progress().published).containsOnlyKeys("1");
    startGame();
    flow(Action.OPEN_PROMPT);
    var phone = login("play", Map.of("phone", "01000000001"));
    var q = admin().prompt();
    assertThat(request("/api/play/prompts/" + q.id() + "/answers", "POST",
        Map.of("optionId", q.correctId()), phone, null).statusCode()).isEqualTo(200);
    resetStep(Scene.LOBBY);
    assertThat(request("/api/play/state", "GET", null, phone, null).statusCode()).isEqualTo(401);
    assertThat(admin().progress().published).containsOnlyKeys("1");
    navigate(Scene.QUIZ, null, false);
    assertThat(admin().activePromptId()).isEqualTo(q.id());
    assertThat(admin().prompt().lastSeq()).isOne();
    phone = login("play", Map.of("phone", "01000000001"));
    rejected("/reset-all", "POST", Map.of("confirmed", false), 400);
    var beforeReset = admin();
    change("POST", "/reset-all", Map.of("confirmed", true));
    assertThat(request("/api/play/state", "GET", null, phone, null).statusCode()).isEqualTo(401);
    app.close();
    boot();
    var cleared = admin();
    assertThat(cleared.scene()).isEqualTo(Scene.LOBBY);
    assertThat(cleared.phase()).isEqualTo("READY");
    assertThat(cleared.activePromptId()).isNull();
    assertThat(cleared.activeRoundNo()).isNull();
    assertThat(cleared.joinUrl()).isEqualTo(beforeReset.joinUrl());
    assertThat(cleared.participants()).hasSameSizeAs(beforeReset.participants());
    assertThat(cleared.progress().votes).isEmpty();
    assertThat(cleared.progress().completedScenes).isEmpty();
    assertThat(cleared.progress().draws).isEmpty();
    assertThat(cleared.progress().exclusions).isEmpty();
    assertThat(cleared.progress().published).isEmpty();
    assertThat(cleared.progress().quizTotals).isEmpty();
    assertThat(cleared.progress().tieOrders).isEmpty();
    assertThat(cleared.progress().members).isEmpty();
    var db = app.getBean(JdbcTemplate.class);
    for (String table : List.of("answer", "prompt_run", "offline_round"))
      assertThat(db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).isZero();
    assertThat(db.queryForObject(
        "SELECT COUNT(*) FROM participant WHERE first_login_at IS NOT NULL", Integer.class)).isZero();
    flow(Action.NEXT);
    flow(Action.NEXT);
    flow(Action.OPEN_PROMPT);
    assertThat(admin().prompt().attempt()).isOne();
  }
}
