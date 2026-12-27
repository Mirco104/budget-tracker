package io.github.mirco104.budget.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** R69, P6, P7: the term of a saving item "in Depot" is booked as a transfer with both sides, and imports keep one each. */
@SpringBootTest
@Transactional
class DepotTransferTest {

    private static final String HEADER = "\"Booking Date\",\"Value Date\",\"Partner Name\",\"Partner Iban\",Type,"
            + "\"Payment Reference\",\"Account Name\",\"Amount (EUR)\"\n";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    @Autowired
    private EntityManager entityManager;

    private MockMvc mockMvc;
    private LocalDate today;
    private long giro;
    private long depot;

    @BeforeEach
    void setUp() throws Exception {
        User user = TestUsers.create(userService, "person-t@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        today = LocalDate.now(clock);
        giro = id(json(post("/api/bank-accounts"), "{\"name\": \"N26 Hauptkonto\"}"));
        depot = id(json(post("/api/bank-accounts"), "{\"name\": \"N26 Depot\", \"role\": \"DEPOT\"}"));
    }

    // --- helpers ---

    private String json(MockHttpServletRequestBuilder request, String body) throws Exception {
        String result = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        // The next request starts with an empty persistence context, as in production
        entityManager.flush();
        entityManager.clear();
        return result;
    }

    private String read(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        String result = mockMvc.perform(request).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        entityManager.flush();
        entityManager.clear();
        return result;
    }

    private static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private String item(String mode, long account, Long depotAccount) throws Exception {
        return json(post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "depotAccountId": %s,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "%s"}"""
                .formatted(account, depotAccount, today, today.toString().substring(0, 7), mode));
    }

    private List<Map<String, Object>> bookings() throws Exception {
        return JsonPath.read(read(get("/api/transactions").param("from", today.minusDays(20).toString())
                .param("to", today.plusDays(20).toString())), "$");
    }

    private Map<String, Object> on(long account) throws Exception {
        return bookings().stream().filter(b -> ((Number) b.get("accountId")).longValue() == account)
                .reduce((a, b) -> {
                    throw new AssertionError("two bookings on account " + account);
                }).orElseThrow(() -> new AssertionError("no booking on account " + account));
    }

    private double cash() throws Exception {
        List<Double> cash = JsonPath.read(read(get("/api/wealth")), "$.depotList[?(@.name == 'N26 Depot')].cash");
        return cash.isEmpty() ? 0 : cash.getFirst();
    }

    private double netWorth() throws Exception {
        return ((Number) JsonPath.read(read(get("/api/wealth")), "$.netWorth")).doubleValue();
    }

    private double saved() throws Exception {
        return ((Number) JsonPath.read(read(get("/api/dashboard").param("month", today.toString().substring(0, 7))),
                "$.saving.actual")).doubleValue();
    }

    private void pay(long item, String extra) throws Exception {
        json(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"%s\"%s}".formatted(item, today, extra));
    }

    private static String row(LocalDate date, String account, String amount) {
        return "%s,%s,\"Broker\",,\"Transfer\",\"Sparplan Welt\",%s,%s\n".formatted(date, date, account, amount);
    }

    private String preview(String rows) throws Exception {
        return read(multipart("/api/imports/preview")
                .file(new MockMultipartFile("file", "export.csv", "text/csv", (HEADER + rows).getBytes(StandardCharsets.UTF_8))));
    }

    /** Takes over the rows with one of the statuses, like the page: a row with "replaces" as Sparen. */
    private String commit(String preview, String... statuses) throws Exception {
        List<String> rows = new ArrayList<>();
        for (Map<String, Object> e : JsonPath.<List<Map<String, Object>>>read(preview, "$.entries")) {
            if (!List.of(statuses).contains(e.get("status"))) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> replaces = (Map<String, Object>) e.get("replaces");
            boolean saving = Boolean.TRUE.equals(e.get("saving"));
            @SuppressWarnings("unchecked")
            Map<String, Object> peer = (Map<String, Object>) e.get("transferPeer");
            Object peerFingerprint = peer == null || peer.get("line") == null ? null
                    : JsonPath.<List<String>>read(preview, "$.entries[?(@.line == " + peer.get("line") + ")].fingerprint").getFirst();
            rows.add("""
                    {"fingerprint": "%s", "source": "%s", "date": "%s", "amount": %s, "description": "%s",
                     "transfer": %s, "saving": %s, "transferPeerFingerprint": %s%s}""".formatted(e.get("fingerprint"),
                    e.get("source"), e.get("date"), e.get("amount"), e.get("description"),
                    saving || Boolean.TRUE.equals(e.get("transfer")), saving,
                    peerFingerprint == null ? "null" : "\"" + peerFingerprint + "\"",
                    replaces == null ? "" : ", \"replaces\": {\"itemId\": %s, \"date\": \"%s\"}"
                            .formatted(replaces.get("recurringId"), replaces.get("date"))));
        }
        List<String> sources = JsonPath.<List<Map<String, Object>>>read(preview, "$.sources").stream()
                .map(s -> "{\"key\": \"%s\", \"accountId\": %s}".formatted(s.get("key"), s.get("accountId"))).toList();
        return json(post("/api/imports"), "{\"profile\": \"N26\", \"sources\": [%s], \"rows\": [%s]}"
                .formatted(String.join(",", sources), String.join(",", rows)));
    }

    private static List<String> statuses(String preview) {
        return JsonPath.read(preview, "$.entries[*].status");
    }

    // --- tick off (P7) ---

    @Test
    void tickingOffBooksBothSidesAndUndoingRemovesThem() throws Exception {
        long item = id(item("TICK", giro, depot));
        double before = netWorth();

        pay(item, "");

        assertThat(on(giro)).containsEntry("amount", -250.0).containsEntry("transfer", true).containsEntry("saving", true)
                .containsEntry("savingAmount", 250.0);
        assertThat(on(depot)).containsEntry("amount", 250.0).containsEntry("transfer", true).containsEntry("saving", false)
                .containsEntry("transferPeerId", on(giro).get("id")).containsEntry("date", today.toString());
        assertThat(cash()).isEqualTo(250);
        assertThat(netWorth()).isEqualTo(before);
        assertThat(saved()).isEqualTo(250);
        String term = read(get("/api/terms").param("from", today.toString()).param("to", today.toString()));
        assertThat(JsonPath.<Object>read(term, "$[0].transactionId")).isEqualTo(on(giro).get("id"));

        read(delete("/api/terms/paid").param("itemId", "" + item).param("date", today.toString()));
        assertThat(bookings()).isEmpty();
        assertThat(cash()).isZero();
    }

    @Test
    void theTransferIsStoredLikeOneOfTheBookingDialog() throws Exception {
        long item = id(item("TICK", giro, depot));
        pay(item, "");
        Map<String, Object> out = on(giro);
        Map<String, Object> in = on(depot);
        read(delete("/api/terms/paid").param("itemId", "" + item).param("date", today.toString()));

        json(post("/api/transactions"), """
                {"amount": -250, "description": "Sparplan Welt", "date": "%s", "accountId": %d, "targetAccountId": %d,
                 "transfer": true, "saving": true, "withdrawal": false, "replaces": {"itemId": %d, "date": "%s"}}"""
                .formatted(today, giro, depot, item, today));

        for (Map<String, Object> booking : List.of(out, in)) {
            Map<String, Object> byHand = on(((Number) booking.get("accountId")).longValue());
            assertThat(byHand.keySet()).isEqualTo(booking.keySet());
            byHand.forEach((key, value) -> {
                if (!List.of("id", "transferPeerId", "counterpart").contains(key)) {
                    assertThat(booking).containsEntry(key, value);
                }
            });
        }
    }

    @Test
    void anotherAmountAndDateApplyToBothSides() throws Exception {
        pay(id(item("TICK", giro, depot)), ", \"amount\": 200, \"bookingDate\": \"%s\"".formatted(today.minusDays(2)));

        assertThat(on(giro)).containsEntry("amount", -200.0).containsEntry("date", today.minusDays(2).toString());
        assertThat(on(depot)).containsEntry("amount", 200.0).containsEntry("date", today.minusDays(2).toString());
    }

    @Test
    void theRunHasTheMoneyOfTheTransfer() throws Exception {
        String created = item("TICK", giro, depot);
        long etf = ((Number) JsonPath.read(json(post("/api/assets"), """
                {"name": "Welt-ETF", "assetClass": "ETF", "sri": 4, "depotAccountId": %d, "openingUnits": 1,
                 "openingPrice": 100}""".formatted(depot)), "$.position.id")).longValue();
        String plans = json(put("/api/savings-plans/{key}/split", JsonPath.<String>read(created, "$.itemKey")),
                "{\"validFrom\": \"%s\", \"shares\": [{\"assetId\": %d, \"amount\": 250}]}"
                        .formatted(today.toString().substring(0, 7), etf));
        assertThat(JsonPath.<Double>read(plans, "$[0].runs[0].shortfall")).isEqualTo(250);

        pay(id(created), "");

        assertThat(JsonPath.<Object>read(read(get("/api/savings-plans")), "$[0].runs[0].shortfall")).isNull();
    }

    @Test
    void withoutAnotherDepotOnlyTheOwnSideIsBooked() throws Exception {
        pay(id(item("TICK", giro, null)), "");
        assertThat(bookings()).hasSize(1);
        assertThat(on(giro)).containsEntry("transferPeerId", null);
    }

    @Test
    void anItemOnTheDepotItselfBooksOneSide() throws Exception {
        pay(id(item("TICK", depot, depot)), "");
        assertThat(bookings()).hasSize(1);
    }

    @Test
    void linkingABookingCreatesNoDepotSide() throws Exception {
        long item = id(item("TICK", giro, depot));
        json(post("/api/transactions"), """
                {"amount": -250, "description": "Sparplan", "date": "%s", "accountId": %d, "transfer": true,
                 "saving": true, "replaces": {"itemId": %d, "date": "%s"}}""".formatted(today, giro, item, today));
        assertThat(bookings()).hasSize(1);
    }

    // --- automatic entry (P6) ---

    @Test
    void theAutomaticEntryHasBothSidesAndDeletingEitherRemovesBothForGood() throws Exception {
        item("AUTO", giro, depot);
        assertThat(on(giro)).containsEntry("auto", true);
        assertThat(on(depot)).containsEntry("auto", true).containsEntry("amount", 250.0);

        read(delete("/api/transactions/{id}", on(depot).get("id")));

        assertThat(bookings()).isEmpty();
        assertThat(JsonPath.<String>read(read(get("/api/terms").param("from", today.toString())
                .param("to", today.toString())), "$[0].status")).isEqualTo("SKIPPED");
    }

    // --- import (P6, R27, R30) ---

    @Test
    void theOutgoingRowReplacesTheAutomaticEntryAndKeepsOneDepotSide() throws Exception {
        item("AUTO", giro, depot);
        Object depotSide = on(depot).get("id");

        // The bank booked one day earlier and another amount
        String result = commit(preview(row(today.minusDays(1), "Hauptkonto", "-240.00")), "NEW");

        assertThat(JsonPath.<Integer>read(result, "$.replacedAuto")).isEqualTo(1);
        assertThat(JsonPath.<List<Object>>read(result, "$.missingAuto")).isEmpty();
        assertThat(on(giro)).containsEntry("amount", -240.0).containsEntry("auto", false)
                .containsEntry("transferPeerId", depotSide);
        assertThat(on(depot)).containsEntry("id", depotSide).containsEntry("amount", 240.0)
                .containsEntry("date", today.minusDays(1).toString());
        assertThat(cash()).isEqualTo(240);
        assertThat(saved()).isEqualTo(today.getDayOfMonth() == 1 ? 0 : 240);

        // Undoing the import removes both; the term is entered again, once
        read(delete("/api/imports/{id}", JsonPath.<Integer>read(result, "$.batch.id")));
        assertThat(on(giro)).containsEntry("amount", -250.0).containsEntry("auto", true);
        assertThat(on(depot)).containsEntry("amount", 250.0);
    }

    @Test
    void theIncomingRowOfTheDepotIsAPossibleDuplicateOfTheDepotSide() throws Exception {
        item("AUTO", giro, depot);
        // Opening a page makes the due entries
        bookings();

        String preview = preview(row(today.minusDays(3), "Depot", "250.00"));

        assertThat(statuses(preview)).containsExactly("POSSIBLE_DUPLICATE");
        assertThat(JsonPath.<Object>read(preview, "$.entries[0].duplicateOf.id")).isEqualTo(on(depot).get("id"));
        assertThat(statuses(preview(row(today.minusDays(4), "Depot", "250.00")))).containsExactly("NEW");
    }

    @Test
    void theIncomingRowIsAPossibleDuplicateAfterTheOutgoingOneWasImported() throws Exception {
        item("AUTO", giro, depot);
        bookings();
        commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");

        assertThat(statuses(preview(row(today, "Depot", "250.00")))).containsExactly("POSSIBLE_DUPLICATE");
    }

    @Test
    void bothRowsInOneFileLeaveOneBookingPerAccount() throws Exception {
        item("AUTO", giro, depot);
        bookings();
        String preview = preview(row(today, "Hauptkonto", "-250.00") + row(today, "Depot", "250.00"));
        assertThat(statuses(preview)).containsExactly("NEW", "POSSIBLE_DUPLICATE");

        commit(preview, "NEW");

        assertThat(bookings()).hasSize(2);
        assertThat(cash()).isEqualTo(250);
    }

    @Test
    void bothRowsTakenOverReplaceBothSides() throws Exception {
        item("AUTO", giro, depot);
        bookings();

        commit(preview(row(today, "Hauptkonto", "-250.00") + row(today, "Depot", "250.00")), "NEW", "POSSIBLE_DUPLICATE");

        assertThat(on(giro)).containsEntry("auto", false);
        assertThat(on(depot)).containsEntry("auto", false);
        assertThat(cash()).isEqualTo(250);
        assertThat(saved()).isEqualTo(250);
    }

    @Test
    void bothRowsOfATickedTransferArePossibleDuplicates() throws Exception {
        pay(id(item("TICK", giro, depot)), "");

        assertThat(statuses(preview(row(today, "Hauptkonto", "-250.00") + row(today, "Depot", "250.00"))))
                .containsExactly("POSSIBLE_DUPLICATE", "POSSIBLE_DUPLICATE");
    }

    @Test
    void theOutgoingRowForAnOpenTermCreatesNoDepotSide() throws Exception {
        item("TICK", giro, depot);
        commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        assertThat(bookings()).hasSize(1);
        assertThat(on(giro)).containsEntry("saving", true);
    }
}
