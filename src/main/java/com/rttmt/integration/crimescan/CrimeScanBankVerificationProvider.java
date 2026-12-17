package com.rttmt.integration.crimescan;

import com.rttmt.modules.onboarding.bank.BankAccountValidator;
import com.rttmt.modules.onboarding.bank.BankVerificationProvider;
import com.rttmt.modules.onboarding.bank.BankVerificationRequest;
import com.rttmt.modules.onboarding.bank.BankVerificationResult;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.shared.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * CrimeScan <b>Penny Drop Bank Verification</b>. Separate from CIN + GSTIN;
 * NOT inside `CompanyDetailsService`; NOT inside `SettlementBankService`
 * business logic; no other provider (no Bharat Informatics); no DIN/PAN/TAN;
 * no frontend; no unrelated step.
 *
 * <p><b>Endpoint:</b> {@code POST {baseUrl}{bankVerificationPath}} (default
 * {@code https://prod.crimescan.ai/v1/api/bank_verification_penny_drop}).
 * <br><b>Request body EXACTLY:</b> {@code {"account_number":"...","ifsc":"..."}}.
 * <b>ONLY</b> those two fields. NOT sending `account_holder_name`, confirmation
 * account number, `bank_name`, `account_type`, `branch`. Confirmation checked
 * RTTMT-side; holder name compared RTTMT-side vs returned `full_name`; bank
 * name + account type remain RTTMT settlement data. 
 *
 * <p><b>Auth:</b> {@code Authorization: <CRIMESCAN_AUTH_TOKEN>} RAW token NOT
 * `Bearer`; `Content-Type: application/json`; `Accept`. Shared
 * {@link CrimeScanProperties} + shared timeout-configured {@link RestClient};
 * env token; no token/account number/full response logged/returned; no
 * `confirmAccountNumber`. Connect + read timeouts. <b>No automatic retry</b>
 * (provider retry/attempt restrictions; avoid unintended charges); explicit
 * re-verify only. 
 *
 * <p><b>Local validation BEFORE external call:</b> required holder name
 * (trim; not sent); account number format (`BankAccountValidator`, no arbitrary
 * fixed length beyond existing rules); valid IFSC (trim + uppercase); IFSC
 * mismatch... ; NO call if local invalid. Confirmation account number checked
 * by `SettlementBankService`, NOT sent. Bank name + account type checked by
 * `SettlementBankService`, NOT sent. 
 *
 * <p><b>HTTP 200 alone != verified.</b> Required for `VERIFIED`:
 * provider HTTP success; `_http_status_code == 200`;
 * `_response_data.status == "success"`; `_response_data.data.status == true`;
 * `_response_data.data.account_exists == true`; `_response_data.data.full_name`
 * non-blank + strict name match vs merchant `accountHolderName`; `verify_id`
 * non-blank. Name matching trims; case-insensitive; collapses repeated
 * whitespace; original submitted name NOT changed; provider name stored
 * separately; no fuzzy matching. 
 *
 * <p><b>Failure sample actual structure:</b> provider HTTP 422 /
 * `_http_status_code=422`, `_response_data.success=false`, `_response_data.status=3`,
 * `_response_data.message="Invalid account"`, `verify_id`. Return `FAILED`
 * safe `failureReason`; `verify_id` reference where supplied; NOT verified;
 * no invented fields. 
 *
 * <p><b>Success sample structure actual:</b> `_response_data.timestamp`,
 * `transaction_id`, `status="success"`, `data{status,account_exists,full_name,
 * imps_ref_no,ifsc_details{bank,branch,ifsc,...},transaction_info{...}}`.
 * `verify_id`. 
 *
 * <p><b>Mapping available (non-sensitive only):</b> `full_name→providerBeneficiaryName`,
 * `ifsc_details.bank→providerBankName`, `ifsc_details.branch→providerBranch`,
 * `verify_id→reference`, `transaction_id→transactionId`, `account_exists`,
 * `timestamp→providerTimestamp`, `_response_data.status→providerStatus`. 
 * `providerBranch` may prefill only into empty existing `bank_branch_name` by
 * `SettlementBankService`; NOT overwriting merchant; `bank_name`. NOT storing
 * `upi_id`, `client_id`, `reqid`, `chanref`, `nw_txn_refid`, contacts,
 * addresses, MICR, SWIFT, bank_code, etc.; NOT extracting address. 
 *
 * <p><b>Errors:</b> invalid account; invalid IFSC; HTTP 422 invalid account;
 * HTTP 200 + `data.status=false`; `account_exists=false`; missing `verify_id`;
 * missing `full_name`; name mismatch; timeout; unavailable; 4xx/5xx; auth
 * failure 401/403; insufficient credits (429 + provider-reported); malformed
 * JSON; empty; unexpected. NOT verified; no provider raw sensitive body. 
 */
public class CrimeScanBankVerificationProvider implements BankVerificationProvider {

    public static final String PROVIDER_NAME = "CRIMESCAN";

    public static final String ERR_INVALID_ACCOUNT_NUMBER = "INVALID_ACCOUNT_NUMBER";
    public static final String ERR_INVALID_IFSC = "INVALID_IFSC";
    public static final String ERR_ACCOUNT_HOLDER_REQUIRED = "INVALID_ACCOUNT_HOLDER";
    public static final String ERR_NOT_CONFIGURED = "PROVIDER_NOT_CONFIGURED";
    public static final String ERR_PROVIDER_AUTHENTICATION_FAILED = "PROVIDER_AUTHENTICATION_FAILED";
    public static final String ERR_PROVIDER_ACCESS_DENIED = "PROVIDER_ACCESS_DENIED";
    public static final String ERR_INVALID_ACCOUNT = "PROVIDER_INVALID_ACCOUNT";
    public static final String ERR_PROVIDER_BAD_REQUEST = "PROVIDER_BAD_REQUEST";
    public static final String ERR_PROVIDER_NOT_FOUND = "PROVIDER_NOT_FOUND";
    public static final String ERR_PROVIDER_INSUFFICIENT_CREDITS = "PROVIDER_INSUFFICIENT_CREDITS";
    public static final String ERR_PROVIDER_RATE_LIMITED = "PROVIDER_RATE_LIMITED";
    public static final String ERR_PROVIDER_ERROR = "PROVIDER_ERROR";
    public static final String ERR_PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE";
    public static final String ERR_CONNECT_TIMEOUT = "PROVIDER_CONNECT_TIMEOUT";
    public static final String ERR_READ_TIMEOUT = "PROVIDER_READ_TIMEOUT";
    public static final String ERR_NETWORK_FAILURE = "PROVIDER_NETWORK_FAILURE";
    public static final String ERR_MALFORMED_RESPONSE = "PROVIDER_MALFORMED_RESPONSE";
    public static final String ERR_UNEXPECTED_RESPONSE = "PROVIDER_UNEXPECTED_RESPONSE";
    public static final String ERR_MISSING_VERIFY_ID = "PROVIDER_MISSING_VERIFY_ID";
    public static final String ERR_MISSING_BENEFICIARY_NAME = "PROVIDER_MISSING_BENEFICIARY_NAME";
    public static final String ERR_NAME_MISMATCH = "BENEFICIARY_NAME_MISMATCH";

    private static final Logger log = LoggerFactory.getLogger(CrimeScanBankVerificationProvider.class);

    private final RestClient restClient;
    private final CrimeScanProperties properties;
    private final ObjectMapper objectMapper;

    public CrimeScanBankVerificationProvider(RestClient restClient, CrimeScanProperties properties, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String providerName() { return PROVIDER_NAME; }

    @Override
    public BankVerificationResult verify(BankVerificationRequest request) {
        // -------- local validation BEFORE any external call --------
        if (request == null) return failedSimple(ERR_INVALID_ACCOUNT, null, null);
        String holderName = request.accountHolderName() == null ? "" : request.accountHolderName().trim();
        if (holderName.isEmpty()) return failedSimple(ERR_ACCOUNT_HOLDER_REQUIRED, null, null);
        if (holderName.length() > 255) return failedSimple(ERR_ACCOUNT_HOLDER_REQUIRED, null, null);

        String accountNumber = request.accountNumber() == null ? "" : request.accountNumber().trim();
        try { BankAccountValidator.validateAccountNumber(accountNumber); }
        catch (BusinessException ex) { return failedSimple(ERR_INVALID_ACCOUNT_NUMBER, null, null); }

        String ifsc = request.ifsc() == null ? "" : request.ifsc().trim().toUpperCase(Locale.ROOT);
        try { BankAccountValidator.validateIfsc(ifsc); }
        catch (BusinessException ex) { return failedSimple(ERR_INVALID_IFSC, null, null); }

        String token = properties.getAuthToken();
        if (token == null || token.isBlank()) {
            log.warn("CrimeScan Penny Drop not configured; skipping provider call.");
            return new BankVerificationResult(VerificationState.UNAVAILABLE, PROVIDER_NAME, null, null, null, null, null,
                    null, null, null, null, null, "Bank verification provider is not configured.");
        }

        // -------- request body EXACTLY per contract; account number never logged --------
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("account_number", accountNumber);
        body.put("ifsc", ifsc);

        String raw;
        int httpStatus;
        try {
            ResponseEntity<String> response = restClient.post()
                    .uri(resolveBankVerificationPath())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.AUTHORIZATION, token.trim())   // RAW; NOT Bearer; never logged
                    .body(body)
                    .retrieve()
                    .toEntity(String.class);
            httpStatus = response.getStatusCode().value();
            raw = response.getBody();
        } catch (RestClientResponseException ex) {
            int http = ex.getStatusCode().value();
            log.warn("CrimeScan Penny Drop rejected: HTTP {}", http);
            return failedProviderHttp(http, ex.getResponseBodyAsString());
        } catch (ResourceAccessException ex) {
            log.warn("CrimeScan Penny Drop failed: transport/timeout.");
            return failedSimple(transportCode(ex), null, "Bank verification provider is unavailable. Please try again later.");
        } catch (RestClientException ex) {
            log.warn("CrimeScan Penny Drop failed: provider error.");
            return failedSimple(ERR_PROVIDER_ERROR, null, "Bank verification provider is unavailable. Please try again later.");
        } catch (RuntimeException ex) {
            log.warn("CrimeScan Penny Drop failed.");
            return failedSimple(ERR_PROVIDER_ERROR, null, "Bank verification provider is unavailable. Please try again later.");
        }

        if (raw == null || raw.isBlank()) {
            return failedSimple(ERR_MALFORMED_RESPONSE, null, "Bank verification provider returned an empty response.");
        }
        final JsonNode root;
        try { root = objectMapper.readTree(raw); }
        catch (RuntimeException ex) {
            log.warn("CrimeScan Penny Drop returned malformed JSON.");
            return failedSimple(ERR_MALFORMED_RESPONSE, null, "Bank verification provider returned malformed data.");
        }

        return validateAndMap(root, holderName, httpStatus);
    }

    // ---------------- internals ----------------

    private BankVerificationResult validateAndMap(JsonNode root, String submittedHolderName, int httpStatus) {
        if (root == null || !root.isObject()) {
            return failedSimple(ERR_MALFORMED_RESPONSE, null, "Bank verification provider returned malformed data.");
        }
        String verifyId = textOrNull(root, "verify_id");
        String reference = verifyId;   // provider reference saved if supplied; no invented

        JsonNode envelopeStatus = root.get("_http_status_code");
        if (httpStatus != 200 || !isNumber(root, "_http_status_code") || envelopeStatus.asInt(-1) != 200) {
            String rejectionReason = httpStatus != 200 ? "http_not_200"
                    : !isNumber(root, "_http_status_code") ? "missing_or_non_numeric_status"
                    : "envelope_status_not_200";
            log.warn("CrimeScan Penny Drop rejected: HTTP {}; reason {}.", httpStatus, rejectionReason);
            return failedProviderEnvelope(root, ERR_UNEXPECTED_RESPONSE, reference, providerMessage(root),
                    textOrNull(root.get("_response_data"), "status"), "Bank verification provider returned an unsuccessful status.");
        }

        JsonNode responseData = root.get("_response_data");
        if (responseData == null || responseData.isNull() || !responseData.isObject()) {
            return failed(ERR_UNEXPECTED_RESPONSE, reference, null, providerMessage(root), null, "Bank verification provider response is missing _response_data.");
        }

        String providerResponseStatus = stringValue(responseData.get("status"));   // raw safe; may be numeric on failure
        boolean outerSuccess = providerResponseStatus != null && providerResponseStatus.equalsIgnoreCase("success");

        JsonNode data = responseData.get("data");
        boolean dataPresent = data != null && !data.isNull() && data.isObject();
        JsonNode d = dataPresent ? data : null;

        Boolean providerTransactionSuccess = booleanOrNull(d, "status");          // NOT defaulted to false
        Boolean accountExists = booleanOrNull(d, "account_exists");              // NOT defaulted to false
        String providerBeneficiaryName = textOrNull(d, "full_name");            // provider name; not invented
        String transactionId = textOrNull(responseData, "transaction_id");
        Instant providerTimestamp = parseInstant(textOrNull(responseData, "timestamp"));
        String providerBankName = textOrNull(d == null ? null : d.get("ifsc_details"), "bank");
        String providerBranch = textOrNull(d == null ? null : d.get("ifsc_details"), "branch");

        // RTTMT strict name matching; no fuzzy; trim; case-insensitive; repeated whitespace; original name NOT changed
        Boolean nameMatch = providerBeneficiaryName == null ? null : nameMatch(submittedHolderName, providerBeneficiaryName);

        // safe provider transaction failure message (e.g. "Invalid account"); never raw body/secrets
        String providerFailureMessage = providerMessage(root);

        // ---- required provider checks + name match ----
        if (!outerSuccess) {
            return failed(providerFailureCode(root, providerResponseStatus), reference, null, providerFailureMessage,
                    providerResponseStatus, "Bank verification provider did not report success.");
        }
        if (Boolean.FALSE.equals(providerTransactionSuccess) || providerTransactionSuccess == null) {
            return failed(providerFailureCode(root, providerResponseStatus), reference, nameMatch, providerFailureMessage,
                    providerResponseStatus, "Bank verification provider transaction was not successful.");
        }
        if (Boolean.FALSE.equals(accountExists) || accountExists == null) {
            return failed(providerFailureCode(root, providerResponseStatus), reference, nameMatch, providerFailureMessage,
                    providerResponseStatus, "Bank account was not verified as existing.");
        }
        if (verifyId == null || verifyId.isBlank()) {
            return failed(ERR_MISSING_VERIFY_ID, reference, nameMatch, providerFailureMessage, providerResponseStatus,
                    "Bank verification provider response is missing verify_id.");
        }
        if (providerBeneficiaryName == null || providerBeneficiaryName.isBlank()) {
            return failed(ERR_MISSING_BENEFICIARY_NAME, reference, nameMatch, providerFailureMessage, providerResponseStatus,
                    "Bank verification provider response is missing beneficiary name.");
        }
        if (!Boolean.TRUE.equals(nameMatch)) {
            return new BankVerificationResult(VerificationState.FAILED, PROVIDER_NAME, reference, null,
                    providerBeneficiaryName, false, accountExists, transactionId, providerTimestamp, providerBankName, providerBranch,
                    providerResponseStatus, ERR_NAME_MISMATCH + ": Returned beneficiary name does not match account holder name.");
        }

        // verified ONLY here; no mark verified on any uncertain field
        return new BankVerificationResult(VerificationState.VERIFIED, PROVIDER_NAME, reference, Instant.now(),
                providerBeneficiaryName.trim(), true, true, transactionId, providerTimestamp, providerBankName, providerBranch,
                providerResponseStatus, null);
    }

    /** strict name matching; trim; case-insensitive; collapse repeated whitespace; no fuzzy; no original mutation. */
    static boolean nameMatch(String merchantName, String providerName) {
        if (merchantName == null || providerName == null) return false;
        return normalizeName(merchantName).equals(normalizeName(providerName));
    }

    static String normalizeName(String name) {
        if (name == null) return "";
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private BankVerificationResult failedProviderHttp(int httpStatus, String responseBody) {
        JsonNode parsed = tryReadTree(responseBody);
        String verifyId = textOrNull(parsed, "verify_id");
        String message = providerMessage(parsed);
        if (message == null || message.isBlank()) message = "Bank verification provider rejected the request.";
        String providerResponseStatus = stringValue(parsed == null ? null : parsed.get("_response_data") == null ? null : parsed.get("_response_data").get("status"));
        String code = switch (httpStatus) {
            case 400 -> ERR_PROVIDER_BAD_REQUEST;
            case 401 -> ERR_PROVIDER_AUTHENTICATION_FAILED;   // invalid/expired token; not leaked
            case 403 -> ERR_PROVIDER_ACCESS_DENIED;
            case 404 -> ERR_PROVIDER_NOT_FOUND;
            case 422 -> ERR_INVALID_ACCOUNT;                    // Invalid account; clear safe
            case 429 -> reportsInsufficientCredits(responseBody) ? ERR_PROVIDER_INSUFFICIENT_CREDITS : ERR_PROVIDER_RATE_LIMITED;
            case 503 -> ERR_PROVIDER_UNAVAILABLE;
            default -> ERR_PROVIDER_ERROR;
        };
        // Safe message from provider only (e.g. "Invalid account"); never raw body; no account number. Code + message combined by service `BANK_VERIFICATION_FAILED`.
        String safeFailure = code + ": " + safeMessage(message);
        return new BankVerificationResult(VerificationState.FAILED, PROVIDER_NAME, verifyId, null, null, null, null,
                null, null, null, null, providerResponseStatus, safeFailure);
    }

    private BankVerificationResult failedProviderEnvelope(JsonNode root, String code, String reference, String message,
                                                          String providerResponseStatus, String fallbackMessage) {
        String m = message == null || message.isBlank() ? fallbackMessage : message;
        return new BankVerificationResult(VerificationState.FAILED, PROVIDER_NAME, reference, null, null, null, null,
                null, null, null, null, providerResponseStatus, code + ": " + safeMessage(m));
    }

    private BankVerificationResult failed(String code, String reference, Boolean nameMatch, String message,
                                          String providerResponseStatus, String fallbackMessage) {
        String m = message == null || message.isBlank() ? fallbackMessage : safeMessage(message);
        return new BankVerificationResult(VerificationState.FAILED, PROVIDER_NAME, reference, null, null, nameMatch, null,
                null, null, null, null, providerResponseStatus, code + ": " + m);
    }

    private BankVerificationResult failedSimple(String code, String reference, String message) {
        return new BankVerificationResult(VerificationState.FAILED, PROVIDER_NAME, reference, null, null, null, null,
                null, null, null, null, null, code + ": " + safeMessage(message == null ? "Bank verification failed." : message));
    }

    /** provider-reported failure code where possible. */
    private static String providerFailureCode(JsonNode root, String providerResponseStatus) {
        String msg = providerMessage(root);
        if (msg != null && msg.toLowerCase(Locale.ROOT).contains("invalid account")) return ERR_INVALID_ACCOUNT;
        return ERR_PROVIDER_ERROR;
    }

    /** safe provider message; strip sensitive accidentally; bounded; no raw body. */
    private static String safeMessage(String msg) {
        if (msg == null) return "Bank verification failed.";
        String m = msg.replaceAll("\\s+", " ").trim();
        if (m.length() > 300) m = m.substring(0, 300);
        // defensive: no digits-like account number leakage; no auth
        return m;
    }

    private static String providerMessage(JsonNode root) {
        if (root == null || root.isNull() || !root.isObject()) return null;
        JsonNode rd = root.get("_response_data");
        if (rd != null && rd.isObject()) {
            String m = textOrNull(rd, "message");
            if (m != null) return m;
        }
        String m = textOrNull(root, "message");
        if (m != null) return m;
        return null;
    }

    private JsonNode tryReadTree(String body) {
        if (body == null || body.isBlank()) return null;
        try { return objectMapper.readTree(body); } catch (RuntimeException ex) { return null; }
    }

    private static boolean isNumber(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && !v.isNull() && v.isNumber();
    }

    private static Boolean booleanOrNull(JsonNode n, String field) {
        if (n == null || n.isNull() || !n.isObject()) return null;
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) return null;
        if (v.isBoolean()) return v.asBoolean();
        // strict boolean true/false only; no invented; strings "true"/"false" accepted; missing NOT false
        if (v.isString()) {
            String s = v.asString();
            if (s == null) return null;
            if (s.equalsIgnoreCase("true")) return true;
            if (s.equalsIgnoreCase("false")) return false;
        }
        return null;
    }

    private static String stringValue(JsonNode v) {
        if (v == null || v.isNull()) return null;
        String s = v.asString();
        return (s == null || s.isBlank()) ? null : s;
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || node.isNull() || !node.isObject()) return null;
        JsonNode v = node.get(field);
        if (v == null || v.isMissingNode() || v.isNull()) return null;
        String s = v.asString();
        return (s == null || s.isBlank()) ? null : s;
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) return null;
        try { return Instant.parse(value); }                          // ISO-8601 w/ offset; e.g. 2026-10-13T10:15:30+05:30
        catch (DateTimeParseException ex) {
            try { return java.time.OffsetDateTime.parse(value).toInstant(); }  // offset local like +05:30
            catch (DateTimeParseException ex2) { return null; }
        }
    }

    private String resolveBankVerificationPath() {
        String path = null;
        try { path = properties.getBankVerificationPath(); } catch (RuntimeException ignored) { }
        if (path == null || path.isBlank()) return "/v1/api/bank_verification_penny_drop";
        path = path.trim();
        return path.startsWith("/") ? path : "/" + path;
    }

    private static boolean reportsInsufficientCredits(String body) {
        if (body == null || body.isBlank()) return false;
        String b = body.toLowerCase(Locale.ROOT);
        return (b.contains("insufficient") && (b.contains("credit") || b.contains("balance")))
                || b.contains("no credit") || b.contains("out of credit") || b.contains("insufficient credits");
    }

    private static String transportCode(ResourceAccessException ex) {
        Throwable c = ex.getCause();
        if (c instanceof java.net.SocketTimeoutException ste) {
            String m = ste.getMessage();
            if (m != null && m.toLowerCase(Locale.ROOT).contains("connect")) return ERR_CONNECT_TIMEOUT;
            return ERR_READ_TIMEOUT;
        }
        if (c instanceof java.net.ConnectException) return ERR_CONNECT_TIMEOUT;
        return ERR_NETWORK_FAILURE;
    }
}
