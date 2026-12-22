package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.domain.*;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SessionAccess {
  private final String key;
  private final String scriptCode = java.util.UUID.randomUUID().toString();

  public SessionAccess(
      @Value("${app.operator-key:}") String key, @Value("${app.data-dir}") String directory) {
    if (key.isBlank()
        && !Path.of(directory).normalize().getFileName().toString().equals("rehearsal"))
      throw new IllegalStateException("본행사 운영 키 STEPHENS_OPERATOR_KEY를 설정해 주세요.");
    this.key = key.isBlank() ? "rehearsal" : key;
  }

  public void openOperator(String input, HttpSession session) {
    if (input == null
        || !MessageDigest.isEqual(
            key.getBytes(StandardCharsets.UTF_8), input.getBytes(StandardCharsets.UTF_8)))
      throw RuleViolation.login();
    session.setAttribute("operator", true);
  }

  String scriptCode() {
    return scriptCode;
  }

  void openScript(String code, HttpSession session) {
    if (!scriptCode.equals(code)) throw RuleViolation.login();
    session.setAttribute("script", true);
  }

  void requireScript(HttpSession session) {
    if (session == null || !Boolean.TRUE.equals(session.getAttribute("script")))
      requireOperator(session);
  }

  public void requireOperator(HttpSession session) {
    if (session == null || !Boolean.TRUE.equals(session.getAttribute("operator")))
      throw RuleViolation.login();
  }

  public PlayerSession player(HttpSession session) {
    if (session == null || !(session.getAttribute("player") instanceof PlayerSession p))
      throw RuleViolation.login();
    return p;
  }
}
