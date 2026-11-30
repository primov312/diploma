package com.rocketcredit.backend.partners;

import java.math.BigDecimal;
import java.util.List;

/** Response bodies of the partner and catalog endpoints. */
public final class PartnerDtos {
    private PartnerDtos() {}

    /** A partner in the store list. */
    public record PartnerSummary(Long id, String slug, String displayName, BigDecimal amountCap, String currency) {
        static PartnerSummary from(PartnerEntity p) {
            return new PartnerSummary(p.getId(), p.getSlug(), p.getDisplayName(), p.getAmountCap(), p.getCurrency());
        }
    }

    /** A product as shown in a store. */
    public record Product(Long id, String fixtureId, String name, String description, String category,
                          String imagePath, String imageAlt, BigDecimal price, String currency) {
        static Product from(ProductEntity p) {
            return new Product(p.getId(), p.getFixtureId(), p.getName(), p.getDescription(), p.getCategory(),
                    p.getImagePath(), p.getImageAlt(), p.getPrice(), p.getCurrency());
        }
    }

    /** A marketplace entry: the product plus the seller that finances it. */
    public record CatalogItem(Long id, String name, String description, String category, String imagePath,
                              String imageAlt, BigDecimal price, String currency,
                              String partnerSlug, String partnerName, BigDecimal partnerAmountCap) {
        static CatalogItem from(ProductEntity p, PartnerEntity partner) {
            return new CatalogItem(p.getId(), p.getName(), p.getDescription(), p.getCategory(), p.getImagePath(),
                    p.getImageAlt(), p.getPrice(), p.getCurrency(), partner.getSlug(), partner.getDisplayName(),
                    partner.getAmountCap());
        }
    }

    /** A partner with its products. */
    public record PartnerDetail(Long id, String slug, String displayName, BigDecimal amountCap, String currency,
                                List<Product> products) {}
}
