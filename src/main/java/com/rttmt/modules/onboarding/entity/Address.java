package com.rttmt.modules.onboarding.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Reusable address value object. Embedded twice in `merchant_onboarding_details`
 * (`registeredAddress`, `operatingAddress`) with `@AttributeOverrides`
 * (`reg_*`, `opr_*`). NOT a separate table; NOT JSON.
 *
 * <p>Reconciliation: task actual fields = Address Line 1/2, Landmark, City,
 * State, PIN. Architecture base = addressLine/pinCode/city/state (+ optional
 * houseBuildingFloor/country). We keep `addressLine` + `pinCode` + `city` +
 * `state`, add `addressLine2` + `landmark`, **no `country`** (not in screenshot;
 * defaults India in app), no separate `houseBuildingFloor`.
 */
@Embeddable
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Address {

    @Column(name = "address_line", length = 255)
    private String addressLine;          // Address Line 1

    @Column(name = "address_line2", length = 255)
    private String addressLine2;         // Address Line 2 (optional)

    @Column(name = "landmark", length = 255)
    private String landmark;             // optional

    @Column(name = "city", length = 150)
    private String city;

    @Column(name = "state", length = 100)
    private String state;                // Indian state / UT

    @Column(name = "pin_code", length = 6)
    private String pinCode;              // Indian 6-digit PIN
}

