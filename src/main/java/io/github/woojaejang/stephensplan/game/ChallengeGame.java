package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;

import io.github.woojaejang.stephensplan.domain.RuleViolation;
import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import java.util.*;

// MobileGame serializes access. Only the operator can inspect others' numbers before the reveal.
public final class ChallengeGame {
  public record Move(Integer x, Integer y, Integer value) {}
  public record Feedback(int seat, int count, Move move, boolean retry) {}
  public record AdminView(int round, String phase, long remainingMs, Set<Long> answered,
                          Map<Long,Integer> choices, Set<Integer> singles) {}
  public record Scene(int durationMs, Set<Long> answered, Map<Long, Move> moves, List<Long> order,
                      List<int[]> frames, Map<Long, List<Point>> cells, boolean retry) {}
  public record Point(double x, double y) {}

  private final UUID runId;
  private final TestGame kind;
  private final List<Long> players;
  private final int limit;
  private final boolean competition;
  private final Random random;
  private final Map<Long, Move> moves = new HashMap<>();
  private final Map<Long, Integer> scores = new HashMap<>();
  private List<Long> order = List.of();
  private List<int[]> frames = List.of();
  private Map<Long, List<Point>> cells = Map.of();
  private int round = 1, duration = 3000;
  private String phase = "READY";
  private long started, deadline;
  private boolean retry;

  ChallengeGame(UUID runId, TestGame kind, List<Long> players, int limit, long now, Random random) {
    this(runId,kind,players,limit,now,random,false);
  }

  ChallengeGame(UUID runId, TestGame kind, List<Long> players, int limit, long now, Random random, boolean competition) {
    this.competition = competition;
    this.runId = runId;
    this.kind = kind;
    this.players = players; // Already shuffled, also the tie-breaker for equal scores.
    this.limit = limit;
    this.random = random;
    started = now;
    deadline = now + duration;
  }

  private void open() {
    phase = "OPEN";
    duration = competition ? MiniGames.event(kind).seconds()*1000 : kind == GREED ? 15_000 : 120_000;
    started = deadline;
    deadline = started + (kind == GREED ? random.nextInt(7500, 14501) : duration);
  }

  private void advance(long now) {
    if (now < deadline || phase.equals("DONE")) return;
    if (phase.equals("READY")) open();
    if (phase.equals("OPEN") && now >= deadline) reveal(now, false);
    if (phase.equals("REVEAL") && now >= deadline) {
      if (retry || (kind == GREED && round < 3)) {
        round++;
        retry = false;
        moves.clear();
        frames = List.of();
        cells = Map.of();
        if (kind != GREED) scores.clear();
        order = List.of();
        phase = "READY";
        started = now;
        duration = 3000;
        deadline = started + duration;
      } else phase = "DONE";
    }
  }

  private void submit(long id, Move move, long now) {
    if (move == null) throw RuleViolation.phase();
    Integer x = move.x(), y = move.y(), v = move.value();
    boolean point = x != null && y != null && v == null;
    boolean number = v != null && x == null && y == null;
    boolean valid = switch (kind) {
      case STRIKE -> point && Math.abs((long)x) <= 100 && y > 0 && y <= 100 && x*x+y*y <= 10201;
      case TERRITORY -> point && x >= 0 && x <= 1000 && y >= 0 && y <= 700;
      case UNIQUE -> number && v >= 1 && v <= 50;
      case STOPWATCH -> number && v >= 0 && v <= duration && v <= now-started+100;
      case GREED -> number && v == 1;
      default -> false;
    };
    RuleViolation.check(valid, "move", "이번 게임의 입력 범위를 확인해 주세요.");
    if (kind == GREED) {
      if (moves.containsKey(id)) return; // A retry cannot cash out a second time.
      double seconds = (now-started)/1000.0;
      int points = (int)(20*seconds + 5*seconds*seconds);
      moves.put(id, new Move(null, null, points));
      scores.merge(id, points, Integer::sum);
    } else if (kind == STOPWATCH) moves.putIfAbsent(id, move);
    else moves.put(id, move);
  }

