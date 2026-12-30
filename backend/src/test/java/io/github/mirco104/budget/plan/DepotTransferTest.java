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
import io.github.mirco104.budget.wealth.AssetRepository;
import io.github.mirco104.budget.wealth.SavingsPlanSplit;
import io.github.mirco104.budget.wealth.SavingsPlanSplitRepository;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    private static final String DEPOT_IBAN = "DE89370400440532013000";
    private static final String OTHER_IBAN = "DE02120300000000202051";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private SavingsPlanSplitRepository splitRepository;

    @Autowired
    private AssetRepository assetRepository;

    private User user;
    private MockMvc mockMvc;
    private LocalDate today;
    private long giro;
    private long depot;

    @BeforeEach
    void setUp() throws Exception {
        user = TestUsers.create(userService, "person-t@example.test");
        // Runs of a savings plan are confirmed only with TRADES (R79)
        user.changeWealthLevel(io.github.mirco104.budget.user.WealthLevel.TRADES);
        mockMvc = TestUsers.mockMvcFor(context, user);
        today = LocalDate.now(clock);
        giro = id(json(post("/api/bank-accounts"), "{\"name\": \"N26 Hauptkonto\"}"));
        startsAtZero(giro);
        depot = id(json(post("/api/bank-accounts"), "{\"name\": \"N26 Depot\", \"role\": \"DEPOT\", \"iban\": \"%s\"}".formatted(DEPOT_IBAN)));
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

    // R110: only an account with a balance counts in the net worth
    private void startsAtZero(long account) throws Exception {
        json(post("/api/bank-accounts/{id}/balances", account), "{\"date\": \"%s\", \"amount\": 0}".formatted(today.minusDays(60)));
    }

    private static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private String item(String mode, long account, Long depotAccount) throws Exception {
        return json(post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %s,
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

    private static String row(LocalDate date, String account, String amount, String iban, String text) {
        return "%s,%s,\"Broker\",%s,\"Transfer\",\"%s\",%s,%s\n".formatted(date, date, iban, text, account, amount);
    }

    private long item(String name, String mode, Long depotAccount, String amount) throws Exception {
        return id(json(post("/api/planned-items"), """
                {"name": "%s", "amount": %s, "saving": true, "accountId": %d, "targetAccountId": %s,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "%s"}"""
                .formatted(name, amount, giro, depotAccount, today, today.toString().substring(0, 7), mode)));
    }

    /** The preview calculated for the chosen accounts, as after the step Konto. */
    private org.springframework.test.web.servlet.ResultActions previewFor(String rows, String accounts) throws Exception {
        return mockMvc.perform(multipart("/api/imports/preview")
                .file(new MockMultipartFile("file", "export.csv", "text/csv", (HEADER + rows).getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("accounts", "", "application/json", accounts.getBytes(StandardCharsets.UTF_8))));
    }

    private void split(String key, long assetId, int amount) {
        splitRepository.save(new SavingsPlanSplit(user, UUID.fromString(key), today.withDayOfMonth(1),
                assetRepository.findById(assetId).orElseThrow(), java.math.BigDecimal.valueOf(amount)));
        entityManager.flush();
        entityManager.clear();
    }

    /** A savings plan with a split of 100 today; returns id and item key. */
    private String[] plan(String mode, Long depotAccount) throws Exception {
        String created = item(mode, giro, depotAccount);
        String key = JsonPath.read(created, "$.itemKey");
        // Before the term: a holding on or after it would already have its purchase (R79)
        asset = ((Number) JsonPath.read(json(post("/api/assets"), """
                {"name": "Welt-ETF", "assetClass": "ETF", "sri": 4, "depotAccountId": %d, "openingUnits": 1,
                 "openingPrice": 100, "openingDate": "%s"}""".formatted(depot, today.minusDays(1))), "$.position.id")).longValue();
        split(key, asset, 100);
        return new String[] {String.valueOf(id(created)), key};
    }

    private long asset;

    private MockHttpServletRequestBuilder run(String key, String state) {
        return post("/api/savings-plans/{key}/runs", key).contentType(MediaType.APPLICATION_JSON).content("""
                {"date": "%s", "state": "%s", "buys": [{"assetId": %d, "units": 1}]}"""
                .formatted(today, state, asset));
    }

    private String runState() throws Exception {
        return JsonPath.read(read(get("/api/savings-plans")), "$[0].runs[0].state");
    }

    /** status, open and run of the term of today. */
    private String term() throws Exception {
        Map<String, Object> t = JsonPath.read(read(get("/api/terms").param("from", today.toString()).param("to", today.toString())), "$[0]");
        return t.get("status") + " " + t.get("open") + " " + t.get("run");
    }

    private Object termField(String field) throws Exception {
        return JsonPath.read(read(get("/api/terms").param("from", today.toString()).param("to", today.toString())), "$[0]." + field);
    }

    private MockHttpServletRequestBuilder skip(String item) {
        return post("/api/terms/skip").contentType(MediaType.APPLICATION_JSON)
                .content("{\"itemId\": %s, \"date\": \"%s\"}".formatted(item, today));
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
                 "openingPrice": 100, "openingDate": "%s"}""".formatted(depot, today.minusDays(1))), "$.position.id")).longValue();
        split(JsonPath.read(created, "$.itemKey"), etf, 250);
        String before = read(get("/api/savings-plans"));
        assertThat(JsonPath.<Double>read(before, "$[0].runs[0].shortfall")).isEqualTo(250);
        assertThat(JsonPath.<Object>read(before, "$[0].runs[0].transferred")).isNull();

        pay(id(created), "");

        String after = read(get("/api/savings-plans"));
        assertThat(JsonPath.<Object>read(after, "$[0].runs[0].shortfall")).isNull();
        assertThat(JsonPath.<Double>read(after, "$[0].runs[0].transferred")).isEqualTo(250);
        assertThat(JsonPath.<Boolean>read(after, "$[0].runs[0].inDepot")).isTrue();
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

    @ParameterizedTest
    @ValueSource(strings = {"/api/accounts", "/api/accounts/variable?month=M", "/api/evaluation", "/api/evaluation/spending",
            "/api/evaluation/bookings?category=none", "/api/wealth", "/api/wealth/allocation", "/api/wealth/history",
            "/api/savings-plans", "/api/savings-plans/flow", "/api/depots/state", "/api/reserves", "/api/accounts/forecast", "/api/pots/choices?date=T",
            "/api/history", "/api/saving-goals", "/api/plan?month=M", "/api/notifications", "/api/transactions/range",
            "/api/account/export"})
    void everyPageWithBalancesEntersTheDueTermsFirst(String url) throws Exception {
        item("AUTO", giro, depot);
        read(get(url.replace("=M", "=" + today.toString().substring(0, 7)).replace("=T", "=" + today)));
        assertThat(entityManager.createQuery("select count(t) from Transaction t where t.owner = :user", Long.class)
                .setParameter("user", user).getSingleResult()).isEqualTo(2);
    }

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
    void theOutgoingRowForAnOpenTermBooksTheDepotSide() throws Exception {
        item("TICK", giro, depot);
        String result = commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        assertThat(on(giro)).containsEntry("saving", true).containsEntry("transferPeerId", on(depot).get("id"));
        assertThat(on(depot)).containsEntry("amount", 250.0).containsEntry("transfer", true);
        assertThat(cash()).isEqualTo(250);
        assertThat(saved()).isEqualTo(250);
        // R111: the statement of the depot knows the side
        assertThat(statuses(preview(row(today, "Depot", "250.00")))).containsExactly("POSSIBLE_DUPLICATE");

        read(delete("/api/imports/{id}", JsonPath.<Integer>read(result, "$.batch.id")));
        assertThat(bookings()).isEmpty();
    }

    /** R111: the side came with the file or an import before it; it is not booked twice. */
    @Test
    void theOutgoingRowForAnOpenTermKeepsAnImportedDepotSide() throws Exception {
        item("TICK", giro, depot);
        commit(preview(row(today, "Depot", "250.00")), "NEW");
        Object depotSide = on(depot).get("id");
        commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        // The page can turn the pair off; the money still arrived only once
        assertThat(on(depot)).containsEntry("id", depotSide);
        assertThat(cash()).isEqualTo(250);
    }

    @Test
    void bothRowsForAnOpenTermAreItsTwoSides() throws Exception {
        item("TICK", giro, depot);
        commit(preview(row(today, "Hauptkonto", "-250.00") + row(today, "Depot", "250.00")), "NEW");
        assertThat(on(giro)).containsEntry("amount", -250.0);
        assertThat(on(depot)).containsEntry("amount", 250.0);
        assertThat(saved()).isEqualTo(250);
    }

    /** R104: ticked off today for a later day; the bank books on that day. */
    @Test
    void theRowsOnTheDayOfATermTickedOffEarlierArePossibleDuplicates() throws Exception {
        LocalDate due = today.plusDays(8);
        long item = id(json(post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, depot, due, due.toString().substring(0, 7))));
        json(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"%s\"}".formatted(item, due));
        assertThat(on(giro)).containsEntry("date", today.toString());

        String preview = preview(row(due, "Hauptkonto", "-250.00") + row(due, "Depot", "250.00"));
        assertThat(statuses(preview)).containsExactly("POSSIBLE_DUPLICATE", "POSSIBLE_DUPLICATE");
        assertThat(JsonPath.<Object>read(preview, "$.entries[0].duplicateOf.id")).isEqualTo(on(giro).get("id"));
        assertThat(JsonPath.<Object>read(preview, "$.entries[1].duplicateOf.id")).isEqualTo(on(depot).get("id"));
    }

    // --- review of 27.12.2026: rows of saving terms ---

    @Test
    void aTransferToTheIbanOfTheDepotReplacesTheAutomaticEntry() throws Exception {
        item("AUTO", giro, depot);
        bookings();

        Map<String, Object> entry = JsonPath.read(
                preview(row(today.plusDays(1), "Hauptkonto", "-250.00", DEPOT_IBAN, "Rate")), "$.entries[0]");

        assertThat(entry).containsEntry("status", "NEW").containsEntry("transfer", true).containsEntry("saving", true);
        assertThat(entry.get("replaces")).isNotNull();
    }

    @Test
    void aTransferToAnotherOwnAccountNeverFulfilsTheItemOfTheDepot() throws Exception {
        json(post("/api/bank-accounts"), "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\", \"iban\": \"%s\"}".formatted(OTHER_IBAN));
        item("AUTO", giro, depot);
        bookings();

        List<Map<String, Object>> entries = JsonPath.read(preview(row(today, "Hauptkonto", "-250.00", OTHER_IBAN, "Sparplan Tagesgeld")
                + row(today.plusDays(1), "Hauptkonto", "-250.00", DEPOT_IBAN, "Sparplan Welt")), "$.entries");

        assertThat(entries.get(0)).containsEntry("status", "NEW").containsEntry("transfer", true).containsEntry("replaces", null);
        assertThat(entries.get(1).get("replaces")).isNotNull();
    }

    @Test
    void aTransferToAnEverydayAccountFulfilsASavingItemWithoutDepotByName() throws Exception {
        json(post("/api/bank-accounts"), "{\"name\": \"Urlaub\", \"iban\": \"%s\"}".formatted(OTHER_IBAN));
        item("Urlaub", "AUTO", null, "250");
        bookings();

        Map<String, Object> entry = JsonPath.read(
                preview(row(today, "Hauptkonto", "-250.00", OTHER_IBAN, "Urlaub")), "$.entries[0]");

        assertThat(entry).containsEntry("transfer", true).containsEntry("saving", true).containsEntry("status", "NEW");
        assertThat(entry.get("replaces")).isNotNull();
    }

    @Test
    void thePreviewForTheChosenAccountsKnowsBothSides() throws Exception {
        pay(id(item("TICK", giro, depot)), "");
        String rows = row(today, "Neukonto", "-250.00", DEPOT_IBAN, "Rate") + row(today, "Neudepot", "250.00", "", "Rate");
        assertThat(statuses(preview(rows))).contains("NEW");

        String chosen = previewFor(rows, "{\"N26:Neukonto\": %d, \"N26:Neudepot\": %d}".formatted(giro, depot))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(statuses(chosen)).containsExactly("POSSIBLE_DUPLICATE", "POSSIBLE_DUPLICATE");
        assertThat(JsonPath.<Integer>read(chosen, "$.sources[0].accountId")).isEqualTo((int) giro);
        // A new account for a source that is known otherwise
        String fresh = previewFor(row(today, "Hauptkonto", "-250.00"), "{\"N26:Hauptkonto\": null}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<Object>read(fresh, "$.sources[0].accountId")).isNull();
        // An account that is not the user's own
        previewFor(rows, "{\"N26:Neukonto\": 999999}").andExpect(status().isBadRequest());
    }

    @Test
    void theRowWithTheIbanOfTheOtherSideIsTheDuplicateNotAnUnrelatedOne() throws Exception {
        pay(id(item("TICK", giro, depot)), "");

        assertThat(statuses(preview(row(today, "Hauptkonto", "-250.00", "", "Rechnung 77")
                + row(today.plusDays(1), "Hauptkonto", "-250.00", DEPOT_IBAN, "Rate"))))
                .containsExactly("NEW", "POSSIBLE_DUPLICATE");
        // Another counterparty is clearly something else
        assertThat(statuses(preview(row(today, "Hauptkonto", "-250.00", OTHER_IBAN, "Rechnung 77"))))
                .containsExactly("NEW");
    }

    @Test
    void eachRowIsPairedWithTheAutomaticEntryItReplaces() throws Exception {
        item("Welt", "AUTO", depot, "50");
        item("Anleihen", "AUTO", depot, "50");
        bookings();
        String first = row(today, "Hauptkonto", "-50.00", DEPOT_IBAN, "Welt Rate");
        String second = row(today, "Hauptkonto", "-50.00", DEPOT_IBAN, "Anleihen Rate");

        for (String rows : List.of(first + second, second + first)) {
            String preview = preview(rows);
            assertThat(statuses(preview)).containsExactly("NEW", "NEW");
            assertThat(JsonPath.<List<Object>>read(preview, "$.entries[*].replaces.autoEntryId")).doesNotContainNull().hasSize(2);
        }
    }

    // --- review of 27.12.2026: skipping (P7, F5) ---

    @Test
    void aSkippedTermIsNotAskedForAndEitherPlaceUndoesIt() throws Exception {
        String[] plan = plan("TICK", depot);
        read(skip(plan[0]));
        assertThat(term()).isEqualTo("SKIPPED false SKIPPED");
        assertThat(runState()).isEqualTo("SKIPPED");
        mockMvc.perform(run(plan[1], "DONE")).andExpect(status().isConflict());

        read(delete("/api/savings-plans/{key}/runs/{date}", plan[1], today));
        assertThat(term()).isIn("EXPECTED true OPEN", "MISSED true OPEN");
        assertThat(runState()).isEqualTo("OPEN");

        read(run(plan[1], "SKIPPED"));
        assertThat(term()).isEqualTo("SKIPPED false SKIPPED");
        read(delete("/api/terms/skip").param("itemId", plan[0]).param("date", today.toString()));
        assertThat(term()).isIn("EXPECTED true OPEN", "MISSED true OPEN");
        assertThat(runState()).isEqualTo("OPEN");
    }

    @Test
    void aTransferDeletedAfterThePurchaseIsMissingAndCanBeBookedAgain() throws Exception {
        String[] plan = plan("AUTO", depot);
        bookings();
        read(run(plan[1], "DONE"));
        assertThat(term()).isEqualTo("FULFILLED false DONE");
        read(delete("/api/transactions/{id}",
                bookings().stream().filter(b -> b.get("amount").equals(-250.0)).findFirst().orElseThrow().get("id")));

        assertThat(term()).isEqualTo("FULFILLED true DONE");
        assertThat(cash()).isEqualTo(-100);
        // Not possible any more: the purchase is there
        mockMvc.perform(skip(plan[0])).andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/savings-plans/{key}/runs/{date}", plan[1], today)).andExpect(status().isConflict());

        pay(Long.parseLong(plan[0]), "");
        assertThat(term()).isEqualTo("FULFILLED false DONE");
        assertThat(cash()).isEqualTo(150);
    }

    @Test
    void aMonthSkippedAfterTheTransferIsTransferredNotGone() throws Exception {
        String[] plan = plan("TICK", depot);
        pay(Long.parseLong(plan[0]), ", \"amount\": 200");
        assertThat(term()).isEqualTo("TRANSFERRED false OPEN");
        assertThat(termField("inDepot")).isEqualTo(true);
        assertThat(termField("bookedAmount")).isEqualTo(-200.0);

        read(run(plan[1], "SKIPPED"));

        assertThat(term()).isEqualTo("TRANSFERRED false SKIPPED");
    }

    @Test
    void withoutADepotTheMoneyIsNotSaidToBeThere() throws Exception {
        pay(Long.parseLong(plan("TICK", null)[0]), "");
        assertThat(term()).isEqualTo("TRANSFERRED false OPEN");
        assertThat(termField("inDepot")).isEqualTo(false);
    }

    @Test
    void anArchivedDepotIsNotBookedInto() throws Exception {
        long other = id(json(post("/api/bank-accounts"), "{\"name\": \"Depot B\", \"role\": \"DEPOT\"}"));
        String[] plan = plan("TICK", other);
        json(put("/api/bank-accounts/{id}", other), "{\"name\": \"Depot B\", \"role\": \"DEPOT\", \"defaultAccount\": false, \"archived\": true}");

        pay(Long.parseLong(plan[0]), "");
        assertThat(on(giro)).containsEntry("transferPeerId", null);
        assertThat(termField("targetAccountId")).isNull();
        assertThat(termField("inDepot")).isEqualTo(false);

        // R79: the depot of the term counts, so there is no purchase in another one
        mockMvc.perform(run(plan[1], "DONE")).andExpect(status().isConflict());
        entityManager.clear();
        assertThat(bookings()).noneMatch(b -> ((Number) b.get("accountId")).longValue() == other);
        assertThat(cash()).isZero();
    }

    @Test
    void withHoldingsOrTotalsTheTransferFulfilsTheTermOfASplitPlan() throws Exception {
        // R79: nothing is confirmed there; the level only decides, the split stays
        String[] plan = plan("TICK", depot);
        pay(Long.parseLong(plan[0]), "");
        assertThat(term()).isEqualTo("TRANSFERRED false OPEN");
        for (String level : List.of("HOLDINGS", "TOTAL")) {
            json(put("/api/account/wealth-level"), "{\"level\": \"%s\"}".formatted(level));
            assertThat(term()).isEqualTo("FULFILLED false null");
        }
        json(put("/api/account/wealth-level"), "{\"level\": \"TRADES\"}");
        assertThat(term()).isEqualTo("TRANSFERRED false OPEN");
    }

    /** R71: the precision never books or reopens anything, also not for a run that was answered before. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"AUTO, SKIPPED", "TICK, SKIPPED", "AUTO, DONE", "TICK, DONE"})
    void anAnsweredRunStaysAnsweredAtEveryPrecision(String mode, String state) throws Exception {
        String[] plan = plan(mode, depot);
        read(run(plan[1], state));
        String term = term();
        List<Map<String, Object>> bookings = bookings();
        String accounts = read(get("/api/accounts"));

        for (String level : List.of("HOLDINGS", "TOTAL", "HOLDINGS", "TRADES", "TOTAL", "TRADES")) {
            json(put("/api/account/wealth-level"), "{\"level\": \"%s\"}".formatted(level));
            assertThat(term()).as(level).isEqualTo(term);
            assertThat(bookings()).as(level).isEqualTo(bookings);
            assertThat(read(get("/api/accounts"))).as(level).isEqualTo(accounts);
        }
    }

    // --- decision 144: a savings account as target ---

    private long savings() throws Exception {
        long savings = id(json(post("/api/bank-accounts"),
                "{\"name\": \"N26 Tagesgeld\", \"role\": \"SAVINGS\", \"iban\": \"%s\"}".formatted(OTHER_IBAN)));
        startsAtZero(savings);
        return savings;
    }

    private double balance(long account) throws Exception {
        return ((Number) JsonPath.<List<Object>>read(read(get("/api/accounts")),
                "$..accounts[?(@.id == " + account + ")].balance").getFirst()).doubleValue();
    }

    @Test
    void tickingOffASparrateToASavingsAccountBooksBothSidesAndUndoingRemovesThem() throws Exception {
        long savings = savings();
        long item = id(item("TICK", giro, savings));
        double before = netWorth();

        pay(item, "");

        assertThat(on(giro)).containsEntry("amount", -250.0).containsEntry("savingAmount", 250.0);
        assertThat(on(savings)).containsEntry("amount", 250.0).containsEntry("transfer", true)
                .containsEntry("transferPeerId", on(giro).get("id"));
        assertThat(balance(giro)).isEqualTo(-250);
        assertThat(balance(savings)).isEqualTo(250);
        assertThat(netWorth()).isEqualTo(before);
        assertThat(saved()).isEqualTo(250);
        assertThat(term()).isEqualTo("FULFILLED false null");
        assertThat(termField("targetAccountId")).isEqualTo((int) savings);
        assertThat(termField("inDepot")).isEqualTo(false);

        read(delete("/api/terms/paid").param("itemId", "" + item).param("date", today.toString()));
        assertThat(bookings()).isEmpty();
        assertThat(balance(savings)).isZero();
    }

    @Test
    void theOutgoingRowReplacesTheAutomaticEntryAndKeepsTheSideOfTheSavingsAccount() throws Exception {
        long savings = savings();
        item("AUTO", giro, savings);
        Object savingsSide = on(savings).get("id");
        double before = netWorth();

        String preview = preview(row(today.minusDays(1), "Hauptkonto", "-240.00", OTHER_IBAN, "Sparplan Welt"));
        String result = commit(preview, "NEW");

        assertThat(JsonPath.<Integer>read(result, "$.replacedAuto")).isEqualTo(1);
        assertThat(on(giro)).containsEntry("amount", -240.0).containsEntry("auto", false).containsEntry("transferPeerId", savingsSide);
        assertThat(on(savings)).containsEntry("id", savingsSide).containsEntry("amount", 240.0);
        assertThat(netWorth()).isEqualTo(before);
        // The statement of the savings account brings the same money again
        assertThat(statuses(preview(row(today.minusDays(1), "Tagesgeld", "240.00")))).containsExactly("POSSIBLE_DUPLICATE");

        read(delete("/api/imports/{id}", JsonPath.<Integer>read(result, "$.batch.id")));
        assertThat(on(giro)).containsEntry("amount", -250.0).containsEntry("auto", true);
        assertThat(on(savings)).containsEntry("amount", 250.0);
    }

    @Test
    void bothRowsInOneFileReplaceBothSidesOfTheSavingsAccount() throws Exception {
        long savings = savings();
        item("AUTO", giro, savings);
        bookings();

        commit(preview(row(today, "Hauptkonto", "-250.00") + row(today, "Tagesgeld", "250.00")), "NEW", "POSSIBLE_DUPLICATE");

        assertThat(on(giro)).containsEntry("auto", false);
        assertThat(on(savings)).containsEntry("auto", false);
        assertThat(balance(savings)).isEqualTo(250);
        assertThat(saved()).isEqualTo(250);
    }

    @Test
    void aTransferToTheDepotDoesNotFulfilTheItemOfTheSavingsAccount() throws Exception {
        item("AUTO", giro, savings());
        bookings();

        List<Map<String, Object>> entries = JsonPath.read(preview(row(today, "Hauptkonto", "-250.00", DEPOT_IBAN, "Sparplan Welt")
                + row(today.plusDays(1), "Hauptkonto", "-250.00", OTHER_IBAN, "Rate")), "$.entries");

        assertThat(entries.get(0)).containsEntry("replaces", null);
        assertThat(entries.get(1).get("replaces")).isNotNull();
    }

    @Test
    void theItemOfAnImportedSavingSeriesGoesToTheAccountOfItsRows() throws Exception {
        long savings = savings();
        String rows = row(today.minusMonths(3), "Hauptkonto", "-80.00", OTHER_IBAN, "Notgroschen")
                + row(today.minusMonths(2), "Hauptkonto", "-80.00", OTHER_IBAN, "Notgroschen")
                + row(today.minusMonths(1), "Hauptkonto", "-80.00", OTHER_IBAN, "Notgroschen");
        String preview = preview(rows);
        assertThat(JsonPath.<Object>read(preview, "$.series[0].saving")).isEqualTo(true);
        assertThat(JsonPath.<Object>read(preview, "$.series[0].targetAccountId")).isEqualTo((int) savings);

        String series = """
                {"profile": "N26", "sources": [{"key": "%s", "accountId": %d}], "rows": [], "series": [{"startDate": "%s",
                 "amount": -80, "description": "Notgroschen", "source": "%s", "saving": true, "targetAccountId": %s}]}""";
        String source = JsonPath.read(preview, "$.series[0].source");
        long foreign = foreignSavings();
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON)
                .content(series.formatted(source, giro, today, source, foreign))).andExpect(status().isBadRequest());
        entityManager.clear();
        json(post("/api/imports"), series.formatted(source, giro, today, source, savings));

        String plan = read(get("/api/plan").param("month", today.toString().substring(0, 7)));
        assertThat(JsonPath.<List<Object>>read(plan, "$.items[?(@.name == 'Notgroschen')].targetAccountId"))
                .containsExactly((int) savings);
    }

    private long foreignSavings() throws Exception {
        User other = TestUsers.create(userService, "person-u@example.test");
        MockMvc theirs = TestUsers.mockMvcFor(context, other);
        String created = theirs.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Tagesgeld B\", \"role\": \"SAVINGS\"}")).andReturn().getResponse().getContentAsString();
        return id(created);
    }

    @Test
    void theTargetIsAnOwnSavingsOrDepotAccount() throws Exception {
        long everyday = id(json(post("/api/bank-accounts"), "{\"name\": \"Zweitkonto\"}"));
        for (long target : List.of(foreignSavings(), 999999L, everyday)) {
            mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                            {"name": "Notgroschen", "amount": 50, "saving": true, "targetAccountId": %d, "validFrom": "%s"}"""
                            .formatted(target, today.toString().substring(0, 7))))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("targetAccountId"));
        }
    }

    @Test
    void theBookingOfASparrateWithSavingGoalFillsThePotOnceAndMovesTheMoney() throws Exception {
        long savings = savings();
        long goal = id(json(post("/api/saving-goals"),
                "{\"name\": \"Urlaub\", \"targetAmount\": 1000, \"accountId\": %d}".formatted(savings)));
        read(get("/api/accounts"));
        long item = id(json(post("/api/planned-items"), """
                {"name": "Urlaub", "amount": 90, "saving": true, "accountId": %d, "targetAccountId": %d, "savingGoalId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, savings, goal, today, today.toString().substring(0, 7))));
        double before = netWorth();

        pay(item, "");
        bookings();

        assertThat(JsonPath.<List<Double>>read(read(get("/api/saving-goals")), "$[*].reserved")).containsExactly(90.0);
        assertThat(balance(savings)).isEqualTo(90);
        assertThat(balance(giro)).isEqualTo(-90);
        assertThat(netWorth()).isEqualTo(before);
        assertThat(saved()).isEqualTo(90);
    }

    @Test
    void aNewTargetFromALaterMonthLeavesTheTermsBeforeAlone() throws Exception {
        long savings = savings();
        long second = id(json(post("/api/bank-accounts"), "{\"name\": \"Festgeld\", \"role\": \"SAVINGS\"}"));
        long item = id(item("TICK", giro, savings));
        LocalDate next = today.plusMonths(1);
        json(put("/api/planned-items/{id}", item), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, second, today, next.toString().substring(0, 7)));

        pay(item, "");
        assertThat(on(savings)).containsEntry("amount", 250.0);
        List<Integer> targets = JsonPath.read(read(get("/api/terms").param("from", today.toString())
                .param("to", next.plusDays(5).toString())), "$[*].targetAccountId");
        assertThat(targets).containsExactly((int) savings, (int) second);
    }

    @Test
    void theSplitOfAPlanThatGoesToASavingsAccountAsksForNoPurchase() throws Exception {
        // The planning page changes the target only; what is left of the split buys nothing there
        String[] plan = plan("TICK", savings());
        assertThat(term()).isIn("EXPECTED true null", "MISSED true null");
        pay(Long.parseLong(plan[0]), "");
        assertThat(term()).isEqualTo("FULFILLED false null");
        assertThat(read(get("/api/savings-plans"))).isEqualTo("[]");
        mockMvc.perform(run(plan[1], "DONE")).andExpect(status().isBadRequest());
    }

    @Test
    void aSplitAtRestStaysAtRestWhenTheTargetBecomesAnEverydayAccount() throws Exception {
        long savings = savings();
        String[] plan = plan("TICK", savings);
        pay(Long.parseLong(plan[0]), "");
        json(put("/api/bank-accounts/{id}", savings),
                "{\"name\": \"N26 Tagesgeld\", \"role\": \"EVERYDAY\", \"defaultAccount\": false, \"archived\": false}");
        assertThat(term()).isEqualTo("FULFILLED false null");
        assertThat(read(get("/api/savings-plans"))).isEqualTo("[]");
    }

    @Test
    void anArchivedSavingsAccountTakesNoBooking() throws Exception {
        long savings = savings();
        long item = id(item("TICK", giro, savings));
        json(put("/api/bank-accounts/{id}", savings),
                "{\"name\": \"N26 Tagesgeld\", \"role\": \"SAVINGS\", \"defaultAccount\": false, \"archived\": true}");
        pay(item, "");
        assertThat(bookings()).hasSize(1);
    }

    @Test
    void aTargetThatBecameAnEverydayAccountCountsAsNone() throws Exception {
        long savings = savings();
        long item = id(item("TICK", giro, savings));
        json(put("/api/bank-accounts/{id}", savings),
                "{\"name\": \"N26 Tagesgeld\", \"role\": \"EVERYDAY\", \"defaultAccount\": false, \"archived\": false}");

        String shown = read(get("/api/plan").param("month", today.toString().substring(0, 7)));
        assertThat(JsonPath.<Object>read(shown, "$.items[0].targetAccountId")).isNull();
        assertThat(JsonPath.<Object>read(shown, "$.items[0].targetAccountName")).isNull();
        assertThat(termField("targetAccountId")).isNull();
        pay(item, "");
        assertThat(bookings()).hasSize(1);
        assertThat(on(giro)).containsEntry("transferPeerId", null);

        // Changing it on the page Sparen works as well: it no longer sends the account
        String key = JsonPath.read(shown, "$.items[0].itemKey");
        read(delete("/api/savings-plans/{key}", key));
    }

    @Test
    void mergingMovesTheTargetAndASparrateOntoItselfHasNone() throws Exception {
        long savings = savings();
        long second = id(json(post("/api/bank-accounts"), "{\"name\": \"Festgeld\", \"role\": \"SAVINGS\"}"));
        item("TICK", giro, savings);

        json(post("/api/bank-accounts/{id}/merge", savings), "{\"targetId\": %d}".formatted(second));
        assertThat(termField("targetAccountId")).isEqualTo((int) second);

        json(post("/api/bank-accounts/{id}/merge", giro), "{\"targetId\": %d}".formatted(second));
        assertThat(termField("accountId")).isEqualTo((int) second);
        String plan = read(get("/api/plan").param("month", today.toString().substring(0, 7)));
        assertThat(JsonPath.<Object>read(plan, "$.items[0].targetAccountId")).isNull();
    }

    @Test
    void deletingTheUnusedTargetLeavesTheSparrateWithoutOne() throws Exception {
        long savings = id(json(post("/api/bank-accounts"), "{\"name\": \"N26 Tagesgeld\", \"role\": \"SAVINGS\"}"));
        item("TICK", giro, savings);
        read(delete("/api/bank-accounts/{id}", savings));
        assertThat(termField("targetAccountId")).isNull();
    }

    // --- R109: the import and the order of entering ---

    private void enterBalance(long account, LocalDate date, int amount) throws Exception {
        json(post("/api/bank-accounts/{id}/balances", account), "{\"date\": \"%s\", \"amount\": %d}".formatted(date, amount));
    }

    /** The bank line of a booking entered after the balance keeps its place, on both sides. */
    @Test
    void theLineThatReplacesAnEntryKeepsItsPlaceAfterTheBalance() throws Exception {
        long savings = savings();
        enterBalance(giro, today, 1000);
        enterBalance(savings, today, 500);
        item("AUTO", giro, savings);
        assertThat(balance(giro)).isEqualTo(750);
        assertThat(balance(savings)).isEqualTo(750);

        commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        assertThat(on(giro)).containsEntry("auto", false);
        assertThat(balance(giro)).isEqualTo(750);
        assertThat(balance(savings)).isEqualTo(750);
    }

    @Test
    void bothLinesThatReplaceBothSidesKeepTheirPlaces() throws Exception {
        long savings = savings();
        enterBalance(giro, today, 1000);
        enterBalance(savings, today, 500);
        item("AUTO", giro, savings);
        bookings();
        commit(preview(row(today, "Hauptkonto", "-250.00") + row(today, "Tagesgeld", "250.00")), "NEW", "POSSIBLE_DUPLICATE");
        assertThat(balance(giro)).isEqualTo(750);
        assertThat(balance(savings)).isEqualTo(750);
    }

    @Test
    void theLineThatReplacesAnEntryFromBeforeTheBalanceStaysInIt() throws Exception {
        long savings = savings();
        item("AUTO", giro, savings);
        bookings();
        enterBalance(giro, today, 1000);
        enterBalance(savings, today, 500);
        commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        assertThat(balance(giro)).isEqualTo(1000);
        assertThat(balance(savings)).isEqualTo(500);
    }

    /** R111, #304: the side the app books counts like the line of the bank, so both accounts keep their sum. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void theSideOfTheTargetAccountKeepsTheSumOfBothAccounts(int giroDaysAgo) throws Exception {
        long savings = savings();
        item("TICK", giro, savings);
        enterBalance(giro, today.minusDays(giroDaysAgo), 1000);
        enterBalance(savings, today, 500);

        commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");

        assertThat(bookings()).hasSize(2);
        assertThat(balance(giro)).isEqualTo(giroDaysAgo == 0 ? 1000 : 750);
        assertThat(balance(savings)).isEqualTo(giroDaysAgo == 0 ? 500 : 750);
    }

    /** R111: the statement of the target account may bring the money up to 5 days later, but not that much earlier. */
    @Test
    void theStatementOfTheTargetAccountMayComeFiveDaysLater() throws Exception {
        LocalDate day = today.minusDays(6);
        id(json(post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, depot, day, day.toString().substring(0, 7))));
        commit(preview(row(day, "Hauptkonto", "-250.00")), "NEW");
        assertThat(bookings()).hasSize(2);

        assertThat(statuses(preview(row(day.plusDays(5), "Depot", "250.00")))).containsExactly("POSSIBLE_DUPLICATE");
        assertThat(statuses(preview(row(day.plusDays(6), "Depot", "250.00")))).containsExactly("NEW");
        assertThat(statuses(preview(row(day.minusDays(4), "Depot", "250.00")))).containsExactly("NEW");
    }

    /** R104: ticked off long before its day, the bank may book on any day in between. */
    @Test
    void aLineBetweenTickingOffAndTheDayOfTheTermIsAPossibleDuplicate() throws Exception {
        LocalDate due = today.plusDays(14);
        long item = id(json(post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, depot, due, due.toString().substring(0, 7))));
        json(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"%s\"}".formatted(item, due));

        assertThat(statuses(preview(row(today.plusDays(7), "Hauptkonto", "-250.00") + row(today.plusDays(7), "Depot", "250.00"))))
                .containsExactly("POSSIBLE_DUPLICATE", "POSSIBLE_DUPLICATE");
        assertThat(statuses(preview(row(due.plusDays(10), "Hauptkonto", "-250.00")))).containsExactly("NEW");
    }

    // --- R109: an edit never changes whether a balance contains a booking ---

    /** The booking saved again as the dialog does when nothing was changed. */
    private void saveUnchanged(long account) throws Exception {
        Map<String, Object> b = on(account);
        json(put("/api/transactions/{id}", b.get("id")), """
                {"amount": %s, "description": "%s", "date": "%s", "accountId": %s, "transfer": true, "saving": true,
                 "withdrawal": false}""".formatted(b.get("amount"), b.get("description"), b.get("date"), b.get("accountId")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"AUTO", "TICK", "IMPORT"})
    void savingABookingAgainLeavesBothBalances(String mode) throws Exception {
        long savings = savings();
        enterBalance(giro, today, 1000);
        enterBalance(savings, today, 500);
        String item = item(mode.equals("TICK") ? "TICK" : "AUTO", giro, savings);
        if (mode.equals("TICK")) {
            json(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"%s\"}".formatted(id(item), today));
        }
        bookings();
        if (mode.equals("IMPORT")) {
            commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        }
        saveUnchanged(giro);
        assertThat(balance(giro)).isEqualTo(750);
        assertThat(balance(savings)).isEqualTo(750);

        // The bank confirms them, now they contain it
        enterBalance(giro, today, 750);
        enterBalance(savings, today, 750);
        saveUnchanged(giro);
        saveUnchanged(savings);
        assertThat(balance(giro)).isEqualTo(750);
        assertThat(balance(savings)).isEqualTo(750);
    }

    /** The automatic entry comes back after undoing the import, at the place of the one the line had replaced. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void undoingTheImportLeavesTheBalances(boolean containedInTheBalance) throws Exception {
        long savings = savings();
        if (containedInTheBalance) {
            item("AUTO", giro, savings);
            bookings();
        }
        enterBalance(giro, today, 1000);
        enterBalance(savings, today, 500);
        if (!containedInTheBalance) {
            item("AUTO", giro, savings);
            bookings();
        }
        String result = commit(preview(row(today, "Hauptkonto", "-250.00")), "NEW");
        read(delete("/api/imports/{id}", JsonPath.<Integer>read(result, "$.batch.id")));

        assertThat(on(giro)).containsEntry("auto", true);
        assertThat(balance(giro)).isEqualTo(containedInTheBalance ? 1000 : 750);
        assertThat(balance(savings)).isEqualTo(containedInTheBalance ? 500 : 750);
    }

    /** "Bezahlt aus" of a saved expense: linking it to the term of an automatic entry leaves its own place. */
    @Test
    void linkingASavedExpenseToATermKeepsItsPlace() throws Exception {
        long category = ((Number) JsonPath.<List<Object>>read(read(get("/api/categories")), "$[?(@.name == 'Wohnen')].id").get(0)).longValue();
        String expense = "{\"amount\": -80, \"description\": \"Miete\", \"date\": \"%s\", \"categoryId\": %d, \"accountId\": %d%s}";
        long saved = id(json(post("/api/transactions"), expense.formatted(today.minusDays(9), category, giro, "")));
        enterBalance(giro, today.minusDays(9), 1000);
        long item = id(json(post("/api/planned-items"), """
                {"name": "Garage", "amount": -80, "categoryId": %d, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "%s", "validFrom": "%s", "entryMode": "AUTO"}"""
                .formatted(category, giro, today, today.toString().substring(0, 7))));
        bookings();
        assertThat(balance(giro)).isEqualTo(920);

        json(put("/api/transactions/{id}", saved), expense.formatted(today.minusDays(9), category, giro,
                ", \"replaces\": {\"itemId\": %d, \"date\": \"%s\"}".formatted(item, today)));
        assertThat(bookings()).hasSize(1);
        assertThat(balance(giro)).isEqualTo(1000);
    }
}
