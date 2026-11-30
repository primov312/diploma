package com.rocketcredit.backend.users;

import org.springframework.data.jpa.repository.JpaRepository;

/** Synthetic financial profiles, keyed by user id. */
public interface DemoFinancialProfileRepository extends JpaRepository<DemoFinancialProfileEntity, Long> {
}
