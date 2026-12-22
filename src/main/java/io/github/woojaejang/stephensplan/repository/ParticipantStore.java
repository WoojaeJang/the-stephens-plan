package io.github.woojaejang.stephensplan.repository;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.GameTypes.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ParticipantStore {
  private final JdbcTemplate db;

  public ParticipantStore(JdbcTemplate db) {
    this.db = db;
  }

  private Participant row(ResultSet r, int n) throws SQLException {
    var time = r.getTimestamp("first_login_at");
    return new Participant(
        r.getLong("id"),
        r.getString("name"),
        r.getObject("team_no", Integer.class),
        Attendance.valueOf(r.getString("attendance")),
        GroupType.valueOf(r.getString("group_type")),
        r.getObject("exchange_team_no", Integer.class),
        r.getBoolean("acting_leader"),
        r.getBoolean("staff"),
        r.getString("birth_date"),
        r.getString("feast_day"),
        r.getString("phone"),
        r.getBoolean("archived"),
        time == null ? null : time.getTime(),
        r.getLong("session_version"));
  }

  public List<Participant> all() {
    return db.query("SELECT * FROM participant ORDER BY id", this::row);
  }

  public Participant get(long id) {
    return db.query("SELECT * FROM participant WHERE id=?", this::row, id).stream()
        .findFirst()
        .orElseThrow(RuleViolation::missing);
  }

  public Participant lockPhone(String phone) {
    return db.query("SELECT * FROM participant WHERE phone=? FOR UPDATE", this::row, phone).stream()
        .findFirst()
        .orElseThrow(RuleViolation::ineligible);
  }

  public void create(Participant p) {
    db.update(
        "INSERT INTO"
            + " participant(name,team_no,attendance,group_type,exchange_team_no,acting_leader,staff,birth_date,feast_day,phone)"
            + " VALUES(?,?,?,?,?,?,?,?,?,?)",
        p.name(),
        p.teamNo(),
        p.attendance().name(),
        p.groupType().name(),
        p.exchangeTeamNo(),
        p.actingLeader(),
        p.staff(),
        p.birthDate(),
        p.feastDay(),
        p.phone());
  }

  public void update(Participant p) {
    db.update(
        "UPDATE participant SET"
            + " name=?,team_no=?,attendance=?,group_type=?,exchange_team_no=?,acting_leader=?,staff=?,birth_date=?,feast_day=?,phone=?"
            + " WHERE id=?",
        p.name(),
        p.teamNo(),
        p.attendance().name(),
        p.groupType().name(),
        p.exchangeTeamNo(),
        p.actingLeader(),
        p.staff(),
        p.birthDate(),
        p.feastDay(),
        p.phone(),
        p.id());
  }

  public void login(long id) {
    db.update(
        "UPDATE participant SET"
            + " first_login_at=COALESCE(first_login_at,CURRENT_TIMESTAMP),session_version=session_version+1"
            + " WHERE id=?",
        id);
  }

  public void resetAdmissions() {
    db.update("UPDATE participant SET first_login_at=NULL,session_version=session_version+1");
  }

  public void reset(long id) {
    if (db.update("UPDATE participant SET session_version=session_version+1 WHERE id=?", id) == 0)
      throw RuleViolation.missing();
  }

  public void archive(long id) {
    if (db.update("UPDATE participant SET archived=TRUE WHERE id=?", id) == 0)
      throw RuleViolation.missing();
  }
}
