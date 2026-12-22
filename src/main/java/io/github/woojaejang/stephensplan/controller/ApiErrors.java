package io.github.woojaejang.stephensplan.controller;

import io.github.woojaejang.stephensplan.domain.RuleViolation;
import io.github.woojaejang.stephensplan.dto.response.ErrorResponse;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiErrors {
  @ExceptionHandler(RuleViolation.class)
  public ResponseEntity<ErrorResponse> rule(RuleViolation e) {
    return ResponseEntity.status(e.status).body(new ErrorResponse(e.code, e.getMessage(), e.field));
  }

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MissingRequestHeaderException.class,
    MethodArgumentTypeMismatchException.class
  })
  public ResponseEntity<ErrorResponse> input(Exception e) {
    return rule(RuleViolation.invalid(null, "요청 형식이나 입력값을 확인해 주세요."));
  }
}
