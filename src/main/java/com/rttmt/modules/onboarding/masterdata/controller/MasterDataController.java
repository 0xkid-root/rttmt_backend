package com.rttmt.modules.onboarding.masterdata.controller;

import com.rttmt.modules.onboarding.masterdata.dto.response.MasterDataOption;
import com.rttmt.modules.onboarding.masterdata.dto.response.SubcategoryOption;
import com.rttmt.modules.onboarding.masterdata.service.MasterDataService;
import com.rttmt.shared.response.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/master-data")
public class MasterDataController {

    private final MasterDataService masterDataService;

    public MasterDataController(MasterDataService masterDataService) {
        this.masterDataService = masterDataService;
    }

    @GetMapping("/business-categories")
    public ResponseEntity<ApiResponse<List<MasterDataOption>>> businessCategories() {
        return ResponseEntity.ok(ApiResponse.success(masterDataService.businessCategories()));
    }

    @GetMapping("/business-categories/{categoryCode}/subcategories")
    public ResponseEntity<ApiResponse<List<SubcategoryOption>>> subcategories(
            @PathVariable String categoryCode) {
        return ResponseEntity.ok(ApiResponse.success(masterDataService.subcategories(categoryCode)));
    }

    @GetMapping("/monthly-transaction-volumes")
    public ResponseEntity<ApiResponse<List<MasterDataOption>>> monthlyTransactionVolumes() {
        return ResponseEntity.ok(ApiResponse.success(masterDataService.monthlyTransactionVolumes()));
    }
}
