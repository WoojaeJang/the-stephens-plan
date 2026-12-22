package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.dto.response.DisplayStateResponse;
import io.github.woojaejang.stephensplan.dto.response.RevisionResponse;
import io.github.woojaejang.stephensplan.dto.request.ShowRequests.DrawResult;
import io.github.woojaejang.stephensplan.service.ShowService;
import io.github.woojaejang.stephensplan.service.ShowViews;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/display")
public class DisplayController {
  private final ShowViews views;

  private final ShowService show;

  public DisplayController(ShowViews views, ShowService show) {
    this.views = views;
    this.show = show;
  }

  @PutMapping("/draws/{id}/result")
  public RevisionResponse finishDraw(@PathVariable int id, @RequestBody DrawResult body) {
    return new RevisionResponse(show.finishDraw(id, body));
  }

  @GetMapping("/state")
  public DisplayStateResponse state() {
    return views.display();
  }

  @GetMapping(value = "/qr", produces = "image/png")
  public byte[] qr() {
    return views.qrPng();
  }
}
