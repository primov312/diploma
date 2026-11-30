package com.rocketcredit.backend.fixtures;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.rocketcredit.backend.AbstractIntegrationTest;
import com.rocketcredit.backend.partners.PartnerRepository;
import com.rocketcredit.backend.partners.ProductRepository;
import com.rocketcredit.backend.transactions.TransactionRepository;
import com.rocketcredit.backend.users.DemoFinancialProfileRepository;
import com.rocketcredit.backend.users.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

/** Demo data: catalog, personas, starter data and staff accounts, loaded once and idempotently. */
class DemoDataTest extends AbstractIntegrationTest {

    @Autowired DemoDataLoader loader;
    @Autowired UserRepository users;
    @Autowired PartnerRepository partners;
    @Autowired ProductRepository products;
    @Autowired TransactionRepository transactions;
    @Autowired DemoFinancialProfileRepository profiles;

    private static final String DEMO_PASSWORD = "rocket-demo-123";

    @Test
    void catalogAndPersonasAreSeeded() {
        assertThat(partners.findAll()).extracting("slug").contains("streambox", "markethub", "threadly");
        assertThat(products.count()).isGreaterThanOrEqualTo(90);
        for (var partner : partners.findAll().stream().filter(p -> java.util.Set.of("streambox","markethub","threadly").contains(p.getSlug())).toList()) {
            assertThat(products.findByPartnerIdOrderByName(partner.getId())).hasSize(30)
                    .allMatch(p -> p.getDescription() != null && !p.getDescription().isBlank())
                    .allMatch(p -> p.getImagePath().startsWith("/catalog/") && p.getImagePath().endsWith(".jpg"));
        }
        for (String who : new String[] {"avery", "riley", "drew", "casey"}) {
            var u = users.findByEmail(who + "@demo.rocket.local").orElseThrow();
            assertThat(profiles.findById(u.getId())).isPresent();
            assertThat(transactions.findByUserIdOrderByOccurredOnDesc(u.getId())).isNotEmpty();
        }
        // Avery has 12 + 8 + 5 purchases, all with stable fixture ids
        var avery = users.findByEmail("avery@demo.rocket.local").orElseThrow();
        assertThat(transactions.findByUserIdOrderByOccurredOnDesc(avery.getId())).hasSize(25)
                .allMatch(t -> t.getFixtureId().startsWith("avery-"));
    }

    @Test
    void repeatedLoadingInsertsNothing() {
        long usersBefore = users.count();
        long txBefore = transactions.count();

        var second = loader.load();

        assertThat(second.usersCreated()).isZero();
        assertThat(second.transactionsInserted()).isZero();
        assertThat(second.historyMonthsInserted()).isZero();
        assertThat(second.staffCreated()).isZero();
        assertThat(users.count()).isEqualTo(usersBefore);
        assertThat(transactions.count()).isEqualTo(txBefore);
    }

