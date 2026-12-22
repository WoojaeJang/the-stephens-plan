package io.github.woojaejang.stephensplan.dto.response;

import io.github.woojaejang.stephensplan.domain.GameTypes.Scene;
import java.util.Map;

public record DisplayStateResponse(
    Scene scene, String phase, String qrUrl, Map<String, Object> data, Map<String, Object> board) {}
