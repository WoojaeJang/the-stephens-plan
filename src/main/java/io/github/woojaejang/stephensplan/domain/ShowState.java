package io.github.woojaejang.stephensplan.domain;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.woojaejang.stephensplan.domain.Participant.Member;
import io.github.woojaejang.stephensplan.game.Ranking;
import io.github.woojaejang.stephensplan.game.RpsGame;
import java.util.*;

public class ShowState {
  public long revision;
  public Scene scene = Scene.LOBBY;
  public Long activePromptId, quizLockedAt;
  public Integer activeRoundNo;
  public EventConfig config;
  public Progress progress = new Progress();
  public Map<String, Object> display = new LinkedHashMap<>();

  public static class Progress {
    public String phase = "READY", joinUrl, quizMethod;
    public int quizNumber, lastDrawId;
    public Set<String> confirmedVotes = new LinkedHashSet<>();
    public Set<String> pendingResults = new LinkedHashSet<>();
    public Map<Integer, Integer> roundNumbers = new LinkedHashMap<>();
    // Inclusive scoring boundary. Moving the projector or browsing older records never changes it.
    public Map<Integer, Integer> gameEnds = new LinkedHashMap<>();
    // One event-wide default. Only revealed prompts keep a separate copy.
    public Set<Long> exclusions;
    @JsonAlias("savedVoteExclusions")
    public Map<String, Set<Long>> promptExclusions = new LinkedHashMap<>();
    public Map<String, String> votes = new LinkedHashMap<>();
    public List<PracticeTeam> practice = new ArrayList<>();
    public List<QuestionLeader> practiceTop = new ArrayList<>();
    public Set<UUID> practiceAwards = new LinkedHashSet<>();
    public Map<Integer, Long> appointees = new LinkedHashMap<>();
    public Map<Integer, List<Member>> members = new LinkedHashMap<>();
    public Map<Integer, ChanceType> chances = new LinkedHashMap<>();
    public Map<Long, Integer> quizTotals = new LinkedHashMap<>();
    public List<Integer> tiePriority;
    public int scoringVersion;
    public List<ExtraPoints> extraPoints = new ArrayList<>();
    public PointsNotice pointsNotice;

    public static Progress fresh() {
      var progress = new Progress();
      progress.exclusions = new LinkedHashSet<>();
      progress.scoringVersion = SCORING_VERSION;
      progress.drawPriority();
      return progress;
    }

    public void drawPriority() {
      tiePriority = new ArrayList<>(TEAMS);
      Collections.shuffle(tiePriority);
    }

