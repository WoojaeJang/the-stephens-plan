package io.github.woojaejang.stephensplan.dto.request;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;

import java.util.Set;

public class RosterRequests {
  public record Input(
      String name,
      Integer teamNo,
      Attendance attendance,
      GroupType groupType,
      Integer exchangeTeamNo,
      Boolean actingLeader,
      Boolean staff,
      String birthDate,
      String feastDay,
      String phone,
      Set<String> clearFields) {}
}
