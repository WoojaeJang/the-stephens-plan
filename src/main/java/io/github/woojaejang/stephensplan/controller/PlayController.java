package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.dto.request.AnswerRequest;
import io.github.woojaejang.stephensplan.game.MobileGame;
import io.github.woojaejang.stephensplan.dto.response.*;
import io.github.woojaejang.stephensplan.service.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/play")
public class PlayController {
  private final ShowViews views;
  private final SessionAccess access;
  private final PromptService prompts;

  public PlayController(ShowViews views, SessionAccess access, PromptService prompts) {
    this.views = views;
    this.access = access;
    this.prompts = prompts;
  }

  @GetMapping("/state")
  public PlayStateResponse state(HttpServletRequest req) {
    return views.play(access.player(req.getSession(false)));
  }

  @PostMapping("/random")
  public PlayStateResponse random(@RequestBody MobileGame.Input input, HttpServletRequest req) {
    return views.play(access.player(req.getSession(false)), input);
  }

  @PostMapping("/prompts/{id}/answers")
  public AnswerReceipt submit(
      @PathVariable long id, @RequestBody AnswerRequest body, HttpServletRequest req) {
    return prompts.submit(access.player(req.getSession(false)), id, body.optionId());
  }
}
