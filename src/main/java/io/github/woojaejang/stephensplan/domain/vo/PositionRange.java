package io.github.woojaejang.stephensplan.domain.vo;

public record PositionRange(int from, int to) {
  public boolean contains(int position) {
    return from <= position && position <= to;
  }
}
