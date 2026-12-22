package io.github.woojaejang.stephensplan.dto.response;

import io.github.woojaejang.stephensplan.domain.EventConfig.Option;
import io.github.woojaejang.stephensplan.domain.GameTypes.Scene;
import io.github.woojaejang.stephensplan.game.MobileGame;
import java.util.List;

public record PlayStateResponse(String screen, Me me, OpenPrompt prompt, boolean submitted,
                                MobileGame.Phone game) {
  public PlayStateResponse(String screen, Me me, OpenPrompt prompt, boolean submitted) {
    this(screen, me, prompt, submitted, null);
  }
  public record Me(long id, String name, Integer teamNo) {}

  public record OpenPrompt(long id, Scene scene, Integer number, String text, List<Option> options) {}
}
