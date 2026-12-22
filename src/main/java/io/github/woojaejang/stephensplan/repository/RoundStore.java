package io.github.woojaejang.stephensplan.repository;

import io.github.woojaejang.stephensplan.domain.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RoundStore {
  private final JdbcTemplate db;
  private final JsonData json;

  public RoundStore(JdbcTemplate db, JsonData json) {
    this.db = db;
    this.json = json;
  }

  private OfflineRound row(ResultSet r, int n) throws SQLException {
    var x = new OfflineRound();
    x.game = r.getInt("game_no");
    x.number = r.getInt("round_no");
    x.unitPoints = r.getInt("unit_points");
    x.status = r.getString("status");
    x.draft = json.read(r.getString("draft_json"), OfflineRound.Data.class);
    x.confirmed = json.read(r.getString("confirmed_json"), OfflineRound.Data.class);
    if (x.game == 1 && x.confirmed != null)
      x.status = OfflineRound.effectiveStatus(x.status, x.confirmed.endsAt);
    return x;
  }

  public List<OfflineRound> all(int game) {
    return db.query(
        "SELECT * FROM offline_round WHERE game_no=? ORDER BY round_no", this::row, game);
  }

  public OfflineRound get(int game, int n) {
    return db
        .query("SELECT * FROM offline_round WHERE game_no=? AND round_no=?", this::row, game, n)
        .stream()
        .findFirst()
        .orElseThrow(RuleViolation::missing);
  }

  public void save(OfflineRound round) {
    db.update(
        "MERGE INTO offline_round(game_no,round_no,status,unit_points,draft_json,confirmed_json)"
            + " KEY(game_no,round_no) VALUES(?,?,?,?,?,?)",
        round.game,
        round.number,
        round.status,
        round.unitPoints,
        json.write(round.draft),
        round.confirmed == null ? null : json.write(round.confirmed));
  }

  public void clearGame(int game) {
    db.update("DELETE FROM offline_round WHERE game_no=?", game);
  }

  public void delete(int game, int n) {
    db.update("DELETE FROM offline_round WHERE game_no=? AND round_no=?", game, n);
  }
}
