package io.github.woojaejang.stephensplan.service;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.domain.vo.PhoneNumber;
import io.github.woojaejang.stephensplan.dto.request.RosterRequests.Input;
import io.github.woojaejang.stephensplan.dto.response.AttendanceBoard;
import io.github.woojaejang.stephensplan.repository.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ParticipantService {
  private final ParticipantStore people;
  private final ShowStore shows;
  private final ShowCommands commands;
  private final Map<Long, Long> seen = new ConcurrentHashMap<>();

  public ParticipantService(ParticipantStore people, ShowStore shows, ShowCommands commands) {
    this.people = people;
    this.shows = shows;
    this.commands = commands;
  }

  public boolean online(long id) {
    return seen.getOrDefault(id, 0L) > System.currentTimeMillis() - 15000;
  }

  public boolean eligible(Participant p, ShowState s) {
    if (s.scene == Scene.QUIZ && !"SETUP".equals(s.progress.phase))
      return s.members(2).stream().anyMatch(m -> m.id() == p.id());
    return p.attending() && (s.scene != Scene.PRACTICE || !s.progress.exclusions.contains(p.id()));
  }

  @Transactional
  public PlayerSession login(PhoneNumber number) {
    var p = people.lockPhone(number.value());
    if (!p.attending() && !eligible(p, shows.read())) throw RuleViolation.ineligible();
    people.login(p.id());
    seen.put(p.id(), System.currentTimeMillis());
    return new PlayerSession(p.id(), p.sessionVersion() + 1);
  }

  public Participant current(PlayerSession session) {
    var p = people.get(session.participantId());
    if (p.sessionVersion() != session.version()) throw RuleViolation.login();
    seen.put(p.id(), System.currentTimeMillis());
    return p;
  }

  public long create(long rev, Input input) {
    return commands.change(rev, s -> {
      insert(input);
      recheckVoters(s);
    });
  }

  public void insert(Input input) {
    write(null, input);
  }

  public long edit(long rev, long id, Input input) {
    return commands.change(rev, s -> {
      write(people.get(id), input);
      recheckVoters(s);
    });
  }

  public long archive(long rev, long id) {
    return commands.change(rev, s -> {
      people.archive(id);
      recheckVoters(s);
    });
  }

  private void recheckVoters(ShowState s) {
    refreshCandidates(s);
    s.progress.confirmedVotes.clear();
    if (s.scene.vote() && "VOTERS_CONFIRMED".equals(s.progress.phase))
      s.show("READY", Map.of());
  }

  public void restoreExclusions(ShowState s) {
    s.restoreExclusions();
    // An older save may already be showing a partially edited game lineup.
    if (s.preparingGame() && s.progress.activeBonusId == null
        && s.progress.members.containsKey(s.scene.game())) {
      var selected = s.members(s.scene.game()).stream().map(Participant.Member::id).toList();
      for (var p : people.all())
        if (p.attending() && p.teamNo() != null) s.setExcluded(p.id(), !selected.contains(p.id()));
    }
  }

  void refreshCandidates(ShowState s) {
    if (!s.preparingGame()) return;
    s.progress.members.put(s.scene.game(), people.all().stream()
        .filter(p -> p.attending() && p.teamNo() != null && !s.progress.exclusions.contains(p.id()))
        .map(Participant::member).toList());
  }

  AttendanceBoard attendance(ShowState s) {
    return AttendanceBoard.from(people.all(), s.progress.exclusions);
  }

  void resetAdmissions() {
    people.resetAdmissions();
    seen.clear();
  }

  public long reset(long rev, long id) {
    return commands.change(
        rev,
        s -> {
          people.reset(id);
          seen.remove(id);
        });
  }

  private <T> T pick(Set<String> clear, String field, T next, T old) {
    if (clear.contains(field)) {
      check(next == null, field, "값 입력과 지우기는 동시에 할 수 없어요.");
      return null;
    }
    return next == null ? old : next;
  }

  private void write(Participant old, Input x) {
    var clear = x.clearFields() == null ? Set.<String>of() : x.clearFields();
    check(
        Set.of("teamNo", "exchangeTeamNo", "birthDate", "feastDay", "phone").containsAll(clear),
        "clearFields",
        "지울 수 없는 필드가 있어요.");
    String name = x.name() != null ? x.name().trim() : old == null ? "" : old.name();
    check(!name.isEmpty() && name.length() <= 100, "name", "이름을 확인해 주세요.");
    Integer team = pick(clear, "teamNo", x.teamNo(), old == null ? null : old.teamNo());
    Integer exchange =
        pick(
            clear, "exchangeTeamNo", x.exchangeTeamNo(), old == null ? null : old.exchangeTeamNo());
    check(team == null || TEAMS.contains(team), "teamNo", "1~4조 중에서 선택해 주세요.");
    check(exchange == null || TEAMS.contains(exchange), "exchangeTeamNo", "교류조를 확인해 주세요.");
    var group =
        x.groupType() != null
            ? x.groupType()
            : old == null ? GroupType.ADDITIONAL : old.groupType();
    if (group == GroupType.ADDITIONAL) exchange = null;
    var leader = x.actingLeader() != null ? x.actingLeader() : old != null && old.actingLeader();
    check(!leader || exchange != null, "actingLeader", "임시조장의 교류조를 선택해 주세요.");
    var phone = pick(clear, "phone", x.phone(), old == null ? null : old.phone());
    if (phone != null && !phone.isBlank()) phone = new PhoneNumber(phone).value();
    else phone = null;
    var birth = pick(clear, "birthDate", x.birthDate(), old == null ? null : old.birthDate());
    var feast = pick(clear, "feastDay", x.feastDay(), old == null ? null : old.feastDay());
    try {
      if (birth != null) LocalDate.parse(birth);
    } catch (DateTimeException e) {
      throw RuleViolation.invalid("birthDate", "생년월일을 확인해 주세요.");
    }
    try {
      if (feast != null) MonthDay.parse("--" + feast);
    } catch (DateTimeException e) {
      throw RuleViolation.invalid("feastDay", "축일을 월-일로 입력해 주세요.");
    }
    var p =
        new Participant(
            old == null ? 0 : old.id(),
            name,
            team,
            x.attendance() != null
                ? x.attendance()
                : old == null ? Attendance.CONFIRMED : old.attendance(),
            group,
            exchange,
            leader,
            x.staff() != null ? x.staff() : old != null && old.staff(),
            birth,
            feast,
            phone,
            false,
            null,
            0);
    try {
      if (old == null) people.create(p);
      else people.update(p);
    } catch (DuplicateKeyException e) {
      throw RuleViolation.invalid("phone", "이미 등록된 전화번호입니다.");
    }
  }
}
