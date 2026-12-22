package io.github.woojaejang.stephensplan.config;

import io.github.woojaejang.stephensplan.controller.SessionAccess;
import io.github.woojaejang.stephensplan.domain.RuleViolation;
import jakarta.servlet.http.*;
import java.net.URI;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class WebConfig implements WebMvcConfigurer {
  private final SessionAccess access;

  public WebConfig(SessionAccess access) {
    this.access = access;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    // Only phones use the public hostname. The operator and projector share the local browser.
    registry
        .addInterceptor(
            new HandlerInterceptor() {
              @Override
              public boolean preHandle(
                  HttpServletRequest req, HttpServletResponse res, Object handler) {
                String host = req.getServerName();
                boolean local =
                    "localhost".equalsIgnoreCase(host)
                        || "127.0.0.1".equals(host)
                        || "[::1]".equals(host)
                        || "::1".equals(host);
                if (local
                    && req.getHeader("CF-Connecting-IP") == null
                    && req.getHeader("X-Forwarded-For") == null) return true;
                res.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return false;
              }
            })
        .addPathPatterns(
            "/luck/**",
            "/admin",
            "/admin.html",
            "/display",
            "/display.html",
            "/api/operator/**",
            "/api/admin/**",
            "/api/display/**");
    registry
        .addInterceptor(
            new HandlerInterceptor() {
              @Override
              public boolean preHandle(
                  HttpServletRequest req, HttpServletResponse res, Object handler) {
                res.setHeader("Cache-Control", "no-store");
                String origin = req.getHeader("Origin");
                if (origin != null && !req.getMethod().equals("GET")) {
                  String host;
                  try {
                    host = URI.create(origin).getRawAuthority();
                  } catch (IllegalArgumentException ex) {
                    host = null;
                  }
                  if (host == null || !host.equalsIgnoreCase(req.getHeader("Host")))
                    throw RuleViolation.ineligible();
                }
                if (req.getRequestURI().startsWith("/api/admin/")
                    || req.getRequestURI().startsWith("/api/display/"))
                  access.requireOperator(req.getSession(false));
                return true;
              }
            })
        .addPathPatterns("/api/**");
  }
}
