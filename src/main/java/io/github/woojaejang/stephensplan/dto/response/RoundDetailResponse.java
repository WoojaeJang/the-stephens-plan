package io.github.woojaejang.stephensplan.dto.response;

import io.github.woojaejang.stephensplan.domain.OfflineRound.Data;

public record RoundDetailResponse(
    int gameNo, int roundNo, String status, int unitPoints, Data draft, Data confirmed) {}