    @Test
    void demoCustomersHaveTwoYearsOfSyntheticAffordabilityHistory() throws Exception {
        MockHttpSession avery = login("avery@demo.rocket.local", DEMO_PASSWORD);

        mvc.perform(get("/api/me/affordability/history?months=24").session(avery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(24))
                .andExpect(jsonPath("$[?(@.dataSource == 'SYNTHETIC')]", hasSize(23)))
                .andExpect(jsonPath("$[0].amount").value(1450.0))
                .andExpect(jsonPath("$[0].formulaVersion").value("demo-history-v1"))
                .andExpect(jsonPath("$[0].partnerAmounts.streambox").value(600.0))
                .andExpect(jsonPath("$[22].amount").value(2120.0));
    }

    @Test
    void demoCustomersSeeTheirOwnThreePartnerHistory() throws Exception {
        MockHttpSession avery = login("avery@demo.rocket.local", DEMO_PASSWORD);
        MockHttpSession casey = login("casey@demo.rocket.local", DEMO_PASSWORD);

        mvc.perform(get("/api/transactions").session(avery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(25))
                .andExpect(jsonPath("$[?(@.partnerSlug == 'streambox')]", hasSize(12)))
                .andExpect(jsonPath("$[?(@.partnerSlug == 'markethub')]", hasSize(8)))
                .andExpect(jsonPath("$[?(@.partnerSlug == 'threadly')]", hasSize(5)))
                .andExpect(jsonPath("$[?(@.status == 'REFUNDED')]", hasSize(1)))
                .andExpect(jsonPath("$[0].occurredOn").value("2026-09-01"));   // newest first

        mvc.perform(get("/api/transactions").param("partner", "markethub").session(avery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[*].partnerSlug", org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("markethub"))));

        mvc.perform(get("/api/transactions").param("partner", "no-such-store").session(avery))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/transactions").session(casey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(17))
                .andExpect(jsonPath("$[?(@.partnerSlug == 'streambox')]", hasSize(10)));

        mvc.perform(get("/api/me/profile").session(avery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyIncome").value(2000.00))
                .andExpect(jsonPath("$.syntheticSource").value("FIXTURE"))
                .andExpect(jsonPath("$.accountAgeMonths").value(org.hamcrest.Matchers.greaterThanOrEqualTo(29)));
    }

    @Test
    void newRegistrationGetsALabelledStarterDatasetNotSomeoneElsesHistory() throws Exception {
        String email = uniqueEmail();
        MockHttpSession session = registerAndLogin(email);
        Long id = users.findByEmail(email).orElseThrow().getId();

        mvc.perform(get("/api/me/profile").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syntheticSource").value("STARTER"))
                .andExpect(jsonPath("$.profileComplete").value(false))
                .andExpect(jsonPath("$.accountAgeMonths").value(0));

        var history = transactions.findByUserIdOrderByOccurredOnDesc(id);
        assertThat(history).hasSize((int) partners.count())
                .allMatch(t -> t.getFixtureId().startsWith(StarterDataService.STARTER_PREFIX + id + "-"))
                .allMatch(t -> t.getDescription().startsWith("[Synthetic starter data]"));

        mvc.perform(get("/api/transactions").session(session))
                .andExpect(jsonPath("$.length()").value(history.size()))
                .andExpect(jsonPath("$[?(@.description =~ /^\\[Synthetic starter data\\].*/)]", hasSize(history.size())));
    }

    @Test
    void catalogIsPublicAndReadOnly() throws Exception {
        mvc.perform(get("/api/partners"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(3)))
                .andExpect(jsonPath("$[?(@.slug == 'markethub')].amountCap").value(1500.00));

        mvc.perform(get("/api/partners/threadly"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Zara"))
                .andExpect(jsonPath("$.products.length()").value(30))
                .andExpect(jsonPath("$.products[?(@.fixtureId == 'threadly-wool-coat')].description").isNotEmpty())
                .andExpect(jsonPath("$.products[?(@.fixtureId == 'threadly-wool-coat')].imagePath").value("/catalog/threadly-wool-coat.jpg"))
                .andExpect(jsonPath("$.products[?(@.fixtureId == 'threadly-wool-coat')].price").value(189.00));

        mvc.perform(get("/api/partners/nope")).andExpect(status().isNotFound());

        // the single marketplace lists every active product of every active partner, each labelled with its seller
        // (other tests switch some test products and partners off)
        long productCount = testJdbc.queryForObject(
                "SELECT count(*) FROM products p JOIN partners s ON s.id = p.partner_id WHERE p.active AND s.active", Long.class);
        mvc.perform(get("/api/catalog"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value((int) productCount))
                .andExpect(jsonPath("$[?(@.partnerSlug == 'threadly')]", hasSize(30)))
                .andExpect(jsonPath("$[?(@.imagePath == '/catalog/threadly-wool-coat.jpg')].partnerName").value("Zara"))
                .andExpect(jsonPath("$[0].partnerAmountCap").isNumber());

        // nothing under /api writes fixture values: there is no such route at all
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/me/profile"))
                .andExpect(status().isForbidden()); // CSRF first; even with a token there is no handler
    }

    // ---- roles (AI-assisted (Claude), 2026; reviewed by the author) ------------------------------

    @Test
    void staffAccountsAndSellerOrdersAreSeededWithoutTouchingThePersonas() {
        org.springframework.jdbc.core.JdbcTemplate jdbc = testJdbc;
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email='admin@demo.rocket.local'", String.class)).isEqualTo("ADMIN");
        for (String[] seller : new String[][] {{"netflix", "streambox"}, {"zara", "threadly"}, {"amazon", "markethub"}}) {
            assertThat(jdbc.queryForObject("""
                    SELECT p.slug FROM users u JOIN seller_accounts s ON s.user_id=u.id JOIN partners p ON p.id=s.partner_id
                    WHERE u.email=? AND u.role='SELLER'""", String.class, seller[0] + "@demo.rocket.local")).isEqualTo(seller[1]);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM loans l JOIN partners p ON p.id=l.partner_id WHERE p.slug=?",
                    Long.class, seller[1])).isGreaterThanOrEqualTo(4);
        }
        // the financed orders belong to their own synthetic customer; the four personas keep their seeded state
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM credit_applications a JOIN users u ON u.id=a.user_id
                WHERE a.reasons ? 'SYNTHETIC_SELLER_FIXTURE' AND u.email <> 'orders@demo.rocket.local'""", Long.class)).isZero();
        for (String who : new String[] {"avery", "riley", "drew", "casey"}) {
            var u = users.findByEmail(who + "@demo.rocket.local").orElseThrow();
            assertThat(u.getRole().name()).isEqualTo("CUSTOMER");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions WHERE user_id=? AND fixture_id LIKE 'seller-orders-%'",
                    Long.class, u.getId())).isZero();
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM loans l JOIN users u ON u.id=l.user_id
                WHERE u.email='orders@demo.rocket.local' AND l.status='SETTLED_EARLY'""", Long.class)).isEqualTo(3);
        // wallet bookkeeping of the closed orders reconciles
        assertThat(jdbc.queryForObject("""
                SELECT w.balance = COALESCE((SELECT sum(amount) FROM wallet_entries e WHERE e.user_id=w.user_id),0)
                FROM wallet_accounts w JOIN users u ON u.id=w.user_id WHERE u.email='orders@demo.rocket.local'""", Boolean.class)).isTrue();
    }
}
