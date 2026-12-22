package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.service.ShowViews;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ScriptController {
  private final SessionAccess access;
  private final ShowViews views;

  public ScriptController(SessionAccess access, ShowViews views) {
    this.access = access;
    this.views = views;
  }

  // The private QR is served only to a logged-in operator on the laptop.
  @GetMapping(value = "/admin/mc-qr", produces = MediaType.IMAGE_PNG_VALUE)
  public byte[] qr() {
    return views.scriptQr(access.scriptCode());
  }

  public record Invitation(String code) {}

  @PostMapping("/mc/session")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void login(@RequestBody Invitation invitation, HttpServletRequest request) {
    access.openScript(invitation.code(), request.getSession());
  }

  @GetMapping("/mc/state")
  public Map<String, Object> state(HttpServletRequest request) {
    access.requireScript(request.getSession(false));
    return views.script();
  }
}
