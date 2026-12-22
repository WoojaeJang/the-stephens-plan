package io.github.woojaejang.stephensplan.domain;

import static io.github.woojaejang.stephensplan.domain.GameTypes.*;
import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.*;

public record EventConfig(
    Item practice,
    List<Item> quizItems,
    List<Choice> aggregationVote,
    List<Integer> platformUnits,
    List<OrderSpec> orderRounds,
    @JsonInclude(JsonInclude.Include.NON_NULL) List<Integer> rankPoints,
    Map<String, List<Integer>> rankPointsByGame,
    int quizFirstPoints,
    int quizStep,
    int chanceLimit,
    int authoritySeconds,
    int communicationSeconds,
    Integer orderFloor,
    String equalityText,
    String competitionText,
    String aggregationReveal,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, QuizNote> quizNotes) {
  public static final Map<String, List<Integer>> DEFAULT_POINTS = Map.of(
      "1", List.of(80, 64, 48, 32),
      "2", List.of(120, 102, 84, 66),
      "3", List.of(100, 76, 52, 28));
  private static final Map<String, List<Integer>> PREVIOUS_POINTS = Map.of(
      "1", List.of(40, 30, 20, 10),
      "2", List.of(48, 36, 24, 12),
      "3", List.of(60, 45, 30, 15));

  // Existing rehearsal databases keep a copy of the old defaults in config_json.
  public EventConfig {
    if (quizNotes == null) quizNotes = Map.of();
    // Import the old single table, retaining any explicitly customized values.
    if (rankPointsByGame == null || PREVIOUS_POINTS.equals(rankPointsByGame)) {
      rankPointsByGame = rankPoints == null || rankPoints.equals(List.of(10, 8, 6, 4))
          ? DEFAULT_POINTS : Map.of("1", rankPoints, "2", rankPoints, "3", rankPoints);
    }
    rankPoints = null;
    if (List.of(new Choice("A", "굴뚝", "MEAN"), new Choice("B", "양말", "MEDIAN"))
        .equals(aggregationVote))
      aggregationVote = List.of(new Choice("A", "나눔", "MEAN"), new Choice("B", "중심", "MEDIAN"));
    if (List.of(10, 12, 14).equals(platformUnits))
      platformUnits = List.of(10, 12, 14, 16, 18);
    if (equalityText == null || equalityText.isBlank() || "모든 조가 함께합니다.".equals(equalityText))
      equalityText = "매 게임이 끝나면 모든 테이블에서 각자 소주잔에 소주 반 잔을 따라 다 함께 원샷합니다.";
    if (competitionText == null || competitionText.isBlank() || "방금 공개한 순위에 따라 사회자가 안내합니다.".equals(competitionText))
      competitionText = "1·2위 천국도는 술이나 음료를 자유롭게 마십니다. 3·4위 연옥은 조마다 소주 페트병 한 병씩을 의리주로 나눠 마십니다.";
  }

  public record QuizNote(String cue, String explanation, String after) {}

  public record Option(String id, String label) {}

  public record Item(String key, String type, String text, List<Option> options, String correctId) {
    public void validate() {
      check(
          key != null && !key.isBlank() && text != null && !text.isBlank(),
          "item",
          "문항 키와 내용을 입력해 주세요.");
      int size = "OX".equals(type) ? 2 : "FOUR_CHOICE".equals(type) ? 4 : 0;
      check(size > 0 && options != null && options.size() == size, key, "문항 유형과 보기 수가 다릅니다.");
      Set<String> ids = new HashSet<>();
      for (Option o : options)
        check(
            o != null
                && o.id() != null
                && !o.id().isBlank()
                && ids.add(o.id())
                && o.label() != null
                && !o.label().isBlank(),
            key,
            "보기 ID와 이름을 확인해 주세요.");
      check(ids.contains(correctId), key, "정답이 보기에 없습니다.");
    }
  }

  public record Choice(String id, String label, String method) {}

  public record OrderSpec(Topic topic, Direction direction, int unitPoints) {}

  public void validate() {
    check(practice != null && "OX".equals(practice.type()), "practice", "연습 OX를 준비해 주세요.");
    practice.validate();
    check(quizItems != null && quizItems.size() == 20, "quizItems", "본게임에는 20문항이 필요합니다.");
    Set<String> keys = new HashSet<>();
    for (Item item : quizItems) {
      item.validate();
      check(keys.add(item.key()), "quizItems", "문항 키가 중복됐어요.");
    }
    check(
        aggregationVote != null && aggregationVote.size() == 2,
        "aggregationVote",
        "선택 3에 두 단어가 필요합니다.");
    Set<String> methods = new HashSet<>(), ids = new HashSet<>();
    for (Choice choice : aggregationVote) {
      check(
          choice.id() != null
              && !choice.id().isBlank()
              && ids.add(choice.id())
              && choice.label() != null
              && !choice.label().isBlank(),
          "aggregationVote",
          "서로 다른 두 보기가 필요합니다.");
      methods.add(choice.method());
    }
    check(methods.equals(Set.of("MEAN", "MEDIAN")), "aggregationVote", "평균·중앙값을 각각 배정해 주세요.");
    check(
        platformUnits != null
            && !platformUnits.isEmpty()
            && platformUnits.stream().allMatch(n -> n != null && n > 0),
        "platformUnits",
        "발판 배점을 확인해 주세요.");
    check(
        orderRounds != null
            && !orderRounds.isEmpty()
            && orderRounds.stream()
                .allMatch(r -> r.topic != null && r.direction != null && r.unitPoints > 0),
        "orderRounds",
        "정렬 주제와 배점을 확인해 주세요.");
    check(rankPointsByGame.keySet().equals(DEFAULT_POINTS.keySet()), "rankPointsByGame",
        "게임 1·2·3의 배점을 각각 입력해 주세요.");
    for (var points : rankPointsByGame.values()) {
      check(points != null && points.size() == 4 && points.stream().allMatch(n -> n != null && n >= 0)
              && points.get(0) > points.get(1) && points.get(1) > points.get(2) && points.get(2) > points.get(3),
          "rankPointsByGame", "게임마다 1위부터 4위까지 점수를 높은 순서로 입력해 주세요.");
    }
    check(
        quizFirstPoints >= 0
            && quizStep >= 0
            && chanceLimit >= 0
            && authoritySeconds > 0
            && communicationSeconds > 0,
        "settings",
        "행사 배점·시간을 확인해 주세요.");
    check(
        Set.of("VOTE_3", "RESULT_2", "END").contains(aggregationReveal),
        "aggregationReveal",
        "산식 공개 시점을 확인해 주세요.");
  }
}
