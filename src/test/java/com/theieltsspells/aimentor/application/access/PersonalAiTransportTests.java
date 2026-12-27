package com.theieltsspells.aimentor.application.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.infrastructure.access.PersonalAiTransportFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class PersonalAiTransportTests {
    @Test void defaultRequiresHttpsAndDoesNotTrustClientForwardedHeader() throws Exception {
        var request=new MockHttpServletRequest("PUT","/api/v1/student/ai/connections/OPENAI");
        request.addHeader("X-Forwarded-Proto","https");var response=new MockHttpServletResponse();var chain=new MockFilterChain();
        new PersonalAiTransportFilter(new MockEnvironment(),new ObjectMapper().findAndRegisterModules()).doFilter(request,response,chain);
        assertThat(response.getStatus()).isEqualTo(403);assertThat(chain.getRequest()).isNull();
        assertThat(response.getContentAsString()).contains("ACCESS_DENIED","timestamp");
    }
    @Test void productionCannotDisableTransportProtection() throws Exception {
        var environment=new MockEnvironment().withProperty("AI_PERSONAL_REQUIRE_HTTPS","false");environment.setActiveProfiles("prod");
        var request=new MockHttpServletRequest("GET","/api/v1/student/ai/connections");var response=new MockHttpServletResponse();
        new PersonalAiTransportFilter(environment,new ObjectMapper().findAndRegisterModules()).doFilter(request,response,new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(403);
    }
    @Test void secureRequestsAndUnrelatedRoutesContinue() throws Exception {
        for(String path:new String[]{"/api/v1/student/ai/connections","/api/v1/student/vocabulary"}) {
            var request=new MockHttpServletRequest("GET",path);request.setSecure(true);var chain=new MockFilterChain();
            new PersonalAiTransportFilter(new MockEnvironment(),new ObjectMapper()).doFilter(request,new MockHttpServletResponse(),chain);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test void explicitDevelopmentOptOutAllowsLocalBrowserRequests() throws Exception {
        for(String host:new String[]{"localhost","127.0.0.1","[::1]"}) {
            var request=localRequest();request.setServerName(host);
            request.addHeader("Origin","http://"+host+":3000");
            var response=new MockHttpServletResponse();var chain=new MockFilterChain();
            filter(localEnvironment()).doFilter(request,response,chain);
            assertThat(chain.getRequest()).isSameAs(request);
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        }
    }

    @Test void explicitDevelopmentOptOutSupportsIpv6LoopbackSockets() throws Exception {
        var request=localRequest();request.setRemoteAddr("0:0:0:0:0:0:0:1");request.setLocalAddr("::1");
        request.setServerName("::1");request.addHeader("Origin","http://[::1]:3000");
        var chain=new MockFilterChain();
        filter(localEnvironment()).doFilter(request,new MockHttpServletResponse(),chain);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    @Test void localOptOutDoesNotAllowLanPeersBindingsOrForeignHosts() throws Exception {
        var remote=localRequest();remote.setRemoteAddr("192.168.1.20");assertBlocked(localEnvironment(),remote);
        var binding=localRequest();binding.setLocalAddr("192.168.1.10");assertBlocked(localEnvironment(),binding);
        var host=localRequest();host.setServerName("localhost.example.com");assertBlocked(localEnvironment(),host);
        var absent=localRequest();absent.setRemoteAddr("");assertBlocked(localEnvironment(),absent);
    }

    @Test void localOptOutRejectsUntrustedAndMalformedBrowserOrigins() throws Exception {
        for(String origin:new String[]{"https://example.com","http://localhost.example.com","null","%%%",
                "file://localhost","http://user@localhost:3000","http://localhost:3000/path",
                "http://localhost:3000?redirect=example.com"}) {
            var request=localRequest();request.addHeader("Origin",origin);
            assertBlocked(localEnvironment(),request);
        }
    }

    @Test void localOptOutDoesNotTrustSpoofedProxyHeaders() throws Exception {
        var request=localRequest();request.setRemoteAddr("192.168.1.20");
        request.addHeader("X-Forwarded-For","127.0.0.1");request.addHeader("X-Forwarded-Host","localhost");
        request.addHeader("X-Forwarded-Proto","https");request.addHeader("Forwarded","for=127.0.0.1;proto=https;host=localhost");
        assertBlocked(localEnvironment(),request);
    }

    @Test void everyProductionProfileRemainsStrictWithLocalOptOut() throws Exception {
        for(String[] profiles:new String[][]{{"prod"},{"production"},{"dev","prod"}}) {
            var environment=localEnvironment();environment.setActiveProfiles(profiles);
            var request=localRequest();request.addHeader("Origin","http://localhost:3000");
            assertBlocked(environment,request);
        }
    }

    @Test void productionHttpsRequestsContinueRegardlessOfPeerAddress() throws Exception {
        var environment=localEnvironment();environment.setActiveProfiles("production");
        var request=localRequest();request.setSecure(true);request.setServerName("api.example.com");
        request.setRemoteAddr("192.0.2.1");request.setLocalAddr("192.168.1.10");
        request.addHeader("Origin","https://app.example.com");var chain=new MockFilterChain();
        filter(environment).doFilter(request,new MockHttpServletResponse(),chain);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    @Test void unrelatedHttpRoutesAreNotChangedByAiTransportPolicy() throws Exception {
        for(String path:new String[]{"/api/v1/student/vocabulary","/api/v1/admin/billing"}) {
            var request=new MockHttpServletRequest("GET",path);request.setRemoteAddr("192.0.2.1");
            var response=new MockHttpServletResponse();var chain=new MockFilterChain();
            filter(new MockEnvironment()).doFilter(request,response,chain);
            assertThat(chain.getRequest()).isSameAs(request);
            assertThat(response.getHeader("Cache-Control")).isNull();
        }
    }

    @Test void deniedResponsePreservesVietnameseUtf8AndTheApiEnvelope() throws Exception {
        var response=new MockHttpServletResponse();
        filter(new MockEnvironment()).doFilter(localRequest(),response,new MockFilterChain());
        var body=new ObjectMapper().readTree(response.getContentAsByteArray());
        assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");
        assertThat(body.path("message").asText()).isEqualTo("Kết nối AI cá nhân yêu cầu HTTPS.");
        assertThat(body.path("code").asText()).isEqualTo("ACCESS_DENIED");
        assertThat(body.path("path").asText()).isEqualTo("/api/v1/student/ai/tutor/options");
        assertThat(body.path("timestamp").asText()).isNotBlank();
    }

    @Test void acceptsHttpsOnlyFromExplicitImmediateProxyWithoutRewritingRequest() throws Exception {
        var environment=new MockEnvironment().withProperty("AI_PERSONAL_TRUSTED_PROXY_ADDRESSES","172.18.0.1");
        environment.setActiveProfiles("production");
        var request=localRequest();request.setRemoteAddr("172.18.0.1");request.addHeader("X-Forwarded-Proto","https");
        var response=new MockHttpServletResponse();var chain=new MockFilterChain();
        filter(environment).doFilter(request,response,chain);
        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(request.isSecure()).isFalse();
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test void spoofedForwardedAddressCannotImpersonateConfiguredProxy() throws Exception {
        var environment=new MockEnvironment().withProperty("AI_PERSONAL_TRUSTED_PROXY_ADDRESSES","172.18.0.1");
        var request=localRequest();request.setRemoteAddr("192.0.2.5");
        request.addHeader("X-Forwarded-For","172.18.0.1");request.addHeader("X-Forwarded-Proto","https");
        assertBlocked(environment,request);
    }

    @Test void trustedProxyStillRejectsMissingHttpAndAmbiguousProtocols() throws Exception {
        var environment=new MockEnvironment().withProperty("AI_PERSONAL_TRUSTED_PROXY_ADDRESSES","172.18.0.1");
        for(String protocol:new String[]{"", "http", "https,http", "https, https"}) {
            var request=localRequest();request.setRemoteAddr("172.18.0.1");
            if(!protocol.isEmpty())request.addHeader("X-Forwarded-Proto",protocol);
            request.addHeader("Forwarded","proto=https");
            assertBlocked(environment,request);
        }
        var duplicate=localRequest();duplicate.setRemoteAddr("172.18.0.1");
        duplicate.addHeader("X-Forwarded-Proto","https");duplicate.addHeader("X-Forwarded-Proto","https");
        assertBlocked(environment,duplicate);
    }

    private static MockHttpServletRequest localRequest() {
        return new MockHttpServletRequest("GET","/api/v1/student/ai/tutor/options");
    }

    private static MockEnvironment localEnvironment() {
        return new MockEnvironment().withProperty("AI_PERSONAL_REQUIRE_HTTPS","false");
    }

    private static PersonalAiTransportFilter filter(MockEnvironment environment) {
        return new PersonalAiTransportFilter(environment,new ObjectMapper().findAndRegisterModules());
    }

    private static void assertBlocked(MockEnvironment environment,MockHttpServletRequest request) throws Exception {
        var response=new MockHttpServletResponse();var chain=new MockFilterChain();
        filter(environment).doFilter(request,response,chain);
        assertThat(response.getStatus()).isEqualTo(403);assertThat(chain.getRequest()).isNull();
    }
}
