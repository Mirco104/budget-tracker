package io.github.mirco104.budget.wealth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** AP 39c: buys and sales with their money side (R57, R58), suggested bookings (R70) and income of an asset (R59). */
@SpringBootTest
@Transactional
class TradeControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;
    private User user;
    private LocalDate today;
    private long girokonto;
    private long depot;
    private long asset;

    @BeforeEach
    void signIn() throws Exception {
        user = TestUsers.create(userService, "person-y@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        today = LocalDate.now(clock);
        String accounts = mockMvc.perform(get("/api/bank-accounts")).andReturn().getResponse().getContentAsString();
        girokonto = ((Number) JsonPath.read(accounts, "$[0].id")).longValue();
        String created = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString();
        depot = ((Number) JsonPath.read(created, "$.id")).longValue();
        String a = mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"Welt-ETF\", \"isin\": \"IE00B4L5Y983\", \"assetClass\": \"ETF\", \"sri\": 4, "
                                + "\"depotAccountId\": %d}").formatted(depot)))
                .andReturn().getResponse().getContentAsString();
        asset = ((Number) JsonPath.read(a, "$.position.id")).longValue();
    }

    private String trade(String kind, String units, String price, String fee, Long account, Long transaction) {
        return ("{\"assetId\": %d, \"kind\": \"%s\", \"date\": \"%s\", \"units\": %s, \"price\": %s, \"fee\": %s, "
                + "\"depotAccountId\": %d, \"accountId\": %s, \"transactionId\": %s}")
                .formatted(asset, kind, today, units, price, fee, depot, account, transaction);
    }

    private String book(String body) throws Exception {
        return mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private long booking(String amount, long account) throws Exception {
        String created = mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": %s, \"description\": \"Wertpapier\", \"date\": \"%s\", \"accountId\": %d, \"transfer\": true}"
                                .formatted(amount, today, account)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.id")).longValue();
    }

    private String month() {
        return YearMonth.from(today).toString();
    }

    @Test
    void aBuyFromTheEverydayAccountIsSavingAndRaisesTheCost() throws Exception {
        book(trade("BUY", "4", "100", "1", girokonto, null));

        mockMvc.perform(get("/api/dashboard").param("month", month()))
                .andExpect(jsonPath("$.saving.actual").value(401.00))
                .andExpect(jsonPath("$.expenses.actual").value(0.00));
        mockMvc.perform(get("/api/assets/{id}", asset))
                .andExpect(jsonPath("$.position.units").value(4))
                .andExpect(jsonPath("$.position.cost").value(401.00))
                .andExpect(jsonPath("$.trades[0].transactionId").isNumber());
    }

    @Test
    void aBuyFromTheDepotCashIsNeutralAndASaleOntoTheEverydayAccountIsWithdrawal() throws Exception {
        String buy = book(trade("BUY", "4", "100", "0", depot, null));
        org.assertj.core.api.Assertions.assertThat((String) JsonPath.read(buy, "$.effect")).isEqualTo("NEUTRAL");
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(0.00));

        String sale = book(trade("SELL", "1", "120", "0", girokonto, null));
        org.assertj.core.api.Assertions.assertThat((String) JsonPath.read(sale, "$.effect")).isEqualTo("WITHDRAWAL");
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(-120.00));
        mockMvc.perform(get("/api/assets/{id}", asset))
                .andExpect(jsonPath("$.position.units").value(3))
                .andExpect(jsonPath("$.position.realized").value(20.00));
    }

    @Test
    void aSaleCannotSellMoreThanTheHolding() throws Exception {
        book(trade("BUY", "1", "100", "0", null, null));

        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON)
                        .content(trade("SELL", "2", "100", "0", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("units"));
    }

    @Test
    void aSavedBookingIsSuggestedAndBecomesTheMoneySide() throws Exception {
        long saved = booking("-400.50", depot);
        booking("-380.00", depot);

        mockMvc.perform(get("/api/security-trades/matches").param("assetId", String.valueOf(asset)).param("depotAccountId", String.valueOf(depot)).param("kind", "BUY")
                        .param("date", today.toString()).param("units", "4").param("price", "100").param("fee", "0"))
                .andExpect(jsonPath("$.cash").value(-400.00))
                .andExpect(jsonPath("$.matches.length()").value(1))
                .andExpect(jsonPath("$.matches[0].id").value(saved));

        book(trade("BUY", "4", "100", "0", null, saved));

        // R70: the booking gets asset and units and is not suggested again
        mockMvc.perform(get("/api/transactions/{id}", saved))
                .andExpect(jsonPath("$.assetName").value("Welt-ETF"))
                .andExpect(jsonPath("$.units").value(4))
                .andExpect(jsonPath("$.amount").value(-400.50));
        mockMvc.perform(get("/api/security-trades/matches").param("assetId", String.valueOf(asset)).param("depotAccountId", String.valueOf(depot)).param("kind", "BUY")
                        .param("date", today.toString()).param("units", "4").param("price", "100"))
                .andExpect(jsonPath("$.matches.length()").value(0));
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON)
                        .content(trade("BUY", "4", "100", "0", null, saved)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletingATradeDeletesTheBookingItCreatedAndKeepsATakenOne() throws Exception {
        String created = book(trade("BUY", "1", "100", "0", girokonto, null));
        long createdBooking = ((Number) JsonPath.read(created, "$.transactionId")).longValue();
        mockMvc.perform(delete("/api/security-trades/{id}", ((Number) JsonPath.read(created, "$.id")).longValue()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions/{id}", createdBooking)).andExpect(status().isNotFound());

        long saved = booking("-100.00", depot);
        String taken = book(trade("BUY", "1", "100", "0", null, saved));
        mockMvc.perform(delete("/api/security-trades/{id}", ((Number) JsonPath.read(taken, "$.id")).longValue()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions/{id}", saved))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assetId").doesNotExist());
    }

    @Test
    void incomeOnADepotAccountIsNoIncomeAndCountsForTheAsset() throws Exception {
        long category = categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals("Kapitalerträge")).findFirst().orElseThrow().getId();
        String created = mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 12.40, \"description\": \"Ausschüttung\", \"date\": \"%s\", \"accountId\": %d, \"categoryId\": %d}"
                                .formatted(today, depot, category)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long income = ((Number) JsonPath.read(created, "$.id")).longValue();

        mockMvc.perform(put("/api/transactions/{id}/asset", income).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetId\": %d}".formatted(asset)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/dashboard").param("month", month()))
                .andExpect(jsonPath("$.incomeTotal").value(0.00))
                .andExpect(jsonPath("$.saving.actual").value(0.00));
        mockMvc.perform(get("/api/wealth"))
                .andExpect(jsonPath("$.depotsIncome").value(12.40))
                .andExpect(jsonPath("$.accounts").value(12.40));
    }

    private String edit(String created, String body) throws Exception {
        return mockMvc.perform(put("/api/security-trades/{id}", id(created)).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static long id(String trade) {
        return ((Number) JsonPath.read(trade, "$.id")).longValue();
    }

    @Test
    void aBuyBecomesASaleAndKeepsItsId() throws Exception {
        book(trade("BUY", "4", "100", "0", depot, null));
        String created = book(trade("BUY", "2", "100", "0", girokonto, null));
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(200.00));

        String edited = edit(created, trade("SELL", "1", "120", "0", girokonto, null));

        org.assertj.core.api.Assertions.assertThat(id(edited)).isEqualTo(id(created));
        org.assertj.core.api.Assertions.assertThat((String) JsonPath.read(edited, "$.effect")).isEqualTo("WITHDRAWAL");
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(-120.00));
        mockMvc.perform(get("/api/assets/{id}", asset)).andExpect(jsonPath("$.position.units").value(3));
        mockMvc.perform(get("/api/transactions/{id}", ((Number) JsonPath.read(created, "$.transactionId")).longValue()))
                .andExpect(jsonPath("$.amount").value(120.00));
    }

    @Test
    void theMoneySideMovesToAnotherAccount() throws Exception {
        String created = book(trade("BUY", "4", "100", "0", girokonto, null));

        String edited = edit(created, trade("BUY", "4", "100", "0", depot, null));

        org.assertj.core.api.Assertions.assertThat((String) JsonPath.read(edited, "$.effect")).isEqualTo("NEUTRAL");
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(0.00));
        mockMvc.perform(get("/api/assets/{id}", asset))
                .andExpect(jsonPath("$.trades[0].accountId").value(depot))
                .andExpect(jsonPath("$.trades[0].moneyCreated").value(true))
                .andExpect(jsonPath("$.trades[0].depotAccountId").value(depot));
    }

    @Test
    void aHoldingBecomesABuyWithMoneyAndBack() throws Exception {
        String created = book(trade("BUY", "4", "100", "0", girokonto, null));

        String holding = edit(created, trade("HOLDING", "4", "90", "5", girokonto, null));
        org.assertj.core.api.Assertions.assertThat((Object) JsonPath.read(holding, "$.transactionId")).isNull();
        org.assertj.core.api.Assertions.assertThat(((Number) JsonPath.read(holding, "$.fee")).doubleValue()).isZero();
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(0.00));

        String buy = edit(created, trade("BUY", "4", "90", "0", girokonto, null));
        org.assertj.core.api.Assertions.assertThat((Object) JsonPath.read(buy, "$.transactionId")).isNotNull();
        mockMvc.perform(get("/api/dashboard").param("month", month())).andExpect(jsonPath("$.saving.actual").value(360.00));
    }

    @Test
    void aTakenBookingStaysAndLosesItsAssetWhenTheMoneyIsOutside() throws Exception {
        long saved = booking("-400.50", depot);
        String created = book(trade("BUY", "4", "100", "0", null, saved));

        edit(created, trade("BUY", "4", "100", "0", null, null));

        mockMvc.perform(get("/api/transactions/{id}", saved))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assetId").doesNotExist());
    }

    @Test
    void aDebitCannotBeTheMoneySideOfASale() throws Exception {
        book(trade("BUY", "4", "100", "0", null, null));
        long saved = booking("-100.00", depot);
        String created = book(trade("BUY", "1", "100", "0", null, saved));

        mockMvc.perform(put("/api/security-trades/{id}", id(created)).contentType(MediaType.APPLICATION_JSON)
                        .content(trade("SELL", "1", "100", "0", null, saved)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("kind"));
    }

    @Test
    void anEditCannotLeaveANegativeHolding() throws Exception {
        String created = book(trade("BUY", "2", "100", "0", null, null));
        book(trade("SELL", "2", "100", "0", null, null));

        mockMvc.perform(put("/api/security-trades/{id}", id(created)).contentType(MediaType.APPLICATION_JSON)
                        .content(trade("BUY", "1", "100", "0", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("units"));
    }

    @Test
    void aTakenBookingWithAnotherAmountIsSavedWithAHint() throws Exception {
        long saved = booking("-400.50", depot);

        String created = book(trade("BUY", "4", "110", "0", null, saved));

        org.assertj.core.api.Assertions.assertThat((Boolean) JsonPath.read(created, "$.amountMismatch")).isTrue();
        String close = edit(created, trade("BUY", "4", "100", "0.50", null, saved));
        org.assertj.core.api.Assertions.assertThat((Boolean) JsonPath.read(close, "$.amountMismatch")).isFalse();
    }

    // --- R109: an edit never changes whether a balance contains the booking ---

    private void bankSays(long account, int amount) throws Exception {
        mockMvc.perform(post("/api/bank-accounts/{id}/balances", account).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\": \"%s\", \"amount\": %d}".formatted(today, amount))).andExpect(status().is2xxSuccessful());
    }

    private void balanceIs(long account, double amount) throws Exception {
        String accounts = mockMvc.perform(get("/api/accounts")).andReturn().getResponse().getContentAsString();
        java.util.List<Number> balance = JsonPath.read(accounts, "$[*].accounts[?(@.id == %d)].balance".formatted(account));
        org.assertj.core.api.Assertions.assertThat(balance.get(0).doubleValue()).isEqualTo(amount);
    }

    @Test
    void editingAPurchaseTheBalanceContainsLeavesTheBalance() throws Exception {
        bankSays(girokonto, 1200);
        String created = book(trade("BUY", "2", "40", "0", girokonto, null));
        balanceIs(girokonto, 1120);
        bankSays(girokonto, 1120);

        for (int i = 0; i < 2; i++) {
            String edited = edit(created, trade("BUY", "2", "40", "0", girokonto, null));
            org.assertj.core.api.Assertions.assertThat((Object) JsonPath.read(edited, "$.transactionId"))
                    .isEqualTo(JsonPath.read(created, "$.transactionId"));
            balanceIs(girokonto, 1120);
        }
        // Another price is still in the balance; one entered after the balance changes it
        edit(created, trade("BUY", "2", "45", "1", girokonto, null));
        balanceIs(girokonto, 1120);
        String later = book(trade("BUY", "1", "20", "0", girokonto, null));
        edit(later, trade("BUY", "1", "30", "0", girokonto, null));
        balanceIs(girokonto, 1090);
        // A sale instead of the purchase, on the same account
        edit(later, trade("SELL", "1", "30", "0", girokonto, null));
        balanceIs(girokonto, 1150);
    }
}
