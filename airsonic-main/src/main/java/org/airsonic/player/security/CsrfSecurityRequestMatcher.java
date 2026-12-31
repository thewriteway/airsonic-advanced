package org.airsonic.player.security;

import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Arrays;
import java.util.List;

/**
 * See
 *
 * http://blogs.sourceallies.com/2014/04/customizing-csrf-protection-in-spring-security/
 * https://docs.spring.io/spring-security/site/docs/current/reference/html/appendix-namespace.html#nsa-csrf
 *
 *
 */
@Component
public class CsrfSecurityRequestMatcher implements RequestMatcher {
    private static final List<String> allowedMethods = Arrays.asList("GET", "HEAD", "TRACE", "OPTIONS");
    private final List<RequestMatcher> whiteListedMatchers;

    public CsrfSecurityRequestMatcher() {
        this.whiteListedMatchers = Arrays.asList(
            // the Subsonic API: apps send their credentials with every call, and may use POST (formPost extension) with or
            // without the .view suffix
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/rest/**"),
            new RegexRequestMatcher("/search(?:\\.view)?", "POST"),
            PathPatternRequestMatcher.withDefaults().matcher("/websocket/**")
            // websockets are protected by stomp headers
            );
    }

    @Override
    public boolean matches(HttpServletRequest request) {
        boolean skipCSRF = allowedMethods.contains(request.getMethod()) ||
            whiteListedMatchers.stream().anyMatch(matcher -> matcher.matches(request));
        return !skipCSRF;
    }
}
