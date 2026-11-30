package com.rocketcredit.backend.partners;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Partner lookups; the slug is the public identifier. */
public interface PartnerRepository extends JpaRepository<PartnerEntity, Long> {
    Optional<PartnerEntity> findBySlug(String slug);
}
