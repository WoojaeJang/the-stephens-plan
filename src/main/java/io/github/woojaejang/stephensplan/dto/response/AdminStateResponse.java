package io.github.woojaejang.stephensplan.dto.response;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.GameTypes.*;
import io.github.woojaejang.stephensplan.game.ChallengeGame;
import io.github.woojaejang.stephensplan.game.Ranking;
import io.github.woojaejang.stephensplan.game.RpsGame;
import java.util.*;

public record AdminStateResponse(
    long revision,
    Scene scene,
    String phase,
    List<Action> allowedActions,
    String directory,
    boolean sampleQuiz,
    String joinUrl,
    boolean qrLarge,
    Long quizLockedAt,
    Integer activeRoundNo,
    Long activePromptId,
    EventConfig config,
    ShowState.Progress progress,
    List<PersonStatus> participants,
    AttendanceBoard attendance,
    PromptRun prompt,
    List<PromptRun> quiz,
    List<OfflineRound> platform,
    List<OfflineRound> order,
    Map<String, Standing> standings,
    Scoreboard scoreboard,
    Map<Long, String> drawLabels,
    RpsGame.View rps,
    ChallengeGame.AdminView challenge) {
  public record PersonStatus(
      Participant person,
      boolean online,
      boolean submitted,
      boolean eligible,
      Answer answer,
      Integer questionPoints) {}

  public record Scoreboard(Map<Integer, Long> extras, Map<Integer, Map<Integer, Integer>> rounds,
      boolean canAnnounce) {}

  public record Standing(Ranking.Result result) {}
}
