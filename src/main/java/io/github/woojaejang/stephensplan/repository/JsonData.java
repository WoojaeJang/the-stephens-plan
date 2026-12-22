package io.github.woojaejang.stephensplan.repository;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JsonData {
  private final JsonMapper mapper;

  public JsonData(JsonMapper mapper) {
    this.mapper = mapper;
  }

  public String write(Object value) {
    return mapper.writeValueAsString(value);
  }

  public <T> T read(String json, Class<T> type) {
    return json == null ? null : mapper.readValue(json, type);
  }

  public Map<String, Object> map(String json) {
    return mapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
  }

  public <T> T copy(T value, Class<T> type) {
    return read(write(value), type);
  }
}
