// AI-assisted (Claude), 2026; reviewed by the author.
package com.rocketcredit.backend.seller;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Everything a seller can read. None of these records has a field for a customer's e-mail, name, financial
 * inputs, address, scores, reason codes or consents; a customer appears only as a pseudonymous reference.
 */
public final class SellerDtos {
    private SellerDtos() {}

    /** The seller's partner. */
    public record Partner(String slug, String name, BigDecimal amountCap, boolean active) {}

    /** Orders and financed principal on one day. */
    public record DayPoint(LocalDate day, long orders, BigDecimal principal) {}

    /** Key figures for the seller start page. */
    public record Overview(Partner partner, Map<String, Long> applicationsByDecision, long financedOrders,
                           BigDecimal financedPrincipal, long activeLoans, long closedLoans, List<DayPoint> last30Days) {}

    /** One financed order: the loan Rocket Credit opened when the customer accepted. */
    public record Order(long orderRef, String customerRef, String productName, BigDecimal principal,
                        String termUnit, int installmentCount, String loanStatus, OffsetDateTime createdAt) {}

    /** One page of results. */
    public record Page<T>(List<T> items, int page, int size, long total) {}

    /** A product as the seller sees it. */
    public record Product(long id, String name, String description, String category, String imagePath,
                          String imageAlt, BigDecimal price, boolean active) {}

    /** One image from the fixed image set. */
    public record Image(String path, String alt) {}

    /** The catalogue plus the choices the form may offer, so the client validates with the server's rules. */
    public record Catalogue(Partner partner, List<String> categories, List<Image> images, List<Product> items) {}

    /** Body for creating or editing a product. */
    public record ProductForm(
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Size(max = 500) String description,
            @NotBlank @Size(max = 50) String category,
            @NotBlank @Size(max = 180) String imagePath,
            @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal price
    ) {}
}
