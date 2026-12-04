package com.rttmt.modules.onboarding.service.validation;

import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Public policy URL validation. Requires well-formed HTTPS URL. No sensitive
 * value in messages. Merchant-specific (not duplicating platform-wide URLs).
 */
public final class HttpsUrlValidator {

    public static final String INVALID_POLICY_URL = "INVALID_POLICY_URL";

    private HttpsUrlValidator() {
    }

    public static boolean isValidHttpsUrl(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            URI uri = new URI(url.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || !scheme.toLowerCase(Locale.ROOT).equals("https")) return false;
            if (host == null || host.isBlank()) return false;
            if (uri.getUserInfo() != null) return false;      // reject userinfo
            if (uri.getRawPath() == null) { /* root ok */ }
            // reject whitespace/control
            for (int i = 0; i < url.length(); i++) { if (Character.isWhitespace(url.charAt(i))) return false; }
            return true;
        } catch (URISyntaxException ex) {
            return false;
        }
    }

    public static void validate(String url, String field) {
        if (!isValidHttpsUrl(url)) {
            throw new BusinessException(INVALID_POLICY_URL, field + " must be a valid HTTPS URL.", HttpStatus.BAD_REQUEST);
        }
    }
}
