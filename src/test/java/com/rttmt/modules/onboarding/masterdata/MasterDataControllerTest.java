package com.rttmt.modules.onboarding.masterdata;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.service.businessprofile.BusinessCategoryMapping;
import com.rttmt.shared.security.OnboardingAuthorities;
import com.rttmt.shared.security.OnboardingPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MasterDataControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BusinessCategoryMapping categoryMapping;

    private org.springframework.test.web.servlet.request.RequestPostProcessor authenticatedMerchant() {
        OnboardingPrincipal principal = new OnboardingPrincipal(
                "123", "merchant@example.com", "919876543210");
        var auth = UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                List.of(new SimpleGrantedAuthority(OnboardingAuthorities.ONBOARDING_ACCESS)));
        return authentication(auth);
    }

    @Test
    void businessCategoriesReturnsAllExistingCategories() throws Exception {
        mvc.perform(get("/api/v1/master-data/business-categories")
                        .with(authenticatedMerchant()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(BusinessCategory.values().length)))
                .andExpect(jsonPath("$.data[0].code").value("SOFTWARE_TECHNOLOGY_SAAS"))
                .andExpect(jsonPath("$.data[0].label").value("Software & Technology (SaaS)"));
    }

    @Test
    void everyCategoryReturnsItsExistingSubcategories() throws Exception {
        for (BusinessCategory category : BusinessCategory.values()) {
            var expected = categoryMapping.subcategoriesFor(category);
            mvc.perform(get("/api/v1/master-data/business-categories/{categoryCode}/subcategories",
                                category.name())
                            .with(authenticatedMerchant()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data", hasSize(expected.size())))
                    .andExpect(jsonPath("$.data[*].value",
                            containsInAnyOrder(expected.toArray(new String[0]))))
                    .andExpect(jsonPath("$.data[*].label",
                            containsInAnyOrder(expected.toArray(new String[0]))));
        }
    }

    @Test
    void invalidCategoryCodeReturnsBadRequest() throws Exception {
        mvc.perform(get("/api/v1/master-data/business-categories/NOPE/subcategories")
                        .with(authenticatedMerchant()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("INVALID_BUSINESS_CATEGORY"));
    }

    @Test
    void monthlyVolumesReturnsAllFiveExistingTiers() throws Exception {
        mvc.perform(get("/api/v1/master-data/monthly-transaction-volumes")
                        .with(authenticatedMerchant()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data", hasSize(ExpectedMonthlyVolume.values().length)))
                .andExpect(jsonPath("$.data[0].code").value("TIER_1"))
                .andExpect(jsonPath("$.data[0].label").value("Under ₹1 Lakh / month"))
                .andExpect(jsonPath("$.data[4].code").value("TIER_5"))
                .andExpect(jsonPath("$.data[4].label").value("Above ₹10 Crores / month (Enterprise)"));
    }

    @Test
    void missingJwtReturnsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/master-data/business-categories"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @WithMockUser(authorities = "ROLE_USER")
    void authenticatedPrincipalWithoutOnboardingAuthorityReturnsForbidden() throws Exception {
        mvc.perform(get("/api/v1/master-data/monthly-transaction-volumes"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCESS_DENIED"));
    }
}
