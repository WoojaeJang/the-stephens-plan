package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.ShowState.TestGame.*;
import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import io.github.woojaejang.stephensplan.domain.RuleViolation;
import java.util.*;

// One short-lived round on the event laptop. No writes to the show or its revision for individual taps.
public final class MobileGame {
  public record Input(UUID runId, int round, Integer door, Integer taps, RpsGame.Hand hand, ChallengeGame.Move move) {
    public Input(UUID runId, int round, Integer door, Integer taps, RpsGame.Hand hand) {
      this(runId, round, door, taps, hand, null);
    }
    public Input(UUID runId, int round, Integer door, Integer taps) {
      this(runId, round, door, taps, null);
    }
  }
  public record Phone(UUID runId, TestGame kind, int round, String phase, long remainingMs,
                      int doors, Integer value, boolean auto, boolean saved, RpsGame.Feedback rps,
                      ChallengeGame.Feedback challenge) {}
  public record Board(int round, String phase, long remainingMs, int doors,
                      List<Long> players, Map<Long, Integer> positions, List<Integer> danger,
                      List<Long> dropped, List<Long> winners, int opened, Set<Long> assigned,
                      ChallengeGame.Scene challenge) {}

  public final RpsGame rps;
  private final ChallengeGame challenge;
  private final UUID runId;
  private final TestGame kind;
  private final int limit;
  private final Random random = new Random();
  private final Set<Long> eligible;
  private List<Long> players;
  private final Map<Long, Integer> positions = new HashMap<>();
  private final Set<Long> assigned = new HashSet<>();
  private final List<Integer> danger = new ArrayList<>();
  private final List<Long> dropped = new ArrayList<>();
  private final List<Long> finishers = new ArrayList<>();
  private List<Long> winners = List.of();
  private int round = 1;
  private String phase = "READY";
  private long deadline;
  private final boolean competition;
  private final Map<Long,Integer> finishTimes = new LinkedHashMap<>();

  public MobileGame(UUID runId, TestGame kind, List<Long> ids, int limit, long now) {
    this(runId, kind, ids, limit, now, new RpsGame.Rules(false, false));
  }

  public MobileGame(UUID runId, TestGame kind, List<Long> ids, int limit, long now, RpsGame.Rules rules) {
    this(runId,kind,ids,limit,now,rules,0);
  }

  public MobileGame(UUID runId, TestGame kind, List<Long> ids, int limit, long now, RpsGame.Rules rules, int slot) {
    competition = slot == 2;
    rps = kind == RPS ? new RpsGame(runId, ids, rules, now, slot == 6) : null;
    this.runId = runId;
    this.kind = kind;
    this.limit = limit;
    this.eligible = Set.copyOf(ids);
    this.players = new ArrayList<>(ids);
    Collections.shuffle(players, random); // Equal distances at the time limit use this random order.
    challenge = kind.challenge() ? new ChallengeGame(runId, kind, List.copyOf(players), limit, now, random, competition) : null;
    deadline = now + 3000;
  }

  public boolean matches(UUID id) { return runId.equals(id); }

  public synchronized ChallengeGame.AdminView challengeView(long now) {
    return kind.timedChallenge() ? challenge.adminView(now) : null;
  }

  public synchronized void finishChallenge(UUID run, int round, long now) {
    if (!kind.timedChallenge() || !matches(run)) throw RuleViolation.phase();
    challenge.finish(round, now);
  }

  private int doors() {
    return kind == RACE ? 0 : players.size() > 9 ? 4 : players.size() > 3 ? 3 : 2;
  }

  // Use the first second of the existing result window to move the last arrivals.
  private static final long RESULT_MS = 4500, PLACEMENT_MS = 1000, DOOR_STEP_MS = 500;
  private static final long PHONE_DELAY_MS = 750;

  private int openedDoors(long now) {
    if (!phase.equals("REVEAL")) return 0;
    long sinceFirstDoor = now - (deadline - RESULT_MS + PLACEMENT_MS);
    return sinceFirstDoor < 0 ? 0 : Math.min(doors(), 1 + (int) (sinceFirstDoor / DOOR_STEP_MS));
  }

  private void reveal() {
    for (long id : players) {
      if (positions.containsKey(id)) continue;
      positions.put(id, 1 + random.nextInt(doors()));
      assigned.add(id);
    }
    var occupied = new ArrayList<>(new TreeSet<>(positions.values()));
    Collections.shuffle(occupied, random);
    danger.add(occupied.getFirst());
    if (occupied.size() == 4 && random.nextBoolean()) danger.add(occupied.get(1));
    var candidates = new ArrayList<Long>();
    for (long id : players) if (danger.contains(positions.get(id))) candidates.add(id);
    // A whole crowd can pick the same door. Rescue only as many as the exact target requires.
    Collections.shuffle(candidates, random);
    dropped.addAll(candidates.subList(0, Math.min(candidates.size(), players.size() - limit)));
    phase = "REVEAL";
    deadline += RESULT_MS;
  }

