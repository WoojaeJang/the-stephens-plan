package io.github.woojaejang.stephensplan.dto.response;

import static io.github.woojaejang.stephensplan.domain.GameTypes.TEAMS;

import io.github.woojaejang.stephensplan.domain.Participant;
import java.util.*;

// Only names and entry status are projected. A reconnect never changes the finish time.
public record AttendanceBoard(List<Team> teams, List<Integer> first, int entered, int total) {
  public record Team(int teamNo, List<Member> members, int entered) {}
  public record Member(String name, boolean entered) {}

  public static AttendanceBoard from(List<Participant> people, Set<Long> excluded) {
    List<Team> teams = new ArrayList<>();
    List<Integer> first = new ArrayList<>();
    long earliest = Long.MAX_VALUE;
    int entered = 0, total = 0;
    for (var team : TEAMS) {
      List<Member> members = new ArrayList<>();
      long finished = 0;
      int count = 0;
      for (var p : people) {
        if (!p.attending() || !team.equals(p.teamNo()) || excluded.contains(p.id())) continue;
        members.add(new Member(p.name(), p.firstLoginAt() != null));
        if (p.firstLoginAt() != null) {
          finished = Math.max(finished, p.firstLoginAt());
          count++;
        }
      }
      teams.add(new Team(team, members, count));
      total += members.size();
      entered += count;
      if (count > 0 && count == members.size() && finished <= earliest) {
        if (finished < earliest) first.clear();
        first.add(team);
        earliest = finished;
      }
    }
    return new AttendanceBoard(teams, first, entered, total);
  }
}
