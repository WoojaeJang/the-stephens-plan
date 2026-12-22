package io.github.woojaejang.stephensplan.domain;

import java.io.Serializable;

public record PlayerSession(long participantId, long version) implements Serializable {}