    public Map<String, List<Integer>> tieOrders = new LinkedHashMap<>();
    public Map<String, List<Ranking.Row>> published = new LinkedHashMap<>();
    public Set<String> dirty = new LinkedHashSet<>();
    public Integer activeBonusId;
    // Lives only while the rehearsal is on screen, outside the prize history.
    public CollapseTest collapseTest;
    public List<Draw> draws = new ArrayList<>();
    // Legacy saves kept separate lists for votes and draws.
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) public Set<Long> drawExclusions;
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) public Set<Long> voteExclusions;
    public List<PublicScene> completedScenes = new ArrayList<>();
    public Integer reviewing;
  }

  public static final int SCORING_VERSION = 2;

  public record ExtraPoints(UUID id, List<Integer> teams, long points, String reason, long createdAt) {}
  // Only this brief, public part of an award is visible on the projector.
  public record PointsNotice(long revision, List<Integer> teams, long points, long until) {}

  public record QuestionLeader(String name, Integer teamNo, int points) {}
  // Older rehearsals stored only teamNo and points.
  public record PracticeTeam(int teamNo, int points, Integer count, Integer bonus) {
    public PracticeTeam {
      if (count == null) count = 0;
      if (bonus == null) bonus = 0;
    }
  }

  public record PublicScene(Scene scene, String phase, Map<String, Object> data, Map<String, Object> board) {
    public PublicScene(Scene scene, String phase, Map<String, Object> data) {
      this(scene, phase, data, Map.of());
    }
  }

  public void rememberScene(Map<String, Object> board) {
    var data = new LinkedHashMap<>(display);
    data.remove("qrLarge");
    // The operator can revisit the individual, team and cumulative results separately.
    progress.completedScenes.removeIf(previous -> previous.scene() == scene
        && (!scene.hasCumulativeTable() || previous.phase().equals(progress.phase)));
    progress.completedScenes.add(new PublicScene(scene, progress.phase, data, board));
  }

  public static class Draw {
    public int id, game, slot, bonusNo, setupVersion;
    public Integer courseIndex;
    public PrizeSeries series;
    public UUID runId, displayId;

    public String drawState() {
      return finished() ? "CONFIRMED" : running() ? "RUNNING" : "READY";
    }

    public boolean running() {
      return runId != null && !finished();
    }

    public boolean finished() {
      return winner != null || (series != null && !series.awards.isEmpty());
    }

    public List<Member> members = new ArrayList<>();
    public Set<Long> excluded = new LinkedHashSet<>();
    public Long winner;
  }

  public enum TestGame {
    // A saved rehearsal can still contain the former test names.
    @com.fasterxml.jackson.annotation.JsonAlias({"INVITATION", "VAULT"}) COLLAPSE,
    GATE, RACE, TAIL, ESCAPE, CROWN, RPS,
    STRIKE, STOPWATCH, GREED, UNIQUE, TERRITORY,
    @com.fasterxml.jackson.annotation.JsonAlias("STARS") BLACK_HOLE;

    public boolean timedChallenge() {
      return this == STRIKE || this == STOPWATCH || this == UNIQUE || this == TERRITORY;
    }

    public boolean challenge() { return this == GREED || timedChallenge(); }

    public boolean interactive() { return this == GATE || this == RACE || this == RPS || challenge(); }
  }

  // Keep the original test state and default so saved collapse rehearsals still load.
  public static class CollapseTest extends Draw {
    public TestGame testGame = TestGame.COLLAPSE;
    public static final int CAPACITY = 15 * 15;
    public int survivorLimit = 1;
    public RpsGame.Rules rpsRules = new RpsGame.Rules(false, false);
    public List<Long> survivors = List.of();
    public boolean noWinner;

    @Override
    public boolean finished() {
      return super.finished() || !survivors.isEmpty() || noWinner;
    }

    public int maxLimit() {
      int available = Math.max(1, Math.min(CAPACITY, members.size() - excluded.size()) - 1);
      return testGame == TestGame.UNIQUE ? Math.min(50, available) : available;
    }
  }

  // Old saves used DRAW_1..3 for the game, with two regular draws in insertion order.
  // Convert on read so opening an existing rehearsal never needs a reset.
  public void restoreDrawSlots() {
    if (progress.draws.isEmpty() || progress.draws.stream().anyMatch(d -> d.slot > 0)) return;
    int[] last = {0, 1, 3, 5};
    for (int game : List.of(1, 2, 3)) {
      var draws = progress.draws.stream().filter(d -> d.bonusNo == 0 && d.game == game).toList();
      if (draws.isEmpty()) continue;
      // Older rehearsals could have extra attempts. Keep them in history without taking another game's slot.
      draws.getFirst().slot = last[game];
      if (draws.size() > 1) draws.getLast().slot = ++last[game];
    }
    if (scene.draw()) scene = savedDrawScene(scene, display, last);
    progress.completedScenes.replaceAll(old -> old.scene().draw()
        ? new PublicScene(savedDrawScene(old.scene(), old.data(), last), old.phase(), old.data(), old.board())
        : old);
  }

  private Scene savedDrawScene(Scene old, Map<String, Object> data, int[] last) {
    int latest = last[old.drawSlot()];
    int slot = data.get("slot") instanceof Number n ? Math.min(n.intValue(), latest) : latest;
    data.put("slot", slot);
    return Scene.valueOf("DRAW_" + slot);
  }

  public Draw currentDraw() {
    if (progress.collapseTest != null) return progress.collapseTest;
    if (progress.activeBonusId == null && !scene.draw()) return null;
    return progress.draws.reversed().stream()
        .filter(d -> progress.activeBonusId != null
            ? d.id == progress.activeBonusId && d.bonusNo > 0
            : d.slot == scene.drawSlot() && d.bonusNo == 0)
        .findFirst().orElse(null);
  }

  public void restoreExclusions() {
    if (progress.exclusions != null) return;
    var draw = currentDraw();
    if (draw == null && !progress.draws.isEmpty()) draw = progress.draws.getLast();
    var previous = progress.drawExclusions;
    if (previous == null || draw instanceof CollapseTest)
      previous = draw == null ? Set.of() : draw.excluded;
    if (scene.vote() && progress.voteExclusions != null) {
      if (Set.of("REVEALED", "TIED", "ELECTION", "APPOINTED").contains(progress.phase))
        progress.promptExclusions.put(scene.name(), progress.voteExclusions);
      else if (progress.activeBonusId == null) previous = progress.voteExclusions;
    }
    // Practice on older versions included all answers.
    progress.promptExclusions.putIfAbsent("PRACTICE", Set.of());
    progress.exclusions = new LinkedHashSet<>(previous);
  }

  public void setExcluded(long id, boolean excluded) {
    if (excluded ? progress.exclusions.add(id) : progress.exclusions.remove(id)) {
      progress.confirmedVotes.clear();
      if (scene.vote() && "VOTERS_CONFIRMED".equals(progress.phase)) show("READY", Map.of());
    }
  }

  public boolean countsRound(OfflineRound round) {
    return round.number <= progress.gameEnds.getOrDefault(round.game, Integer.MAX_VALUE);
  }

  public boolean preparingGame() {
    return (scene == Scene.PLATFORM || scene == Scene.QUIZ || scene == Scene.SILENT_ORDER)
        && activeRoundNo == null && Set.of("SETUP", "RULES").contains(progress.phase);
  }

  public void show(String phase, Map<String, Object> data) {
    progress.phase = phase;
    display = new LinkedHashMap<>(data);
  }

  public List<Member> members(int game) {
    return progress.members.getOrDefault(game, List.of());
  }

  public int cap(int game) {
    return TEAMS.stream()
        .mapToInt(t -> (int) members(game).stream().filter(m -> t.equals(m.teamNo())).count())
        .min()
        .orElse(0);
  }
}
