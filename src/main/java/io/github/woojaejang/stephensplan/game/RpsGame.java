package io.github.woojaejang.stephensplan.game;

import io.github.woojaejang.stephensplan.domain.RuleViolation;
import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Like the door game, keep individual choices on the laptop only for this run.
public final class RpsGame {
  public enum Hand {
    SCISSORS, ROCK, PAPER;

    public boolean beats(Hand other) {
      return switch (this) {
        case SCISSORS -> other == PAPER;
        case ROCK -> other == SCISSORS;
        case PAPER -> other == ROCK;
      };
    }
  }

  public enum Action { OPEN, CLOSE, FINISH }
  public record Rules(boolean randomHost, boolean tiesSurvive) {}
  public record Command(UUID runId, int round, Action action, Hand hand, List<Long> volunteers) {
    public Command(UUID runId, int round, Action action, Hand hand) {
      this(runId, round, action, hand, null);
    }
  }
  public record View(int round, String phase, long remainingMs, List<Long> players,
                     Set<Long> responded, Hand host, boolean replay, int entered, boolean qualified, List<Long> reserved) {}
  public record Feedback(Hand hand, Hand host, boolean replay, boolean tiesSurvive) {}

  private final UUID runId;
  private final Rules rules;
  private final Map<Long, Hand> choices = new HashMap<>();
  private List<Long> players;
  private List<Long> entrants;
  private int round, completed;
  private final boolean qualifier;
  private String phase = "HOST";
  private Hand host;
  private boolean replay;
  private boolean retrying;
  private List<Long> reserved;
  private long deadline;

  public RpsGame(UUID runId, List<Long> ids, Rules rules, long now) {
    this(runId, ids, rules, now, false);
  }

  public RpsGame(UUID runId, List<Long> ids, Rules rules, long now, boolean qualifier) {
    this.qualifier = qualifier;
    this.runId = runId;
    this.rules = rules;
    players = List.copyOf(ids);
    entrants = players;
    if (rules.randomHost()) open(null, now);
  }

  private void open(Hand hand, long now) {
    if (reserved != null || qualified() || "OPEN".equals(phase) || rules.randomHost() != (hand == null))
      throw RuleViolation.phase();
    host = rules.randomHost() ? Hand.values()[ThreadLocalRandom.current().nextInt(3)] : hand;
    round++;
    choices.clear();
    entrants = players;
    retrying = replay;
    replay = false;
    phase = "OPEN";
    deadline = now + 15000;
  }

  private void close() {
    var survivors = players.stream().filter(id -> {
      Hand move = choices.get(id);
      return move != null && (move.beats(host) || (rules.tiesSurvive() && move == host));
    }).toList();
    replay = qualifier ? survivors.size() < 3 : survivors.isEmpty();
    if (qualifier && replay && retrying) reserved = survivors;
    if (!replay) {
      players = survivors;
      completed++;
    }
    phase = "REVEAL";
  }

  private boolean qualified() {
    return qualifier && !replay && (completed >= 2 || players.size() == 3);
  }

  private void advance(long now) {
    if ("OPEN".equals(phase) && now >= deadline) close();
  }

  private Hand revealed() { return "REVEAL".equals(phase) ? host : null; }
  private long remaining(long now) { return "OPEN".equals(phase) ? deadline - now : 0; }

  // After one unsuccessful rematch, retain every survivor and draw only the vacant places.
  private List<Long> supplement(List<Long> volunteers) {
    int missing = 3 - reserved.size();
    RuleViolation.check(volunteers != null && volunteers.size() >= missing
        && new HashSet<>(volunteers).size() == volunteers.size()
        && players.containsAll(volunteers) && Collections.disjoint(reserved, volunteers),
        "volunteers", "직전 대결 참가자 중 생존자를 제외하고 희망자를 " + missing + "명 이상 선택해 주세요.");
    var pool = new ArrayList<>(volunteers);
    Collections.shuffle(pool);
    var result = new ArrayList<>(reserved);
    result.addAll(pool.subList(0,missing));
    return List.copyOf(result);
  }

  // Only the operator ends a run. The result always comes from the current server roster.
  public synchronized List<Long> command(Command cmd, long now) {
    advance(now);
    if (!runId.equals(cmd.runId()) || cmd.round() != round || cmd.action() == null
        || cmd.action() != Action.OPEN && cmd.hand() != null) throw RuleViolation.phase();
    switch (cmd.action()) {
      case OPEN -> open(cmd.hand(), now);
      case CLOSE -> {
        if (!"OPEN".equals(phase)) throw RuleViolation.phase();
        close();
      }
      case FINISH -> {
        if (reserved != null) return supplement(cmd.volunteers());
        if (!"REVEAL".equals(phase) || replay || qualifier && !qualified()) throw RuleViolation.phase();
        return players;
      }
    }
    return List.of();
  }

  public synchronized View view(long now) {
    advance(now);
    return new View(round, phase, remaining(now), players, Set.copyOf(choices.keySet()),
        revealed(), replay, entrants.size(), qualified(), reserved);
  }

  public synchronized MobileGame.Phone phone(long id, MobileGame.Input input, long now) {
    advance(now);
    boolean out = !players.contains(id);
    if (input != null) {
      if (!runId.equals(input.runId()) || input.round() != round || out || !"OPEN".equals(phase))
        throw RuleViolation.phase();
      RuleViolation.check(input.hand() != null && input.door() == null && input.taps() == null,
          "hand", "가위, 바위, 보 중 하나를 골라 주세요.");
      choices.put(id, input.hand());
    }
    return new MobileGame.Phone(runId, TestGame.RPS, round, out ? "OUT" : reserved != null ? "FILL" : phase,
        remaining(now), 0, null, false, false,
        new Feedback(choices.get(id), entrants.contains(id) ? revealed() : null, replay, rules.tiesSurvive()), null);
  }
}
