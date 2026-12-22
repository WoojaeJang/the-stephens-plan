package io.github.woojaejang.stephensplan.repository;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.GameTypes.Scene;
import java.sql.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ShowStore {
  private final JdbcTemplate db;
  private final JsonData json;

  public ShowStore(JdbcTemplate db, JsonData json) {
    this.db = db;
    this.json = json;
  }

  private ShowState row(ResultSet r, int n) throws SQLException {
    ShowState s = new ShowState();
    s.revision = r.getLong("admin_rev");
    s.scene = Scene.valueOf(r.getString("scene"));
    s.activePromptId = r.getObject("active_prompt_id", Long.class);
    s.activeRoundNo = r.getObject("active_round_no", Integer.class);
    var time = r.getTimestamp("quiz_locked_at");
    s.quizLockedAt = time == null ? null : time.getTime();
    s.config = json.read(r.getString("config_json"), EventConfig.class);
    s.progress = json.read(r.getString("progress_json"), ShowState.Progress.class);
    s.display = json.map(r.getString("display_json"));
    if (s.scene == Scene.PLATFORM)
      s.progress.phase = OfflineRound.effectiveStatus(s.progress.phase, s.display.get("endsAt"));
    s.restoreDrawSlots();
    return s;
  }

  public boolean exists() {
    return db.queryForObject("SELECT COUNT(*) FROM event_state", Integer.class) > 0;
  }

  public void initialize(EventConfig config) {
    db.update(
        "INSERT INTO event_state(id,admin_rev,scene,config_json,progress_json,display_json)"
            + " VALUES(1,0,'LOBBY',?,?,?)",
        json.write(config),
        json.write(ShowState.Progress.fresh()),
        "{}");
  }

  public void saveConfig(EventConfig config) {
    db.update("UPDATE event_state SET config_json=? WHERE id=1", json.write(config));
  }

  public ShowState read() {
    return db.queryForObject("SELECT * FROM event_state WHERE id=1", this::row);
  }

  public ShowState lock() {
    return db.queryForObject("SELECT * FROM event_state WHERE id=1 FOR UPDATE", this::row);
  }

  public ShowState lockForChange(long rev) {
    var s = lock();
    if (s.revision != rev)
      throw new RuleViolation(409, "STALE_REVISION", "다른 조작이 먼저 저장됐어요. 새 상태를 확인해 주세요.", null);
    return s;
  }

  public long saveNext(ShowState s) {
    s.revision++;
    db.update(
        "UPDATE event_state SET"
            + " admin_rev=?,scene=?,active_prompt_id=?,active_round_no=?,quiz_locked_at=?,progress_json=?,display_json=?"
            + " WHERE id=1",
        s.revision,
        s.scene.name(),
        s.activePromptId,
        s.activeRoundNo,
        s.quizLockedAt == null ? null : Timestamp.from(Instant.ofEpochMilli(s.quizLockedAt)),
        json.write(s.progress),
        json.write(s.display));
    return s.revision;
  }
}
