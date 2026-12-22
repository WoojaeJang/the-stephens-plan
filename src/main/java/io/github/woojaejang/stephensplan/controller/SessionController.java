package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.domain.vo.PhoneNumber;
import io.github.woojaejang.stephensplan.dto.request.SessionRequests.*;
import io.github.woojaejang.stephensplan.service.ParticipantService;
import jakarta.servlet.http.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class SessionController {
  private final SessionAccess access;
  private final ParticipantService people;

  public SessionController(SessionAccess access, ParticipantService people) {
    this.access = access;
    this.people = people;
  }

  @PostMapping("/operator/session")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void operator(@RequestBody Operator body, HttpServletRequest req) {
    access.openOperator(body.key(), req.getSession());
  }

  @PostMapping("/play/session")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void player(@RequestBody Player body, HttpServletRequest req) {
    var p = people.login(new PhoneNumber(body.phone()));
    req.getSession().setAttribute("player", p);
  }
}
