package io.github.woojaejang.stephensplan.game;

import static io.github.woojaejang.stephensplan.domain.RuleViolation.check;

public final class PlatformGame {
  private PlatformGame() {}

  public static int points(int cap, Integer attempts, Integer successes, int unit) {
    check(
        attempts != null && attempts >= 0 && attempts <= cap,
        "attemptCount",
        "도전 인원이 공통 상한을 벗어났어요.");
    check(
        successes != null && successes >= 0 && successes <= attempts,
        "successCount",
        "성공 인원을 0부터 도전 인원 사이로 입력해 주세요.");
    return successes * unit;
  }
}
