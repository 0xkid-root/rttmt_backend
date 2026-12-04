package com.rttmt.modules.onboarding.enums;

/**
 * Step 8 FATCA/CRS classification. Matches existing frontend
 * `FatcaCrsClassification`; NO invented categories; NOT preselected; NOT
 * externally verified (self-certification only). `REPORTABLE_US`/`REPORTABLE_OTHER`
 * require conditional `fatcaCrsGiinOrTin`.
 */
public enum FatcaCrsClassification {
    NON_REPORTABLE,
    REPORTABLE_US,
    REPORTABLE_OTHER,
    EXEMPT
}
