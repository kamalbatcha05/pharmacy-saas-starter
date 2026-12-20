package com.pharmacysaas.pos;

import com.pharmacysaas.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pos")
@Tag(name = "Point of sale", description = "Shop-scoped pharmacy checkout, payments, and sales receipts.")
@SecurityRequirement(name = "bearerAuth")
public class PosController {
    private final PosService posService;

    public PosController(PosService posService) {
        this.posService = posService;
    }

    @PostMapping("/checkout")
    @Operation(summary = "Complete a POS checkout", description = "Deducts in-date stock by FEFO in inventory units, records the sale and stock movements atomically, and creates a cash payment or UPI payment intent. Tablet products can be sold as strips or individual tablets.")
    public PosService.SaleView checkout(@AuthenticationPrincipal UserPrincipal principal,
                                        @Valid @RequestBody CheckoutRequest request) {
        return posService.checkout(principal, request);
    }

    @GetMapping("/sales")
    @Operation(summary = "List recent shop sales")
    public List<PosService.SaleSummary> listRecent(@AuthenticationPrincipal UserPrincipal principal,
                                                   @RequestParam UUID shopId) {
        return posService.listRecent(principal, shopId);
    }

    @GetMapping("/sales/{saleId}")
    @Operation(summary = "Get sale receipt")
    public PosService.SaleView getSale(@AuthenticationPrincipal UserPrincipal principal,
                                       @RequestParam UUID shopId,
                                       @PathVariable UUID saleId) {
        return posService.getSale(principal, shopId, saleId);
    }

    @PostMapping("/sales/{saleId}/confirm-payment")
    @Operation(summary = "Confirm UPI payment", description = "Marks a pending UPI payment as paid after shop staff verify receipt in their UPI app.")
    public PosService.SaleView confirmUpiPayment(@AuthenticationPrincipal UserPrincipal principal,
                                                 @RequestParam UUID shopId,
                                                 @PathVariable UUID saleId) {
        return posService.confirmUpiPayment(principal, shopId, saleId);
    }

    @PostMapping("/sales/{saleId}/cancel")
    @Operation(summary = "Cancel unpaid UPI sale", description = "Cancels a pending UPI sale and restores its stock with compensating stock movements.")
    public PosService.SaleView cancelPendingUpiSale(@AuthenticationPrincipal UserPrincipal principal,
                                                    @RequestParam UUID shopId,
                                                    @PathVariable UUID saleId) {
        return posService.cancelPendingUpiSale(principal, shopId, saleId);
    }

    public record CheckoutRequest(@NotNull UUID shopId,
                                  @NotEmpty @Size(max = 100) List<@Valid CheckoutItem> items,
                                  @Size(max = 160) String customerName,
                                  @Pattern(regexp = "^[+0-9() -]{6,30}$",
                                          message = "Enter a valid phone number")
                                  String customerPhone,
                                  @NotNull @Pattern(regexp = "^(?i:CASH|UPI)$",
                                          message = "Payment method must be CASH or UPI")
                                  String paymentMethod) {}

    public record CheckoutItem(@NotNull UUID medicineId,
                               @Schema(description = "Number of sale units (packs, strips, or tablets)")
                               @Min(1) @Max(100_000) int quantity,
                               UUID batchId,
                               @Schema(description = "PACK for non-tablet products; STRIP or TABLET for tablet products")
                               @NotNull @Pattern(regexp = "^(?i:PACK|STRIP|TABLET)$",
                                       message = "Sale unit must be PACK, STRIP, or TABLET")
                               String saleUnit) {}
}
