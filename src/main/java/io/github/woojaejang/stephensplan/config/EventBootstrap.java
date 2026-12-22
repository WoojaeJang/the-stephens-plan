package io.github.woojaejang.stephensplan.config;

import io.github.woojaejang.stephensplan.domain.*;
import io.github.woojaejang.stephensplan.dto.request.RosterRequests.Input;
import io.github.woojaejang.stephensplan.repository.*;
import io.github.woojaejang.stephensplan.service.ParticipantService;
import io.github.woojaejang.stephensplan.service.PromptService;
import io.github.woojaejang.stephensplan.service.ScoreService;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class EventBootstrap implements ApplicationRunner {
  private final ShowStore shows;
  private final ParticipantService people;
  private final JsonData json;
  private final Path directory;
  private final PromptService prompts;
  private final ScoreService scores;
  private boolean sampleQuiz;

  public boolean sampleQuiz() {
    return sampleQuiz;
  }

  public Path directory() {
    return directory;
  }

  public EventBootstrap(
      ShowStore shows,
      ParticipantService people,
      JsonData json,
      PromptService prompts,
      ScoreService scores,
      @Value("${app.data-dir}") String dir) {
    this.shows = shows;
    this.people = people;
    this.json = json;
    this.prompts = prompts;
    this.scores = scores;
    directory = Path.of(dir).toAbsolutePath().normalize();
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    if (shows.exists()) {
      var state = shows.lock();
      sampleQuiz = usesSampleQuiz(state.config);
      boolean oldRoster = state.progress.exclusions == null;
      if (oldRoster) people.restoreExclusions(state);
      boolean oldScores = state.progress.tiePriority == null
          || state.progress.scoringVersion < ShowState.SCORING_VERSION;
      if (oldScores) {
        state.config.validate();
        scores.upgradeScores(state);
        shows.saveConfig(state.config);
      }
      if (oldRoster || oldScores) shows.saveNext(state);
      prompts.restoreLegacyVote();
      return;
    }
    Files.createDirectories(directory);
    if (directory.getFileName().toString().equals("rehearsal")) prepareRehearsal();
    var config = json.read(read("event.json"), EventConfig.class);
    config.validate();
    sampleQuiz = usesSampleQuiz(config);
    var roster = json.read(read("roster.json"), Input[].class);
    if (roster == null || roster.length == 0)
      throw new IllegalArgumentException("roster.json에 참가자를 한 명 이상 입력해 주세요.");
    for (int i = 0; i < roster.length; i++) {
      try {
        people.insert(roster[i]);
      } catch (RuleViolation e) {
        throw new IllegalArgumentException(
            "roster.json " + (i + 1) + "행 · " + e.field + " · " + e.getMessage());
      }
    }
    shows.initialize(config);
  }

  private boolean usesSampleQuiz(EventConfig config) throws Exception {
    try (var in = new ClassPathResource("rehearsal/event.json").getInputStream()) {
      var example = json.read(new String(in.readAllBytes(), StandardCharsets.UTF_8), EventConfig.class);
      return example.quizItems().equals(config.quizItems());
    }
  }

  private void prepareRehearsal() throws Exception {
    Path event = directory.resolve("event.json");
    if (Files.notExists(event)) {
      try (var in = new ClassPathResource("rehearsal/event.json").getInputStream()) {
        Files.copy(in, event);
      }
    }
    // Generate local test data without packaging any roster file.
    Path file = directory.resolve("roster.json");
    if (Files.exists(file)) return;
    String[] labels = {"가온", "누리", "다온", "라온"};
    var sample = new Input[42];
    for (int i = 0; i < sample.length; i++) {
      int team = i % 4 + 1;
      boolean exchange = i < 28;
      sample[i] =
          new Input(
              String.format(Locale.ROOT, "%s %02d", labels[team - 1], i / 4 + 1),
              team,
              GameTypes.Attendance.CONFIRMED,
              exchange ? GameTypes.GroupType.EXCHANGE : GameTypes.GroupType.ADDITIONAL,
              exchange ? team : null,
              i < 4,
              i >= 4 && i < 8,
              LocalDate.of(1993 + i % 12, 1 + i % 12, 1 + i % 27).toString(),
              null,
              String.format(Locale.ROOT, "010%08d", i + 1),
              null);
    }
    Files.writeString(file, json.write(sample), StandardOpenOption.CREATE_NEW);
  }

  private String read(String name) throws Exception {
    return Files.readString(directory.resolve(name), StandardCharsets.UTF_8)
        .replaceFirst("^\uFEFF", "");
  }
}
