package com.rttmt.integration.msg91;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Msg91WidgetProviderTest {

    private RestClient restClient;
    private RestClient.RequestBodyUriSpec uriSpec;
    private RestClient.RequestBodySpec bodySpec;
    private RestClient.ResponseSpec responseSpec;
    private Msg91Properties props;
    private Msg91WidgetProvider provider;

    @BeforeEach
    void setUp() {
        restClient = mock(RestClient.class);
        uriSpec = mock(RestClient.RequestBodyUriSpec.class);
        bodySpec = mock(RestClient.RequestBodySpec.class);
        responseSpec = mock(RestClient.ResponseSpec.class);
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString())).thenReturn(bodySpec);
        when(bodySpec.header(anyString(), any(String[].class))).thenReturn(bodySpec);
        when(bodySpec.body(any(Object.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);

        props = new Msg91Properties();
        props.setAuthkey("SECRET_AUTHKEY");
        props.setWidgetBaseUrl("https://api.msg91.com/api/v5/widget");
        props.setWidgetId("widget-123");
        props.setTokenAuth("SECRET_TOKENAUTH");
        props.setConnectTimeout(Duration.ofSeconds(5));
        props.setReadTimeout(Duration.ofSeconds(10));
        provider = new Msg91WidgetProvider(restClient, props, new ObjectMapper());
    }

    @Test
    @DisplayName("API1 sendOtp: POST /sendOtp {widgetId,identifier,tokenAuth}, no authkey header; reqId=message")
    void sendOtp() {
        when(responseSpec.body(String.class)).thenReturn("{\"message\":\"req-999\",\"type\":\"success\"}");

        Msg91WidgetResult result = provider.sendOtp("919876543210");

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("req-999");
        verify(uriSpec).uri("/sendOtp");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> bodyCaptor = ArgumentCaptor.forClass(Map.class);
        verify(bodySpec).body(bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).containsEntry("widgetId", "widget-123")
                .containsEntry("identifier", "919876543210").containsEntry("tokenAuth", "SECRET_TOKENAUTH");
        // secrets never exposed in result
        assertThat(result.toString()).doesNotContain("SECRET_TOKENAUTH").doesNotContain("SECRET_AUTHKEY");
    }

    @Test
    @DisplayName("API2 verifyOtp: POST /verifyOtp {widgetId,reqId,otp} + authkey + Accept; JWT=message")
    void verifyOtp() {
        when(responseSpec.body(String.class)).thenReturn("{\"message\":\"jwt.token.here\",\"type\":\"success\"}");

        Msg91WidgetResult result = provider.verifyOtp("req-999", "123456");

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("jwt.token.here");
        verify(uriSpec).uri("/verifyOtp");
        verify(bodySpec).header(org.mockito.ArgumentMatchers.eq("authkey"), org.mockito.ArgumentMatchers.eq("SECRET_AUTHKEY"));
        verify(bodySpec).header(org.mockito.ArgumentMatchers.eq("Accept"), org.mockito.ArgumentMatchers.eq("application/json"));
        verify(bodySpec).header(org.mockito.ArgumentMatchers.eq("Content-Type"), org.mockito.ArgumentMatchers.eq("application/json"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> bodyCaptor = ArgumentCaptor.forClass(Map.class);
        verify(bodySpec).body(bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).containsEntry("widgetId", "widget-123")
                .containsEntry("reqId", "req-999").containsEntry("otp", "123456");
        assertThat(result.toString()).doesNotContain("jwt.token.here"); // record exposes value but we don't log; no creds
    }

    @Test
    @DisplayName("API3 verifyAccessToken: POST /verifyAccessToken {access-token} + authkey; verified id=message")
    void verifyAccessToken() {
        when(responseSpec.body(String.class)).thenReturn("{\"message\":\"919876543210\",\"type\":\"success\"}");

        Msg91WidgetResult result = provider.verifyAccessToken("jwt.token.here");

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("919876543210");
        verify(uriSpec).uri("/verifyAccessToken");
        verify(bodySpec).header(org.mockito.ArgumentMatchers.eq("authkey"), org.mockito.ArgumentMatchers.eq("SECRET_AUTHKEY"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> bodyCaptor = ArgumentCaptor.forClass(Map.class);
        verify(bodySpec).body(bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).containsEntry("access-token", "jwt.token.here");
    }

    @Test
    @DisplayName("provider error JSON (type!=success) -> failure, no sensitive logging/leak")
    void providerErrorJson() {
        when(responseSpec.body(String.class)).thenReturn("{\"type\":\"error\",\"message\":\"bad otp 123456\"}");
        Msg91WidgetResult result = provider.verifyOtp("req-1", "000000");
        assertThat(result.success()).isFalse();
        assertThat(result.message()).isNull(); // don't propagate sensitive provider message
    }

    @Test
    @DisplayName("CAPTCHA-style rejection type -> failure")
    void captchaRejection() {
        when(responseSpec.body(String.class)).thenReturn("{\"type\":\"error\",\"message\":\"CAPTCHA verification failed\"}");
        assertThat(provider.sendOtp("919876543210").success()).isFalse();
    }

    @Test
    @DisplayName("non-2xx -> Msg91WidgetException; raw body not leaked; no retry")
    void non2xx() {
        when(responseSpec.body(String.class)).thenThrow(new RestClientResponseException(
                "boom", 500, "err", null, "secret".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
        assertThatThrownBy(() -> provider.verifyOtp("r", "1"))
                .isInstanceOf(Msg91WidgetException.class).hasMessageNotContaining("secret");
        verify(restClient, times(1)).post();
    }

    @Test
    @DisplayName("timeout -> Msg91WidgetException")
    void timeout() {
        when(responseSpec.body(String.class)).thenThrow(new ResourceAccessException("Read timed out"));
        assertThatThrownBy(() -> provider.verifyAccessToken("jwt")).isInstanceOf(Msg91WidgetException.class);
    }

    @Test
    @DisplayName("network failure -> Msg91WidgetException")
    void networkFailure() {
        when(responseSpec.body(String.class)).thenThrow(new RestClientException("Connection refused"));
        assertThatThrownBy(() -> provider.sendOtp("919876543210")).isInstanceOf(Msg91WidgetException.class);
    }

    @Test
    @DisplayName("malformed body -> Msg91WidgetException")
    void malformedBody() {
        when(responseSpec.body(String.class)).thenReturn("not-json{");
        assertThatThrownBy(() -> provider.verifyOtp("r", "1")).isInstanceOf(Msg91WidgetException.class);
    }

    @Test
    @DisplayName("success without message -> Msg91WidgetException")
    void successWithoutMessage() {
        when(responseSpec.body(String.class)).thenReturn("{\"type\":\"success\"}");
        assertThatThrownBy(() -> provider.sendOtp("919876543210")).isInstanceOf(Msg91WidgetException.class);
    }

    @Test
    @DisplayName("missing widget config -> Msg91WidgetException (no secret leak)")
    void missingConfig() {
        Msg91Properties p = new Msg91Properties();
        Msg91WidgetProvider prov = new Msg91WidgetProvider(restClient, p, new ObjectMapper());
        assertThatThrownBy(() -> prov.sendOtp("919876543210"))
                .isInstanceOf(Msg91WidgetException.class).hasMessageNotContaining("widget-123").hasMessageNotContaining("SECRET");
    }

    @Test
    @DisplayName("toString masks secrets")
    void toStringMasksSecrets() {
        assertThat(props.toString()).doesNotContain("SECRET_AUTHKEY").doesNotContain("SECRET_TOKENAUTH").contains("***");
    }
}
