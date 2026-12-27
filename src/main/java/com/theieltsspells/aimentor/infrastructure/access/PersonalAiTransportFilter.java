package com.theieltsspells.aimentor.infrastructure.access;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

@Component
public class PersonalAiTransportFilter extends OncePerRequestFilter {
    private final boolean requireHttps;
    private final java.util.Set<String> trustedProxyAddresses;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    public PersonalAiTransportFilter(Environment environment,com.fasterxml.jackson.databind.ObjectMapper json) {
        requireHttps=environment.acceptsProfiles(org.springframework.core.env.Profiles.of("prod","production"))
                ||environment.getProperty("AI_PERSONAL_REQUIRE_HTTPS",Boolean.class,true);
        trustedProxyAddresses=java.util.Arrays.stream(environment.getProperty("AI_PERSONAL_TRUSTED_PROXY_ADDRESSES", "").split(","))
                .map(String::trim).filter(value -> !value.isBlank()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.json=json;
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/student/ai/");
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        response.setHeader("Cache-Control","no-store");
        if(!request.isSecure()&&!isTrustedHttpsProxy(request)&&(requireHttps||!isLoopbackRequest(request))) {
            response.setStatus(403);response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            json.writeValue(response.getOutputStream(),new com.theieltsspells.shared.web.ApiError("ACCESS_DENIED",
                    "Kết nối AI cá nhân yêu cầu HTTPS.",request.getRequestURI(),java.time.Instant.now()));return;
        }
        chain.doFilter(request,response);
    }

    private boolean isTrustedHttpsProxy(HttpServletRequest request) {
        // Opt in only for the immediate connection peer. Never trust X-Forwarded-For.
        // The configured TLS terminator must overwrite X-Forwarded-Proto, not append client values.
        return trustedProxyAddresses.contains(request.getRemoteAddr())
                && java.util.Collections.list(request.getHeaders("X-Forwarded-Proto")).equals(java.util.List.of("https"));
    }

    private static boolean isLoopbackRequest(HttpServletRequest request) {
        // Use the connection and request authority, never client-supplied proxy headers.
        if(!isLoopbackAddress(request.getRemoteAddr())||!isLoopbackAddress(request.getLocalAddr())
                ||!isLoopbackHost(request.getServerName()))return false;
        String origin=request.getHeader("Origin");
        if(origin==null)return true;
        try {
            URI uri=URI.create(origin);
            return ("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))
                    &&isLoopbackHost(uri.getHost())&&uri.getRawUserInfo()==null
                    &&uri.getRawQuery()==null&&uri.getRawFragment()==null
                    &&(uri.getRawPath()==null||uri.getRawPath().isEmpty());
        } catch(IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean isLoopbackHost(String host) {
        return "localhost".equalsIgnoreCase(host)||isLoopbackAddress(host);
    }

    private static boolean isLoopbackAddress(String address) {
        return "127.0.0.1".equals(address)||"::1".equals(address)||"[::1]".equals(address)
                ||"0:0:0:0:0:0:0:1".equals(address)||"[0:0:0:0:0:0:0:1]".equals(address);
    }
}
