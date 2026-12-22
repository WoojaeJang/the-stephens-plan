package io.github.woojaejang.stephensplan.service;

import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import io.github.woojaejang.stephensplan.config.EventBootstrap;
import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.dto.response.*;
import io.github.woojaejang.stephensplan.dto.response.AdminStateResponse.*;
import io.github.woojaejang.stephensplan.game.QuizScoring;
import io.github.woojaejang.stephensplan.game.MobileGame;
import io.github.woojaejang.stephensplan.repository.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ShowViews {
  private final ShowStore shows;
  private final ParticipantStore people;
  private final PromptStore prompts;
  private final RoundStore rounds;
  private final ParticipantService sessions;
  private final ShowService flow;
  private final ScoreService scores;
  private final EventBootstrap boot;

  public ShowViews(
      ShowStore shows,
      ParticipantStore people,
      PromptStore prompts,
      RoundStore rounds,
      ParticipantService sessions,
      ShowService flow,
      ScoreService scores,
      EventBootstrap boot) {
    this.shows = shows;
    this.people = people;
    this.prompts = prompts;
    this.rounds = rounds;
    this.sessions = sessions;
    this.flow = flow;
    this.scores = scores;
    this.boot = boot;
  }

  public DisplayStateResponse display() {
    var s = shows.read();
    var board = scores.board(s);
    var notice = s.progress.pointsNotice;
    if (notice != null && notice.revision() == s.revision && notice.until() > System.currentTimeMillis()
        && ScoreService.canAnnounce(s)) board.put("pointsNotice", notice);
    if (s.progress.activeBonusId != null ||
        (s.scene.draw() && s.progress.reviewing == null))
      return new DisplayStateResponse(s.scene, "DRAW", s.progress.joinUrl, flow.liveDraw(s), board);
    var index = s.progress.reviewing;
    if (index != null) {
      var previous = s.progress.completedScenes.get(index);
      var data = new LinkedHashMap<>(previous.data());
      if (previous.scene().draw()) {
        data.remove("url");
        data.put("reviewOnly", true);
      }
      if (Boolean.TRUE.equals(s.display.get("qrLarge"))) data.put("qrLarge", true);
      var savedBoard = new LinkedHashMap<String, Object>();
      if (previous.board() != null) savedBoard.putAll(previous.board());
      if (!"경쟁".equals(s.progress.votes.get("VOTE_1"))) {
        savedBoard.remove("order");
        savedBoard.remove("source");
      }
      return new DisplayStateResponse(previous.scene(),
          OfflineRound.effectiveStatus(previous.phase(), data.get("endsAt")),
          s.progress.joinUrl, data, savedBoard);
    }
    if (s.scene == GameTypes.Scene.ATTENDANCE) {
      var data = new LinkedHashMap<>(s.display);
      data.put("attendance", sessions.attendance(s));
      return new DisplayStateResponse(s.scene, s.progress.phase, s.progress.joinUrl, data, board);
    }
    return new DisplayStateResponse(s.scene, s.progress.phase, s.progress.joinUrl, s.display, board);
  }

  public PlayStateResponse play(PlayerSession player) {
    return play(player, null);
  }

  public PlayStateResponse play(PlayerSession player, MobileGame.Input input) {
    var p = sessions.current(player);
    var s = shows.read();
    var me = new PlayStateResponse.Me(p.id(), p.name(), p.teamNo());
    var game = flow.mobile(s, p.id(), input);
    if (game != null) return new PlayStateResponse("GAME", me, null, false, game);
    if (s.scene == GameTypes.Scene.QUIZ) {
      var m = s.members(2).stream().filter(member -> member.id() == p.id()).findFirst();
      if (m.isPresent()) me = new PlayStateResponse.Me(p.id(), m.get().name(), m.get().teamNo());
    }
    if (s.activePromptId != null && "OPEN".equals(s.progress.phase) && sessions.eligible(p, s)) {
      var run = prompts.get(s.activePromptId, false);
      boolean answered = prompts.hasAnswer(run.id(), p.id());
      return new PlayStateResponse(
          answered ? "SUBMITTED" : "ANSWER",
          me,
          new PlayStateResponse.OpenPrompt(
              run.id(),
              s.scene,
              s.scene == GameTypes.Scene.QUIZ ? s.progress.quizNumber : null,
              s.scene.vote() ? run.content().text() : null,
              run.content().options()),
          answered);
    }
    return new PlayStateResponse("WAIT", me, null, false);
  }

  public RoundDetailResponse round(int game, int n) {
    var r = rounds.get(game, n);
    return new RoundDetailResponse(game, n, r.status, r.unitPoints, r.draft, r.confirmed);
  }

  public AdminStateResponse admin() {
    var s = shows.read();
    var prompt = s.activePromptId == null ? null : prompts.get(s.activePromptId, false);
    var submitted = prompt == null ? List.<Answer>of() : prompts.answers(prompt.id());
    Map<Long, Answer> answers = new HashMap<>();
    submitted.forEach(a -> answers.put(a.participantId(), a));
    Map<Long, Integer> points = new HashMap<>();
    if (prompt != null && !s.scene.vote() && !prompt.open()) {
      if (s.scene == GameTypes.Scene.PRACTICE) {
        var excluded = "REVEALED".equals(s.progress.phase)
            ? s.progress.promptExclusions.getOrDefault("PRACTICE", Set.of()) : s.progress.exclusions;
        people.all().stream().filter(p -> p.attending() && !excluded.contains(p.id()))
            .forEach(p -> points.put(p.id(), 0));
      } else s.members(2).forEach(m -> points.put(m.id(), 0));
      QuizScoring.addQuestion(
          points, submitted, prompt.correctId(), s.config.quizFirstPoints(), s.config.quizStep());
    }
    var participants = people.all();
    var roster =
        participants.stream()
            .filter(
                p ->
                    !p.archived()
                        || answers.containsKey(p.id())
                        || s.scene == GameTypes.Scene.QUIZ && sessions.eligible(p, s))
            .map(
                p ->
                    new PersonStatus(
                        p,
                        sessions.online(p.id()),
                        answers.containsKey(p.id()),
                        sessions.eligible(p, s),
                        answers.get(p.id()),
                        points.get(p.id())))
            .toList();
    Map<String, Standing> standings = new LinkedHashMap<>();
    for (String scope : List.of("1", "2", "3", "final"))
      if (scores.available(s, scope))
        standings.put(scope, new Standing(scores.result(s, scope)));
    var platform = rounds.all(1);
    var order = rounds.all(3);
    var current = switch (s.scene) {
      case PLATFORM -> platform;
      case SILENT_ORDER -> order;
      default -> List.<OfflineRound>of();
    };
    return new AdminStateResponse(
        s.revision,
        s.scene,
        s.progress.phase,
        flow.allowed(
            s, answers.keySet().stream().anyMatch(id -> !s.progress.exclusions.contains(id))),
        boot.directory().toString(),
        boot.sampleQuiz(),
        s.progress.joinUrl,
        Boolean.TRUE.equals(s.display.get("qrLarge")),
        s.quizLockedAt,
        s.activeRoundNo,
        s.activePromptId,
        s.config,
        s.progress,
        roster,
        s.scene == GameTypes.Scene.ATTENDANCE ? AttendanceBoard.from(participants, s.progress.exclusions) : null,
        prompt,
        prompts.quiz(),
        platform,
        order,
        standings,
        new Scoreboard(ScoreService.extraTotals(s), ScoreService.roundPoints(s, current),
            ScoreService.canAnnounce(s)),
        s.currentDraw() != null ? ShowService.drawLabels(s.currentDraw()) : Map.of(),
        flow.rpsView(s),
        flow.challengeView(s));
  }

  // Only the current presenter cue may be sent. Keep rosters and future questions private.
  public Map<String, Object> script() {
    var s = shows.read();
    var data = new LinkedHashMap<String, Object>();
    data.put("scene", s.scene);
    data.put("phase", s.progress.phase);
    data.put("review", s.progress.reviewing != null);
    var draw = s.currentDraw();
    if (draw != null) {
      data.put("phase", "DRAW");
      data.put("draw", draw.drawState());
      data.put("bonus", draw.bonusNo);
      data.put("test", s.progress.collapseTest != null);
      if (draw.series != null) {
        data.put("prizeStep", draw.series.step);
        data.put("prizeGame", draw.series.kind);
      }
      return data;
    }
    if (s.scene == GameTypes.Scene.ATTENDANCE) {
      var check = sessions.attendance(s);
      data.put("entered", check.entered());
      data.put("total", check.total());
      data.put("first", check.first());
    }
    if (s.scene == GameTypes.Scene.PRACTICE) {
      data.put("awarded", !s.progress.practiceAwards.isEmpty());
      if ("REVEALED".equals(s.progress.phase))
        data.put("hasWinner", !s.progress.practiceTop.isEmpty());
    }
    if (s.scene == GameTypes.Scene.QUIZ) {
      data.put("quizTotal", s.config.quizItems().size());
      data.put("number", s.progress.quizNumber);
      data.put("method", s.progress.quizMethod);
    }
    if (s.scene == GameTypes.Scene.CHOICE_4) {
      data.put("authority", s.config.authoritySeconds());
      data.put("communication", s.config.communicationSeconds());
      data.put("limit", s.config.chanceLimit());
    }
    if (s.activeRoundNo != null) data.put("round", s.activeRoundNo);
    if (s.scene.vote()) data.put("choice", s.progress.votes.get(s.scene.name()));
    for (var key : List.of("text", "options", "role", "number", "turn", "endsAt", "method", "questionCount"))
      if (s.display.containsKey(key)) data.put(key, s.display.get(key));
    if (s.scene == GameTypes.Scene.PRACTICE && "REVEALED".equals(s.progress.phase)
        && s.activePromptId != null)
      data.put("correct", prompts.get(s.activePromptId, false).correctId());
    if (s.scene == GameTypes.Scene.QUIZ && s.display.get("number") instanceof Number shown
        && s.display.get("promptId") instanceof Number promptId) {
      var item = s.config.quizItems().get(shown.intValue() - 1);
      var note = s.config.quizNotes().get(item.key());
      if ("OPEN".equals(s.progress.phase) && note != null) data.put("cue", note.cue());
      if ("REVEALED".equals(s.progress.phase)) {
        var correct = prompts.get(promptId.longValue(), false).correctId();
        data.put("correct", correct);
        // A correction can invalidate the original explanation.
        if (note != null && item.correctId().equals(correct)) {
          data.put("explanation", note.explanation());
          data.put("after", note.after());
        }
      }
    }
    return data;
  }

  public byte[] scriptQr(String code) {
    var url = shows.read().progress.joinUrl;
    if (url == null) throw RuleViolation.missing();
    return encodeQr(java.net.URI.create(url).resolve("/mc#" + code).toString());
  }

  public byte[] qrPng() {
    String url = shows.read().progress.joinUrl;
    if (url == null) throw RuleViolation.missing();
    return encodeQr(url);
  }

  private byte[] encodeQr(String url) {
    try {
      var matrix = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 640, 640);
      var image =
          new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
      for (int y = 0; y < matrix.getHeight(); y++)
        for (int x = 0; x < matrix.getWidth(); x++)
          image.setRGB(x, y, matrix.get(x, y) ? 0x081323 : 0xffffff);
      var out = new ByteArrayOutputStream();
      ImageIO.write(image, "png", out);
      return out.toByteArray();
    } catch (Exception e) {
      throw new IllegalStateException("입장 QR 생성 실패", e);
    }
  }
}
