package io.github.woojaejang.stephensplan.domain;

public class RuleViolation extends RuntimeException {
  public final int status;
  public final String code;
  public final String field;

  public RuleViolation(int status, String code, String message, String field) {
    super(message);
    this.status = status;
    this.code = code;
    this.field = field;
  }

  public static RuleViolation invalid(String field, String message) {
    return new RuleViolation(400, "INVALID_INPUT", message, field);
  }

  public static RuleViolation phase() {
    return new RuleViolation(409, "WRONG_PHASE", "현재 단계에서 진행할 수 없어요.", null);
  }

  public static RuleViolation missing() {
    return new RuleViolation(404, "NOT_FOUND", "기록을 찾을 수 없어요.", null);
  }

  public static RuleViolation login() {
    return new RuleViolation(401, "LOGIN_REQUIRED", "다시 로그인해 주세요.", null);
  }

  public static RuleViolation ineligible() {
    return new RuleViolation(403, "NOT_ELIGIBLE", "현재 참여 대상에 포함되지 않았어요.", null);
  }

  public static RuleViolation closed() {
    return new RuleViolation(409, "PROMPT_CLOSED", "이 문항의 접수가 끝났어요.", null);
  }

  public static RuleViolation locked() {
    return new RuleViolation(409, "QUIZ_LOCKED", "침묵의 정렬이 시작되어 퀴즈 결과가 확정됐어요.", null);
  }

  public static void check(boolean valid, String field, String message) {
    if (!valid) throw invalid(field, message);
  }
}