  private void finishRace() {
    var order = new ArrayList<>(players);
    order.removeAll(finishers);
    order.sort(Comparator.comparingInt((Long id) -> positions.getOrDefault(id, 0)).reversed());
    if (!competition) finishers.addAll(order.subList(0, limit - finishers.size()));
    winners = List.copyOf(finishers);
    phase = "DONE";
  }

  private void advance(long now) {
    if (now < deadline || phase.equals("DONE")) return;
    if (phase.equals("READY")) {
      phase = "OPEN";
      deadline += kind == GATE ? 15000 : 30000;
    }
    if (now >= deadline && phase.equals("OPEN")) {
      if (kind == GATE) reveal();
      else finishRace();
    }
    if (now >= deadline && phase.equals("REVEAL")) {
      players.removeAll(dropped);
      if (players.size() == limit) {
        winners = List.copyOf(players);
        phase = "DONE";
      } else {
        round++;
        positions.clear();
        assigned.clear();
        danger.clear();
        dropped.clear();
        phase = "OPEN";
        deadline = now + 15000;
      }
    }
  }

  public synchronized Phone phone(long id, Input input, long now) {
    if (!eligible.contains(id)) {
      if (input != null) throw RuleViolation.ineligible();
      return null;
    }
    if (challenge != null) return challenge.phone(id, input, now);
    if (input != null && input.move() != null) throw RuleViolation.phase();
    if (rps != null) return rps.phone(id, input, now);
    advance(now);
    if (input != null) {
      if (input.hand() != null) throw RuleViolation.phase();
      if (!matches(input.runId()) || input.round() != round || !phase.equals("OPEN")
          || !players.contains(id)) throw RuleViolation.phase();
      if (kind == GATE) {
        RuleViolation.check(input.door() != null && input.door() >= 1 && input.door() <= doors()
            && input.taps() == null, "door", "현재 열린 문 번호를 골라 주세요.");
        positions.put(id, input.door());
      } else {
        RuleViolation.check(input.door() == null && input.taps() != null && input.taps() >= 0
            && input.taps() <= 100, "taps", "이동 거리를 확인해 주세요.");
        // Cumulative distance makes retries and out-of-order batches idempotent.
        int distance = positions.merge(id, input.taps(), Math::max);
        if (distance == 100 && !finishers.contains(id)) {
          finishers.add(id);
          finishTimes.put(id, (int)(now - (deadline-30000)));
        }
        if (finishers.size() == limit) finishRace();
      }
    }
    // Show the final door immediately, but let the projector open it before the phone gives a verdict.
    if (phase.equals("REVEAL") && players.contains(id) && positions.get(id) > openedDoors(now - PHONE_DELAY_MS))
      return new Phone(runId, kind, round, "PLACED", 0, doors(), positions.get(id), assigned.contains(id), false, null, null);
    boolean out = !players.contains(id) || dropped.contains(id);
    boolean saved = !out && danger.contains(positions.get(id));
    return new Phone(runId, kind, round, out ? "OUT" : phase, Math.max(0, deadline - now),
        doors(), positions.get(id), assigned.contains(id), saved, null, null);
  }

  public synchronized Board board(long now) {
    if (challenge != null) return challenge.board(now);
    advance(now);
    // Stable distance sorting on the display must keep the actual order at 100 m.
    var lanes = new ArrayList<>(players);
    if (kind == RACE && !finishers.isEmpty()) {
      lanes.removeAll(finishers);
      lanes.addAll(0, finishers);
    }
    return new Board(round, phase, phase.equals("DONE") ? 0 : Math.max(0, deadline - now), doors(),
        List.copyOf(lanes), Map.copyOf(positions), List.copyOf(danger), List.copyOf(dropped), winners,
        openedDoors(now), Set.copyOf(assigned), null);
  }

  public synchronized MiniGames.Round result() {
    if (challenge != null) return challenge.result();
    if (!competition || kind != RACE || !"DONE".equals(phase)) throw RuleViolation.phase();
    var order = new ArrayList<>(finishers);
    for (long id : players) if (!finishTimes.containsKey(id)) order.add(id);
    return MiniGames.score(kind,order,positions,finishTimes,Map.of());
  }

  public synchronized boolean agrees(List<Long> result) {
    if (challenge != null) return challenge.agrees(result);
    return phase.equals("DONE") && winners.equals(result);
  }
}
