package io.github.woojaejang.stephensplan.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PageController {
  @GetMapping("/admin")
  public String admin() {
    return "forward:/admin.html";
  }

  @GetMapping("/display")
  public String display() {
    return "forward:/display.html";
  }

  @GetMapping("/mc")
  public String script() {
    return "forward:/mc.html";
  }

  @GetMapping({"/", "/play"})
  public String play() {
    return "forward:/play.html";
  }
}
