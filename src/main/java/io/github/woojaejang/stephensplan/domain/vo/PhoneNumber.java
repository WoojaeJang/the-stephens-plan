package io.github.woojaejang.stephensplan.domain.vo;

import io.github.woojaejang.stephensplan.domain.RuleViolation;

public record PhoneNumber(String value) {
  public PhoneNumber {
    value = value == null ? "" : value.replaceAll("[\\s-]", "");
    RuleViolation.check(value.matches("[0-9]{11}"), "phone", "전화번호 숫자 11자리를 확인해 주세요.");
  }
}
