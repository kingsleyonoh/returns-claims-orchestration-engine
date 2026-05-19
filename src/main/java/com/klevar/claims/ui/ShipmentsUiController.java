package com.klevar.claims.ui;

import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.shipment.ShipmentQueryService;
import com.klevar.claims.tenant.SessionTenantContextResolver;

@Controller
@RequestMapping("/shipments")
public class ShipmentsUiController {

    private final SessionTenantContextResolver resolver;
    private final ShipmentQueryService shipmentQueryService;
    private final ClaimQueryService claimQueryService;

    public ShipmentsUiController(SessionTenantContextResolver resolver, ShipmentQueryService shipmentQueryService,
            ClaimQueryService claimQueryService) {
        this.resolver = resolver;
        this.shipmentQueryService = shipmentQueryService;
        this.claimQueryService = claimQueryService;
    }

    @GetMapping("/{id}")
    public String shipmentDetail(@PathVariable UUID id, HttpServletRequest request, Model model) {
        TenantContext tenantContext = resolver.resolve(request);
        model.addAttribute("shipment", shipmentQueryService.get(tenantContext, id));
        model.addAttribute("events", shipmentQueryService.listEvents(tenantContext, id));
        model.addAttribute("linkedClaims", claimQueryService.linkedToShipment(tenantContext, id));
        return "shipments/detail";
    }
}
