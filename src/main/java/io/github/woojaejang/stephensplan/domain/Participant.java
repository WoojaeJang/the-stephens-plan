package io.github.woojaejang.stephensplan.domain;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;

public record Participant(
    long id,
    String name,
    Integer teamNo,
    Attendance attendance,
    GroupType groupType,
    Integer exchangeTeamNo,
    boolean actingLeader,
    boolean staff,
    String birthDate,
    String feastDay,
    String phone,
    boolean archived,
    Long firstLoginAt,
    long sessionVersion) {
  public boolean attending() {
    return !archived && attendance == Attendance.CONFIRMED;
  }

  public Member member() {
    return new Member(id, name, teamNo);
  }

  public record Member(long id, String name, Integer teamNo) {}
}
