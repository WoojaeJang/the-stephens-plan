package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.dto.request.RoundRequests.*;
import io.github.woojaejang.stephensplan.dto.response.RevisionResponse;
import io.github.woojaejang.stephensplan.service.RoundService;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
public class RoundAdminController {
  private final RoundService rounds;

  public RoundAdminController(RoundService rounds) {
    this.rounds = rounds;
  }

  @PutMapping("/platform/rounds/{n}")
  public RevisionResponse editPlatform(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable int n,
      @RequestBody PlatformEdit body) {
    return new RevisionResponse(rounds.editPlatform(rev, n, body));
  }

  @PostMapping("/platform/rounds")
  public RevisionResponse addPlatform(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody AddRound body) {
    return new RevisionResponse(rounds.addPlatform(rev, body.unitPoints()));
  }

  @DeleteMapping("/platform/rounds/{n}")
  public RevisionResponse deletePlatform(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int n) {
    return new RevisionResponse(rounds.deletePlatform(rev, n));
  }

  @PutMapping("/order/chances")
  public RevisionResponse chooseChances(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody Choices body) {
    return new RevisionResponse(rounds.chooseChances(rev, body.choices()));
  }

  @PutMapping("/order/rounds/{n}/lineup")
  public RevisionResponse setLineup(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int n, @RequestBody Lineup body) {
    return new RevisionResponse(rounds.setLineup(rev, n, body));
  }

  @PutMapping("/order/rounds/{n}/chances/{team}")
  public RevisionResponse useChance(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable int n,
      @PathVariable int team,
      @RequestBody ChanceUse body) {
    return new RevisionResponse(rounds.setChanceUsed(rev, n, team, body.used()));
  }

  @PutMapping("/order/rounds/{n}/marks")
  public RevisionResponse mark(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int n, @RequestBody Mark body) {
    return new RevisionResponse(rounds.mark(rev, n, body));
  }

  @PutMapping("/order/rounds/{n}/penalties/{id}")
  public RevisionResponse putPenalty(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable int n,
      @PathVariable UUID id,
      @RequestBody Penalty body) {
    return new RevisionResponse(rounds.penalty(rev, n, id, body));
  }

  @DeleteMapping("/order/rounds/{n}/penalties/{id}")
  public RevisionResponse cancelPenalty(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int n, @PathVariable UUID id) {
    return new RevisionResponse(rounds.penalty(rev, n, id, null));
  }

  @PostMapping("/order/rounds/{n}/confirm")
  public RevisionResponse confirmOrder(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int n) {
    return new RevisionResponse(rounds.confirmOrder(rev, n));
  }
}
