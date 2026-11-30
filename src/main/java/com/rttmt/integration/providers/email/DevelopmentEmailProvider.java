package com.rttmt.integration.providers.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development {@link EmailProvider} for local testing only.
 *
 * <p>It does not send any real email; it writes the rendered request to the
 * console/log so a developer can read the OTP locally.
 *
 * <p><b>Safety:</b> this provider is only ever registered when the {@code local}
 * Spring profile is active AND {@code rttmt.mail.provider=development}. It can
 * never be enabled in a production profile (see {@link EmailDeliveryConfiguration}),
 * and OTP visibility in logs/console is never enabled in production.
 */
public class DevelopmentEmailProvider implements EmailProvider {

    public static final String PROVIDER_NAME = "development";
    private static final Logger log = LoggerFactory.getLogger(DevelopmentEmailProvider.class);

    @Override
    public EmailDeliveryResult send(EmailDeliveryRequest request) {
        // Local development only. Contains a secret (OTP). Never registered outside 'local'.
        log.info("""
                [DEV EMAIL - local only, not sent externally]
                To: {}
                Subject: {}
                Template variables: {}
                Body:
                {}""",
                request.to(),
                request.subject(),
                request.templateVariables(),
                request.textBody());
        return EmailDeliveryResult.success(PROVIDER_NAME, null, "LOCAL_ONLY");
    }
}
