package io.github.woojaejang.stephensplan.repository;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.PromptRun.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class PromptStore {
  private final JdbcTemplate db;
  private final JsonData json;

  public PromptStore(JdbcTemplate db, JsonData json) {
    this.db = db;
    this.json = json;
  }

  private PromptRun row(ResultSet r, int n) throws SQLException {
    return new PromptRun(
        r.getLong("id"),
        r.getString("kind"),
        r.getString("item_key"),
        r.getInt("attempt_no"),
        r.getString("status"),
        json.read(r.getString("options_json"), Content.class),
        r.getString("correct_id"),
        r.getLong("last_seq"),
        json.read(r.getString("result_json"), Result.class));
  }

  public PromptRun get(long id, boolean lock) {
    return db
        .query("SELECT * FROM prompt_run WHERE id=?" + (lock ? " FOR UPDATE" : ""), this::row, id)
        .stream()
        .findFirst()
        .orElseThrow(RuleViolation::missing);
  }

  public long open(String kind, String key, Content content, String correct, int attempt) {
    var keys = new GeneratedKeyHolder();
    db.update(
        c -> {
          var p =
              c.prepareStatement(
                  "INSERT INTO"
                      + " prompt_run(kind,item_key,attempt_no,status,options_json,correct_id,opened_at)"
                      + " VALUES(?,?,?,'OPEN',?,?,CURRENT_TIMESTAMP)",
                  new String[] {"ID"});
          p.setString(1, kind);
          p.setString(2, key);
          p.setInt(3, attempt);
          p.setString(4, json.write(content));
          p.setString(5, correct);
          return p;
        },
        keys);
    return keys.getKey().longValue();
  }

  public boolean hasAnswer(long prompt, long person) {
    return db.queryForObject(
            "SELECT COUNT(*) FROM answer WHERE prompt_id=? AND participant_id=?",
            Integer.class,
            prompt,
            person)
        > 0;
  }

  public void accept(long id, long person, String option, long seq) {
    db.update(
        "INSERT INTO answer(prompt_id,participant_id,option_id,accepted_seq,accepted_at)"
            + " VALUES(?,?,?,?,CURRENT_TIMESTAMP)",
        id,
        person,
        option,
        seq);
    db.update("UPDATE prompt_run SET last_seq=? WHERE id=?", seq, id);
  }

  public List<Answer> answers(long id) {
    return db.query(
        "SELECT participant_id,option_id,accepted_seq FROM answer WHERE prompt_id=? ORDER BY"
            + " accepted_seq",
        (r, n) -> new Answer(r.getLong(1), r.getString(2), r.getLong(3)),
        id);
  }

  public void close(long id, Result result) {
    db.update(
        "UPDATE prompt_run SET status='CLOSED',closed_at=CURRENT_TIMESTAMP,result_json=? WHERE"
            + " id=?",
        json.write(result),
        id);
  }

  public void reopen(long id) {
    db.update("UPDATE prompt_run SET status='OPEN',closed_at=NULL,result_json=NULL WHERE id=?", id);
  }

  public void updateContent(long id, Content content) {
    db.update("UPDATE prompt_run SET options_json=? WHERE id=?", json.write(content), id);
  }

  public void updateResult(long id, Result result) {
    db.update("UPDATE prompt_run SET result_json=? WHERE id=?", json.write(result), id);
  }

  public Optional<PromptRun> latestRevealed(String kind) {
    return db
        .query(
            "SELECT * FROM prompt_run WHERE kind=? AND status='REVEALED' ORDER BY id DESC FETCH"
                + " FIRST 1 ROW ONLY",
            this::row,
            kind)
        .stream()
        .findFirst();
  }

  public Optional<PromptRun> latest(String kind, String key) {
    return db
        .query(
            "SELECT * FROM prompt_run WHERE kind=? AND item_key=? ORDER BY attempt_no DESC FETCH"
                + " FIRST 1 ROW ONLY",
            this::row,
            kind,
            key)
        .stream()
        .findFirst();
  }

  // Caller holds the event row and the active prompt lock, within the same transaction.
  public void clearKind(String kind) {
    db.update(
        "UPDATE event_state SET active_prompt_id=NULL WHERE id=1 AND active_prompt_id IN"
            + " (SELECT id FROM prompt_run WHERE kind=?)", kind);
    db.update("DELETE FROM answer WHERE prompt_id IN (SELECT id FROM prompt_run WHERE kind=?)", kind);
    db.update("DELETE FROM prompt_run WHERE kind=?", kind);
  }

  public void supersede(long id) {
    db.update("UPDATE prompt_run SET status='REPLACED' WHERE id=?", id);
  }

  public void reveal(long id) {
    db.update("UPDATE prompt_run SET status='REVEALED' WHERE id=?", id);
  }

  public void correct(long id, String key, Result result) {
    db.update(
        "UPDATE prompt_run SET correct_id=?,result_json=? WHERE id=?", key, json.write(result), id);
  }

  // One grouped read for all teams, including only current, scored attempts.
  public Map<Long, Integer> quizCorrectCounts(List<PromptRun> included) {
    Map<Long, Integer> counts = new HashMap<>();
    if (included.isEmpty()) return counts;
    var params = String.join(",", Collections.nCopies(included.size(), "?"));
    db.query("""
        SELECT a.participant_id, COUNT(*) AS hits
        FROM answer a JOIN prompt_run p ON p.id=a.prompt_id
        WHERE a.prompt_id IN (%s) AND a.option_id=p.correct_id
        GROUP BY a.participant_id
        """.formatted(params), r -> {
          counts.put(r.getLong("participant_id"), r.getInt("hits"));
        }, included.stream().map(PromptRun::id).toArray());
    return counts;
  }

  public List<PromptRun> quiz() {
    return db.query(
        "SELECT * FROM prompt_run WHERE kind='QUIZ' AND status<>'REPLACED' ORDER BY id", this::row);
  }
}
