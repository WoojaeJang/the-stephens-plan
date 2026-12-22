package io.github.woojaejang.stephensplan.domain;

import java.util.List;

public final class GameTypes {
  private GameTypes() {}

  public static final List<Integer> TEAMS = List.of(1, 2, 3, 4);

  public enum Scene {
    LOBBY,
    ATTENDANCE,
    PRACTICE,
    VOTE_1,
    VOTE_2,
    PLATFORM,
    RESULT_1,
    DRAW_1(1),
    DRAW_2(2),
    VOTE_3,
    QUIZ,
    RESULT_2,
    DRAW_3(3),
    DRAW_4(4),
    CHOICE_4,
    SILENT_ORDER,
    RESULT_3,
    DRAW_5(5),
    DRAW_6(6),
    FINAL,
    END;

    private final int drawSlot;

    Scene() {
      this(0);
    }

    Scene(int drawSlot) {
      this.drawSlot = drawSlot;
    }

    public int drawSlot() {
      return drawSlot;
    }

    public boolean vote() {
      return this == VOTE_1 || this == VOTE_2 || this == VOTE_3;
    }

    public boolean prompt() {
      return vote() || this == PRACTICE || this == QUIZ;
    }

    public int game() {
      if (draw()) return (drawSlot + 1) / 2;
      return switch (this) {
        case PLATFORM, RESULT_1 -> 1;
        case QUIZ, RESULT_2 -> 2;
        case SILENT_ORDER, RESULT_3 -> 3;
        default -> 0;
      };
    }

    public boolean draw() {
      return drawSlot != 0;
    }

    public boolean hasCumulativeTable() {
      return this == RESULT_1 || this == RESULT_2;
    }

    public boolean result() {
      return this == RESULT_1 || this == RESULT_2 || this == RESULT_3 || this == FINAL;
    }
  }

  public enum Action {
    NEXT,
    SHOW_RULES,
    SHOW_INDIVIDUAL,
    START_GAME,
    START_TIMER,
    STOP_TIMER,
    EDIT_OFFICERS,
    CONFIRM_VOTERS,
    RECHECK_VOTERS,
    OPEN_PROMPT,
    CLOSE_PROMPT,
    REVEAL,
    REVOTE,
    START_ROUND,
    NEXT_ENTRANT,
    OPEN_CHANCE,
    SKIP_ROUND,
    END_GAME
  }

  public enum Attendance {
    CONFIRMED,
    PENDING,
    ABSENT
  }

  public enum GroupType {
    EXCHANGE,
    ADDITIONAL
  }

  public enum Topic {
    AGE,
    BIRTH_MONTH,
    QUIZ_SCORE,
    PHONE_LAST,
    FIRST_LOGIN
  }

  public enum Direction {
    ASC,
    DESC
  }

  public enum Verdict {
    O,
    X
  }

  public enum ChanceType {
    AUTHORITY,
    COMMUNICATION
  }

  public enum AttemptSource {
    AUTO,
    MANUAL
  }

  public enum PlatformOperation {
    SAVE_DRAFT,
    CONFIRM_ATTEMPTS,
    CONFIRM_RESULTS,
    CORRECT
  }
}