  private Set<Integer> singleNumbers() {
    int[] counts = new int[51];
    moves.values().forEach(m -> counts[m.value()]++);
    var singles = new HashSet<Integer>();
    for (int i = 1; i <= 50; i++) if (counts[i] == 1) singles.add(i);
    return singles;
  }

  AdminView adminView(long now) {
    advance(now);
    Map<Long,Integer> choices = new HashMap<>();
    if (kind == UNIQUE) moves.forEach((id, m) -> choices.put(id, m.value()));
    return new AdminView(round, phase, remaining(now), Set.copyOf(moves.keySet()), choices,
        kind == UNIQUE ? singleNumbers() : Set.of());
  }

  void finish(int expectedRound, long now) {
    advance(now);
    if (!kind.timedChallenge() || round != expectedRound || !phase.equals("OPEN")) throw RuleViolation.phase();
    reveal(now, true);
  }

  private void reveal(long now, boolean manual) {
    phase = "REVEAL";
    started = now;
    duration = switch (kind) {
      case STRIKE -> 9000;
      case GREED -> 4500;
      case TERRITORY -> 7500;
      default -> 6500;
    };
    deadline = now + duration;
    switch (kind) {
      case STOPWATCH -> moves.forEach((id,m) -> scores.put(id, Math.abs(m.value()-7770)));
      case UNIQUE -> {
        var singles = singleNumbers();
        moves.forEach((id,m) -> { if (singles.contains(m.value())) scores.put(id,m.value()); });
      }
      case GREED -> players.forEach(id -> scores.putIfAbsent(id,0));
      case STRIKE -> frames = ChallengeField.slide(players,moves,scores);
      case TERRITORY -> cells = ChallengeField.divide(moves,scores);
      default -> throw RuleViolation.phase();
    }
    Comparator<Long> byScore = Comparator.comparingInt(scores::get);
    if (kind == GREED || kind == TERRITORY) byScore = byScore.reversed();
    order = players.stream().filter(scores::containsKey)
        .filter(id -> !competition || MiniGames.valid(kind,scores.get(id))).sorted(byScore).toList();
    // An explicit finish ranks only valid entries, even when there are fewer than requested.
    retry = !competition && !manual && order.size() < limit;
  }

  // Never send the secret explosion time to either client.
  private long remaining(long now) {
    return phase.equals("DONE") ? 0 : Math.max(0, started + duration - now);
  }

  MobileGame.Phone phone(long id, MobileGame.Input input, long now) {
    advance(now);
    if (input != null) {
      if (!phase.equals("OPEN") || !runId.equals(input.runId()) || input.round() != round
          || input.taps() != null || input.door() != null || input.hand() != null) throw RuleViolation.phase();
      submit(id,input.move(),now);
    }
    var feedback = new Feedback(players.indexOf(id), players.size(), moves.get(id), retry);
    return new MobileGame.Phone(runId,kind,round,phase,remaining(now),0,scores.get(id),false,false,null,feedback);
  }

  MobileGame.Board board(long now) {
    advance(now);
    boolean publicMoves = phase.equals("REVEAL") || phase.equals("DONE") || kind == GREED;
    var scene = new Scene(duration, Set.copyOf(moves.keySet()), publicMoves ? Map.copyOf(moves) : Map.of(),
        order, frames, cells, retry);
    return new MobileGame.Board(round,phase,remaining(now),0,players,Map.copyOf(scores),List.of(),List.of(),
        winners(),0,Set.of(),scene);
  }

  private List<Long> winners() {
    return phase.equals("DONE") ? order.subList(0, Math.min(limit, order.size())) : List.of();
  }

  MiniGames.Round result() {
    if (!competition || !"DONE".equals(phase)) throw RuleViolation.phase();
    return MiniGames.score(kind,players,scores,Map.of(),moves);
  }

  boolean agrees(List<Long> result) {
    return phase.equals("DONE") && winners().equals(result);
  }
}
