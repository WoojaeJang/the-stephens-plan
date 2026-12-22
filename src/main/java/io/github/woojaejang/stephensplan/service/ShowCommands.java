package io.github.woojaejang.stephensplan.service;

import io.github.woojaejang.stephensplan.domain.ShowState;
import io.github.woojaejang.stephensplan.domain.RuleViolation;
import java.util.function.Predicate;
import io.github.woojaejang.stephensplan.repository.ShowStore;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShowCommands {
  private final ShowStore store;

  public ShowCommands(ShowStore store) {
    this.store = store;
  }

  @Transactional
  public long change(long revision, Consumer<ShowState> command) {
    return changeAllowingDraw(revision, s -> {
      var d = s.currentDraw();
      if (s.progress.activeBonusId != null || (d != null && d.running()))
        throw new RuleViolation(409, "DRAW_ACTIVE", "추첨을 마치고 기존 진행으로 돌아가 주세요.", null);
      command.accept(s);
    });
  }

  @Transactional
  public long completeDraw(Predicate<ShowState> apply) {
    var s = store.lock();
    return apply.test(s) ? store.saveNext(s) : s.revision;
  }

  @Transactional
  public long changeAllowingDraw(long revision, Consumer<ShowState> command) {
    ShowState s = store.lockForChange(revision);
    command.accept(s);
    return store.saveNext(s);
  }
}
