package com.rttmt.modules.onboarding.enums;

/**
 * Step 8 PEP applicant DECLARATION. Matches existing frontend `PepStatus`
 * (`NO`|`YES`|`UNKNOWN`); NOT preselected; NOT independent PEP screening /
 * verification; not a fabricated verification state. Step 8 merchant-level;
 * does not duplicate Step 6 per-UBO `is_pep`. `UNKNOWN` = pending inquiry
 * (applicant-declared), not a screening result.
 */
public enum PepStatus {
    NO,       // frontend "No PEP"; NOT preselected
    YES,      // frontend "Yes - Disclose"; conditional `pepDetails` required
    UNKNOWN   // frontend "Pending Inquiry"; conditional `pepDetails` required; NOT a screening outcome
}
