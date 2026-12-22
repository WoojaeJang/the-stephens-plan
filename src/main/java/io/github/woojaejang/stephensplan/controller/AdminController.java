package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.domain.ShowState.TestGame;
import io.github.woojaejang.stephensplan.domain.PrizeSeries;
import io.github.woojaejang.stephensplan.game.RpsGame;
import io.github.woojaejang.stephensplan.dto.request.RosterRequests.Input;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.*;
import io.github.woojaejang.stephensplan.dto.response.*;
import io.github.woojaejang.stephensplan.service.*;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
  private final ShowViews views;
  private final ShowService show;
  private final PromptService prompts;
  private final ParticipantService people;

  public AdminController(
      ShowViews views, ShowService show, PromptService prompts, ParticipantService people) {
    this.views = views;
    this.show = show;
    this.prompts = prompts;
    this.people = people;
  }

  @GetMapping("/state")
  public AdminStateResponse state() {
    return views.admin();
  }

  @GetMapping("/games/{game}/rounds/{n}")
  public RoundDetailResponse round(@PathVariable int game, @PathVariable int n) {
    return views.round(game, n);
  }

  @PostMapping("/flow")
  public RevisionResponse flow(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody Flow body) {
    return new RevisionResponse(show.applyFlow(rev, body.action()));
  }

  @PostMapping("/display/qr-toggle")
  public RevisionResponse toggleQr(@RequestHeader("X-Admin-Revision") long rev) {
    return new RevisionResponse(show.toggleQr(rev));
  }

  @PutMapping("/screen-review")
  public RevisionResponse review(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody Review body) {
    return new RevisionResponse(show.review(rev, body.index()));
  }

  @PostMapping("/navigation")
  public RevisionResponse navigate(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody Navigation body) {
    return new RevisionResponse(show.navigate(rev, body.scene(), body.number(), body.restart()));
  }

  @PostMapping("/reset-step")
  public RevisionResponse resetStep(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody ResetStep body) {
    return new RevisionResponse(show.resetStep(rev, body.scene()));
  }

  @PostMapping("/reset-all")
  public RevisionResponse resetAll(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody ResetEvent body) {
    return new RevisionResponse(show.resetAll(rev, body.confirmed()));
  }

  @PutMapping("/election/{team}")
  public RevisionResponse appoint(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int team, @RequestBody Appointment body) {
    return new RevisionResponse(prompts.appoint(rev, team, body.participantId()));
  }

  @PutMapping({"/participants/{id}/excluded", "/votes/excluded/{id}"})
  public RevisionResponse setExcluded(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable long id,
      @RequestBody Exclusion body) {
    return new RevisionResponse(show.setExcluded(rev, id, body.excluded()));
  }

  @PutMapping("/join-url")
  public RevisionResponse setJoinUrl(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody JoinUrl body) {
    return new RevisionResponse(show.setJoinUrl(rev, body.url()));
  }

  @PostMapping("/participants")
  public RevisionResponse createParticipant(
      @RequestHeader("X-Admin-Revision") long rev, @RequestBody Input body) {
    return new RevisionResponse(people.create(rev, body));
  }

  @PatchMapping("/participants/{id}")
  public RevisionResponse editParticipant(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable long id, @RequestBody Input body) {
    return new RevisionResponse(people.edit(rev, id, body));
  }

  @DeleteMapping("/participants/{id}")
  public RevisionResponse archiveParticipant(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable long id) {
    return new RevisionResponse(people.archive(rev, id));
  }

  @PostMapping("/participants/{id}/reset-session")
  public RevisionResponse resetSession(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable long id) {
    return new RevisionResponse(people.reset(rev, id));
  }

  @PutMapping("/games/{game}/members")
  public RevisionResponse setMembers(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable int game,
      @RequestBody Members body) {
    return new RevisionResponse(show.setMembers(rev, game, body.participantIds()));
  }

  @PutMapping("/quiz/prompts/{id}/key")
  public RevisionResponse correctKey(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable long id,
      @RequestBody QuizKey body) {
    return new RevisionResponse(prompts.correctQuizKey(rev, id, body.correctId()));
  }

  @PostMapping("/quiz/prompts/{id}/publish")
  public RevisionResponse publishQuestion(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable long id) {
    return new RevisionResponse(prompts.publishQuestion(rev, id));
  }

  @PutMapping("/results/{scope}/ties")
  public RevisionResponse setTies(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable String scope,
      @RequestBody Ties body) {
    return new RevisionResponse(show.setTies(rev, scope, body.orderedGroups()));
  }

  @PostMapping("/results/{scope}/publish")
  public RevisionResponse publish(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable String scope) {
    return new RevisionResponse(show.publish(rev, scope));
  }

  @PostMapping("/extra-points")
  public RevisionResponse award(@RequestHeader("X-Admin-Revision") long rev, @RequestBody Award body) {
    return new RevisionResponse(show.award(rev, null, body));
  }

  @PutMapping("/extra-points/{id}")
  public RevisionResponse correctAward(@RequestHeader("X-Admin-Revision") long rev,
      @PathVariable UUID id, @RequestBody Award body) {
    return new RevisionResponse(show.award(rev, id, body));
  }

  @DeleteMapping("/extra-points/{id}")
  public RevisionResponse cancelAward(@RequestHeader("X-Admin-Revision") long rev, @PathVariable UUID id) {
    return new RevisionResponse(show.cancelAward(rev, id));
  }

  @PostMapping("/draws")
  public RevisionResponse openDraw(@RequestHeader("X-Admin-Revision") long rev) {
    return new RevisionResponse(show.openDraw(rev));
  }

  @PostMapping("/draws/bonus")
  public RevisionResponse openBonus(@RequestHeader("X-Admin-Revision") long rev) {
    return new RevisionResponse(show.openBonus(rev, null));
  }

  @PostMapping({"/draws/test", "/draws/collapse-test"})
  public RevisionResponse openTest(@RequestHeader("X-Admin-Revision") long rev,
      @RequestParam(value = "game", defaultValue = "COLLAPSE") TestGame game) {
    return new RevisionResponse(show.openBonus(rev, game));
  }

  @PostMapping("/draws/{id}/return")
  public RevisionResponse closeBonus(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int id) {
    return new RevisionResponse(show.closeBonus(rev, id));
  }

  @PutMapping("/draws/{id}/course")
  public RevisionResponse selectCourse(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody DrawCourse body) {
    return new RevisionResponse(show.selectCourse(rev, id, body.courseIndex()));
  }

  @PutMapping("/draws/{id}/survivor-limit")
  public RevisionResponse survivorLimit(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody SurvivorLimit body) {
    return new RevisionResponse(show.setSurvivorLimit(rev, id, body.survivorLimit()));
  }

  @PutMapping("/draws/{id}/rps")
  public RevisionResponse rpsRules(@RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody RpsGame.Rules rules) {
    return new RevisionResponse(show.rpsRules(rev, id, rules));
  }

  @PostMapping("/draws/{id}/rps")
  public RevisionResponse rpsCommand(@RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody RpsGame.Command command) {
    return new RevisionResponse(show.rpsCommand(rev, id, command));
  }

  @PostMapping("/draws/{id}/challenge/finish")
  public RevisionResponse finishChallenge(@RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody FinishChallenge body) {
    return new RevisionResponse(show.finishChallenge(rev, id, body));
  }

  @PostMapping("/draws/{id}/series")
  public RevisionResponse series(@RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody PrizeSeries.Command body) {
    return new RevisionResponse(show.series(rev, id, body));
  }

  @PostMapping("/draws/{id}/start")
  public RevisionResponse startDraw(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody DrawStart body) {
    return new RevisionResponse(show.startDraw(rev, id, body));
  }

  @PostMapping("/draws/{id}/abort")
  public RevisionResponse abortDraw(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int id,
      @RequestBody DrawAbort body) {
    return new RevisionResponse(show.abortDraw(rev, id, body.runId()));
  }

  @PutMapping("/draws/{id}/excluded")
  public RevisionResponse exclude(
      @RequestHeader("X-Admin-Revision") long rev,
      @PathVariable int id,
      @RequestBody Excluded body) {
    return new RevisionResponse(show.exclude(rev, id, body.participantIds()));
  }

  @PutMapping("/draws/{id}/winner")
  public RevisionResponse winner(
      @RequestHeader("X-Admin-Revision") long rev, @PathVariable int id, @RequestBody Winner body) {
    return new RevisionResponse(show.winner(rev, id, body.participantId()));
  }
}
