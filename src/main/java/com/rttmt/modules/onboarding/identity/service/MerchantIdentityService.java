package com.rttmt.modules.onboarding.identity.service;

import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;

/**
 * Resolves the one stable merchant identity for a pair of verified contacts.
 *
 * <p>Both contacts are only ever supplied by {@link com.rttmt.modules.onboarding.auth.service.OnboardingTokenService}
 * after it has re-read the existing email/mobile OTP verification state. This
 * service never accepts client "verified" flags and stores no OTP material.
 *
 * <p><b>Uniqueness policy:</b> verified email and verified mobile are each unique.
 * If either contact is already linked to a different identity, the request is
 * rejected with {@code MERCHANT_IDENTITY_CONFLICT} instead of creating or
 * silently merging accounts. Repeated requests with the same pair return the
 * same merchant ID.
 */
@Service
public class MerchantIdentityService {

    public static final String MERCHANT_IDENTITY_CONFLICT = "MERCHANT_IDENTITY_CONFLICT";
    public static final String MERCHANT_ACCOUNT_NOT_FOUND = "MERCHANT_ACCOUNT_NOT_FOUND";

    private static final int MAX_CONCURRENCY_RETRIES = 5;

    private final MerchantAccountRepository repository;
    private final TransactionTemplate transactionTemplate;

    public MerchantIdentityService(MerchantAccountRepository repository,
                                   PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Resolve the existing identity for {@code email + mobile}, or create one.
     * Concurrency-safe: unique constraints protect first-time creation and
     * transient races are retried a bounded number of times.
     */
    public MerchantAccount resolveOrCreate(String email,
                                           String mobile,
                                           Instant emailVerifiedAt,
                                           Instant mobileVerifiedAt) {
        int attempt = 0;
        while (true) {
            try {
                return transactionTemplate.execute(status ->
                        resolveOrCreateInTransaction(email, mobile, emailVerifiedAt, mobileVerifiedAt));
            } catch (DataIntegrityViolationException | ConcurrencyFailureException ex) {
                attempt++;
                if (attempt >= MAX_CONCURRENCY_RETRIES) {
                    throw new BusinessException(
                            "CONFLICT",
                            "Could not establish the merchant identity due to concurrent activity. Please retry.",
                            HttpStatus.CONFLICT);
                }
                sleepQuietly(attempt * 50L);
            }
        }
    }

    private MerchantAccount resolveOrCreateInTransaction(String email,
                                                         String mobile,
                                                         Instant emailVerifiedAt,
                                                         Instant mobileVerifiedAt) {
        Optional<MerchantAccount> byEmail = repository.findByEmail(email);
        Optional<MerchantAccount> byMobile = repository.findByMobile(mobile);

        if (byEmail.isPresent() || byMobile.isPresent()) {
            if (byEmail.isPresent() && byMobile.isPresent()
                    && byEmail.get().getId().equals(byMobile.get().getId())) {
                // Same applicant repeated authentication: stable identity, no duplicate.
                MerchantAccount account = byEmail.get();
                boolean changed = false;
                if (isNewer(emailVerifiedAt, account.getEmailVerifiedAt())) {
                    account.setEmailVerifiedAt(emailVerifiedAt);
                    changed = true;
                }
                if (isNewer(mobileVerifiedAt, account.getMobileVerifiedAt())) {
                    account.setMobileVerifiedAt(mobileVerifiedAt);
                    changed = true;
                }
                return changed ? repository.saveAndFlush(account) : account;
            }
            throw new BusinessException(
                    MERCHANT_IDENTITY_CONFLICT,
                    "The verified email and mobile number are already linked to a different merchant identity.",
                    HttpStatus.CONFLICT);
        }

        MerchantAccount account = new MerchantAccount();
        account.setEmail(email);
        account.setEmailVerifiedAt(emailVerifiedAt);
        account.setMobile(mobile);
        account.setMobileVerifiedAt(mobileVerifiedAt);
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        // Persist + flush so the unique constraints surface inside the transaction.
        return repository.saveAndFlush(account);
    }

    /** Read-only lookup used by the JWT filter. */
    public Optional<MerchantAccount> findById(Long id) {
        return repository.findById(id);
    }

    /**
     * Increment the token version, invalidating every previously issued token.
     * Intended for future account administration; no public HTTP endpoint is
     * exposed in Phase 1.
     */
    public MerchantAccount revokeAllTokens(Long merchantId) {
        return transactionTemplate.execute(status -> {
            MerchantAccount account = repository.findByIdForUpdate(merchantId)
                    .orElseThrow(() -> new BusinessException(
                            MERCHANT_ACCOUNT_NOT_FOUND, "Merchant identity was not found.", HttpStatus.NOT_FOUND));
            account.setTokenVersion(account.getTokenVersion() + 1);
            return repository.saveAndFlush(account);
        });
    }

    /**
     * Disable or re-enable authentication for an identity. Intended for future
     * account administration; no public HTTP endpoint is exposed in Phase 1.
     *
     * <p>Transitioning to {@code DISABLED} also increments {@code token_version},
     * so every token issued before the disable remains invalid even if the
     * account is later re-enabled.
     */
    public MerchantAccount setStatus(Long merchantId, MerchantAccountStatus status) {
        return transactionTemplate.execute(txStatus -> {
            MerchantAccount account = repository.findByIdForUpdate(merchantId)
                    .orElseThrow(() -> new BusinessException(
                            MERCHANT_ACCOUNT_NOT_FOUND, "Merchant identity was not found.", HttpStatus.NOT_FOUND));
            if (status == MerchantAccountStatus.DISABLED
                    && account.getStatus() != MerchantAccountStatus.DISABLED) {
                account.setTokenVersion(account.getTokenVersion() + 1);
            }
            account.setStatus(status);
            return repository.saveAndFlush(account);
        });
    }

    private static boolean isNewer(Instant candidate, Instant current) {
        return candidate != null && (current == null || candidate.isAfter(current));
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
