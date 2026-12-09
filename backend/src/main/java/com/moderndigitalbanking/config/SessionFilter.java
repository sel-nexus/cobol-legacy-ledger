package com.moderndigitalbanking.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moderndigitalbanking.auth.AuthService;
import com.moderndigitalbanking.shared.ApiException;
import com.moderndigitalbanking.shared.ApiExceptionHandler.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Authenticate every protected request from the database with no cached fallback. */
public class SessionFilter extends OncePerRequestFilter {
    private final AuthService service;
    private final ObjectMapper mapper;
    /** Bind the live session verifier and structured JSON writer. */
    public SessionFilter(AuthService service, ObjectMapper mapper) { this.service = service; this.mapper = mapper; }
    /** Permit only the exact public method/path pairs and CORS preflight. */
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return (request.getMethod().equals("POST") && (request.getServletPath().equals("/api/v1/auth/login")
                || request.getServletPath().equals("/api/v1/auth/register")))
                || (request.getMethod().equals("GET") && request.getServletPath().equals("/api/health"))
                || request.getMethod().equals("OPTIONS");
    }
    /** Reject malformed, duplicate, expired and revoked credentials before dispatch. */
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        try {
            var headers = Collections.list(request.getHeaders("Authorization"));
            if (headers.size() != 1 || !headers.getFirst().matches("(?i)Bearer [A-Za-z0-9_-]{43}")) {
                throw ApiException.unauthorized();
            }
            String token = headers.getFirst().substring(7);
            var user = service.me(token);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null, List.of()));
            request.setAttribute("sessionToken", token);
        } catch (ApiException ex) {
            write(response, 401, "UNAUTHORIZED", "Sign in to continue.");
            return;
        } catch (RuntimeException ex) {
            logger.error("Session verification unavailable");
            write(response, 503, "SERVICE_UNAVAILABLE", "Session verification is temporarily unavailable.");
            return;
        }
        try { chain.doFilter(request, response); }
        finally { SecurityContextHolder.clearContext(); }
    }
    /** Emit a sanitized JSON rejection with no token or internal error. */
    private void write(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        mapper.writeValue(response.getOutputStream(), new ErrorResponse(code, message, Map.of()));
    }
}
