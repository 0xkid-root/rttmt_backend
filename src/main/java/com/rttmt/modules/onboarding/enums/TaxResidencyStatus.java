package com.rttmt.modules.onboarding.enums;

/**
 * Step 8 entity tax residency. Matches existing frontend `TaxResidencyStatus`
 * (`INDIA_ONLY`|`OTHER`); NOT preselected. `OTHER` (foreign/multiple) requires
 * conditional `taxResidencyCountry` + `foreignTaxIdNumber`. Not externally
 * verified. (Note: task wording `FOREIGN_MULTIPLE` vs frontend `OTHER`.)
 */
public enum TaxResidencyStatus {
    INDIA_ONLY,
    OTHER   // frontend "Foreign / Multiple"; task wording FOREIGN_MULTIPLE; conditional fields required
}
