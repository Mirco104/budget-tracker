package io.github.mirco104.budget.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** R26 to R30, US33, US34: preview, store and undo an import, only with the user's own data (R15). */
@SpringBootTest
@Transactional
class ImportControllerTest {

    // ISO 13616 documentation example, not a real account of anyone
    private static final String GIRO_IBAN = "DE89370400440532013000";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryRepository categoryRepository;

    private MockMvc mockMvc;
    private MockMvc other;
    private User user;
    private User otherUser;

    @Autowired
    private java.time.Clock clock;

    @BeforeEach
    void signIn() {
        user = TestUsers.create(userService, "person-i@example.test");
        otherUser = TestUsers.create(userService, "person-j@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        other = TestUsers.mockMvcFor(context, otherUser);
    }

    // --- preview ---

    @Test
    void previewsAC24FileWithSourcesStatusesAndSuggestions() throws Exception {
        book(mockMvc, -10, "SPIELE SHOP", "2026-10-01", category(user, "Freizeit"));

        preview(mockMvc, BankCsvTest.C24)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile").value("C24"))
                .andExpect(jsonPath("$.profileLabel").value("C24"))
                .andExpect(jsonPath("$.rows").value(5))
                .andExpect(jsonPath("$.newRows").value(4))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.duplicates").value(0))
                .andExpect(jsonPath("$.sources", hasSize(2)))
                .andExpect(jsonPath("$.sources[0].key").value("C24:Ausgabenkonto"))
                .andExpect(jsonPath("$.sources[0].accountId").isEmpty())
                .andExpect(jsonPath("$.sources[0].suggestedName").value("C24 Ausgabenkonto"))
                .andExpect(jsonPath("$.entries[0].line").value(2))
                .andExpect(jsonPath("$.entries[0].status").value("NEW"))
                .andExpect(jsonPath("$.entries[0].description").value("SPIELE SHOP · SPIELESHOP.EXAMPLE/BILL"))
                .andExpect(jsonPath("$.entries[0].counterparty").value("SPIELE SHOP"))
                .andExpect(jsonPath("$.entries[0].suggestionKey").value("spiele shop"))
                .andExpect(jsonPath("$.entries[0].categoryId").value(category(user, "Freizeit")))
                .andExpect(jsonPath("$.entries[0].certain").value(true))
                .andExpect(jsonPath("$.entries[0].fingerprint").isString())
                // No history: the C24 category "Wohnen" names an own category
                .andExpect(jsonPath("$.entries[1].description").value("Person B · Miete November"))
                .andExpect(jsonPath("$.entries[1].categoryId").value(category(user, "Wohnen")))
                .andExpect(jsonPath("$.entries[1].certain").value(false))
                .andExpect(jsonPath("$.entries[3].status").value("SKIPPED"))
                .andExpect(jsonPath("$.entries[3].reason").value("vorgemerkt (noch nicht gebucht)"));
    }

    // Decision 46: the hints of the kind come from the profile Trade Republic only
    @Test
    void onlyTradeRepublicKindsPointToInvestitionen() throws Exception {
        long investitionen = category(user, "Investitionen");
        String tradeRepublic = previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC);
        Map<String, Object> plan = JsonPath.<List<Map<String, Object>>>read(tradeRepublic, "$.entries[?(@.line == 3)]").getFirst();
        assertThat(((Number) plan.get("categoryId")).longValue()).isEqualTo(investitionen);

        String c24 = """
                Transaktionstyp,Buchungsdatum,Betrag,Zahlungsempfänger,IBAN,Verwendungszweck,Beschreibung,Kontonummer,Kontoname,Kategorie,Unterkategorie
                Lastschrift,03.11.2026,"-150,00 €",Broker,,Sparplan,,1000000001,Ausgabenkonto,SAVINGS_PLAN,
                """;
        Map<String, Object> row = JsonPath.<List<Map<String, Object>>>read(previewJson(mockMvc, c24), "$.entries").getFirst();
        assertThat(row.get("categoryId")).isNull();
    }

    // Issue #119: the details of a row are what else the bank says about it
    @Test
    void aRowShowsTheDetailsOfTheBank() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.SPARKASSE_CAMT);

        Map<String, Object> club = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 2)]").getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> clubDetails = (Map<String, Object>) club.get("details");
        // Decision 95: only PayPal delivers a fee
        assertThat(clubDetails).containsEntry("charges", null).hasSize(7);
        assertThat(clubDetails).containsAllEntriesOf(Map.of(
                "counterpartyIban", "GB82WEST12345698765432",
                "purpose", "Beitrag 11/2026 : Mitglied 4711",
                "kind", "FOLGELASTSCHRIFT",
                "valueDate", "2026-11-05",
                "mandateId", "M-0001",
                "creditorId", "DE00ZZZ00000000001"));
        // A field the bank does not deliver is null
        Map<String, Object> salary = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 3)]").getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> details = (Map<String, Object>) salary.get("details");
        assertThat(details.get("valueDate")).isEqualTo("2026-11-01");
        assertThat(details.get("mandateId")).isNull();
        assertThat(details.get("creditorId")).isNull();
    }

    @Test
    void anUnknownFileIsAFieldError() throws Exception {
        preview(mockMvc, "Datum;Wert\n01.01.2026;5\n")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("file"));
    }

    @Test
    void aFileWithMoreThan5000LinesIsRejected() throws Exception {
        StringBuilder file = new StringBuilder("\"Booking Date\",\"Partner Name\",\"Account Name\",\"Amount (EUR)\"\n");
        for (int i = 0; i < 5001; i++) {
            file.append("2026-01-01,Shop,Hauptkonto,-1.00\n");
        }
        preview(mockMvc, file.toString())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Die Datei darf höchstens 5000 Zeilen haben."));
    }

    // --- store ---

    @Test
    void storesTheChosenRowsOnNewAccountsAndNeverTwice() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.C24);
        long freizeit = category(user, "Freizeit");

        String result = commit(mockMvc, preview, entry -> freizeit, true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(4))
                .andExpect(jsonPath("$.skippedDuplicates").value(0))
                .andExpect(jsonPath("$.batch.profile").value("C24"))
                .andExpect(jsonPath("$.batch.firstDate").value("2026-11-01"))
                .andExpect(jsonPath("$.batch.lastDate").value("2026-11-04"))
                .andReturn().getResponse().getContentAsString();
        assertThat(result).contains("\"count\":4");

        mockMvc.perform(get("/api/bank-accounts"))
                .andExpect(jsonPath("$[*].name").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "Girokonto", "C24 Ausgabenkonto", "C24 Pocket Urlaub")));
        mockMvc.perform(get("/api/transactions").param("month", "2026-11"))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[?(@.description == 'SPIELE SHOP · SPIELESHOP.EXAMPLE/BILL')].accountName")
                        .value("C24 Ausgabenkonto"));

        // The second preview finds every row imported and puts the sources on their accounts
        String again = previewJson(mockMvc, BankCsvTest.C24);
        assertThat(JsonPath.<Integer>read(again, "$.duplicates")).isEqualTo(4);
        assertThat(JsonPath.<Integer>read(again, "$.newRows")).isZero();
        assertThat(JsonPath.<Object>read(again, "$.sources[0].accountId")).isNotNull();
        // Sending the same rows again creates nothing
        commit(mockMvc, preview, entry -> freizeit, true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.skippedDuplicates").value(4))
                .andExpect(jsonPath("$.batch").isEmpty());
    }

    // Decision 75: a booking a file created is imported, also after it was edited; a booking by hand is not
    @Test
    void importedBookingsStayImportedAfterAnEdit() throws Exception {
        long freizeit = category(user, "Freizeit");
        book(mockMvc, -12, "Kino von Hand", "2026-11-02", freizeit);
        commit(mockMvc, previewJson(mockMvc, BankCsvTest.C24), entry -> freizeit, true).andExpect(status().isCreated());

        String list = mockMvc.perform(get("/api/transactions").param("month", "2026-11"))
                .andExpect(jsonPath("$[?(@.description == 'Kino von Hand')].imported").value(false))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> imported = JsonPath.read(list, "$[?(@.imported == true)]");
        assertThat(imported).hasSize(4);

        Map<String, Object> first = imported.getFirst();
        mockMvc.perform(put("/api/transactions/{id}", ((Number) first.get("id")).longValue())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"amount": -1.23, "description": "Von Hand geändert", "date": "%s", "categoryId": %d}"""
                                .formatted(first.get("date"), freizeit)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(true));
    }

    @Test
    void theCounterpartyTeachesTheSuggestion() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.N26);
        long freizeit = category(user, "Freizeit");
        commit(mockMvc, preview, entry -> freizeit, true).andExpect(status().isCreated());

        mockMvc.perform(get("/api/booking-suggestion").param("text", "Kino \"Am Markt\"").param("income", "false"))
                .andExpect(jsonPath("$.categoryId").value(freizeit))
                .andExpect(jsonPath("$.certain").value(true));
    }

    @Test
    void rowsNeedACategoryOrATransferAndAMappedSource() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.N26);

        commit(mockMvc, preview, entry -> category(user, "Freizeit"), false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows[0].source"));
        // R40, R37: a row without a category becomes a booking without category, no transfer
        commit(mockMvc, preview, entry -> null, true)
                .andExpect(status().isCreated());
    }

    // --- R27 ---

    @Test
    void twoSourcesOfTheFileWithOppositeAmountsAreATransfer() throws Exception {
        String file = BankCsvTest.C24 + "Umbuchung,02.11.2026,,\"100,00 €\",,,,Von Ausgabenkonto,,1000000001,Ausgabenkonto,,,\n";
        // The C24 row 6 takes 100 from Pocket Urlaub; the added row puts 100 on Ausgabenkonto
        String preview = previewJson(mockMvc, file);

        List<Boolean> transfers = JsonPath.read(preview, "$.entries[?(@.status == 'NEW')].transfer");
        assertThat(transfers).containsExactly(false, false, false, true, true);
        List<Object> categories = JsonPath.read(preview, "$.entries[?(@.transfer == true)].categoryId");
        assertThat(categories).containsOnlyNulls();
        // R27: each side names the other line as its counterpart
        List<Integer> lines = JsonPath.read(preview, "$.entries[?(@.transfer == true)].line");
        List<Integer> peers = JsonPath.read(preview, "$.entries[?(@.transfer == true)].transferPeer.line");
        assertThat(peers).containsExactly(lines.get(1), lines.get(0));
        // ... with date, description, amount and source, so the user recognizes it without line numbers
        List<Map<String, Object>> peer = JsonPath.read(preview, "$.entries[?(@.transfer == true)].transferPeer");
        assertThat(peer.get(0)).containsEntry("date", "2026-11-02").containsEntry("description", "Von Ausgabenkonto")
                .containsEntry("amount", 100.0).containsEntry("accountName", "Ausgabenkonto");
        assertThat(peer.get(1)).containsEntry("description", "Auf Pocket Urlaub").containsEntry("amount", -100.0)
                .containsEntry("accountName", "Pocket Urlaub");
    }

    // Ticket #238 (decision 124): both sides of a transfer in the same file point to each other, for display only
    @Test
    void twoSidesOfTheFileShowEachOtherAsCounterpart() throws Exception {
        String file = BankCsvTest.C24 + "Umbuchung,02.11.2026,,\"100,00 €\",,,,Von Ausgabenkonto,,1000000001,Ausgabenkonto,,,\n";
        String preview = previewJson(mockMvc, file);
        commit(mockMvc, preview, entry -> category(user, "Wohnen"), true).andExpect(status().isCreated());

        String list = mockMvc.perform(get("/api/transactions").param("month", "2026-11"))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> out = JsonPath.<List<Map<String, Object>>>read(list,
                "$[?(@.transfer == true && @.amount < 0)]").getFirst();
        Map<String, Object> in = JsonPath.<List<Map<String, Object>>>read(list,
                "$[?(@.transfer == true && @.amount > 0)]").getFirst();
        assertThat(JsonPath.<Object>read(out, "$.counterpart.id")).isEqualTo(in.get("id"));
        assertThat(JsonPath.<Object>read(in, "$.counterpart.id")).isEqualTo(out.get("id"));
        assertThat(JsonPath.<Object>read(in, "$.counterpart.accountName")).isEqualTo("C24 Pocket Urlaub");
        assertThat(JsonPath.<Object>read(in, "$.counterpart.date")).isEqualTo("2026-11-02");
        // Display only: unlike the pair of 27f3, each side stays on its own
        assertThat(in.get("transferPeerId")).isNull();

        // Deleting one side leaves the other without a counterpart
        mockMvc.perform(delete("/api/transactions/{id}", ((Number) out.get("id")).longValue()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions/{id}", ((Number) in.get("id")).longValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(100.0))
                .andExpect(jsonPath("$.counterpart").isEmpty());
    }

    // Ticket #238: an imported transfer keeps the IBAN of the other side; undoing the import clears the pointer of a
    // stored transfer that stays
    @Test
    void anImportedTransferKeepsTheIbanAndTheUndoClearsTheCounterpart() throws Exception {
        long stored = idOf(bookTransfer(mockMvc, -500, "Umbuchung", "2026-01-02", null));
        String preview = previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC);
        Map<String, Object> incoming = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        String iban = JsonPath.read(incoming, "$.details.counterpartyIban");
        assertThat(iban).isNotBlank();

        String result = commit(mockMvc, preview, entry -> category(user, "Investitionen"), true)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$[?(@.transfer == true && @.amount == 500.0)].counterpartyIban").value(iban))
                .andExpect(jsonPath("$[?(@.transfer == false)].counterpartyIban",
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.nullValue())));
        mockMvc.perform(get("/api/transactions/{id}", stored))
                .andExpect(jsonPath("$.counterpart.amount").value(500.0));

        mockMvc.perform(delete("/api/imports/{id}", ((Number) JsonPath.read(result, "$.batch.id")).longValue()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions/{id}", stored))
                .andExpect(jsonPath("$.transfer").value(true))
                .andExpect(jsonPath("$.counterpart").isEmpty());
    }

    @Test
    void aStoredCounterpartBecomesATransfer() throws Exception {
        long wohnen = category(user, "Wohnen");
        long stored = idOf(book(mockMvc, -500, "Aufs Depot", "2026-01-02", wohnen));

        String preview = previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC);
        Map<String, Object> incoming = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(incoming.get("transfer")).isEqualTo(true);
        assertThat(((Number) incoming.get("transferPeerId")).longValue()).isEqualTo(stored);
        @SuppressWarnings("unchecked")
        Map<String, Object> peer = (Map<String, Object>) incoming.get("transferPeer");
        assertThat(peer).containsEntry("date", "2026-01-02").containsEntry("description", "Aufs Depot")
                .containsEntry("accountName", "Girokonto").containsEntry("line", null).containsEntry("amount", -500.0);

        commit(mockMvc, preview, entry -> category(user, "Investitionen"), true).andExpect(status().isCreated());
        // Ticket #238: the stored side and the new row point to each other
        String list = mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> created = JsonPath.<List<Map<String, Object>>>read(list,
                "$[?(@.transfer == true && @.amount == 500.0)]").getFirst();
        mockMvc.perform(get("/api/transactions/{id}", stored))
                .andExpect(jsonPath("$.counterpart.id").value(created.get("id")))
                .andExpect(jsonPath("$.counterpart.accountName").value(created.get("accountName")));
        assertThat(((Number) JsonPath.read(created, "$.counterpart.id")).longValue()).isEqualTo(stored);

        mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$[?(@.description == 'Aufs Depot')].transfer").value(true))
                .andExpect(jsonPath("$[?(@.description == 'Aufs Depot')].imported").value(false))
                .andExpect(jsonPath("$[?(@.description == 'Aufs Depot')].categoryId",
                        org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));
    }

    // R27, 08.11.2026: a transfer booked by hand whose other side comes with the file is its counterpart and stays as it is
    @Test
    void aStoredTransferWithoutOtherSideIsACounterpart() throws Exception {
        long stored = idOf(bookTransfer(mockMvc, -500, "Umbuchung", "2026-01-02", null));

        String preview = previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC);
        Map<String, Object> incoming = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(incoming.get("transfer")).isEqualTo(true);
        assertThat(incoming.get("transferCertain")).isEqualTo(false);
        assertThat(((Number) incoming.get("transferPeerId")).longValue()).isEqualTo(stored);
        @SuppressWarnings("unchecked")
        Map<String, Object> peer = (Map<String, Object>) incoming.get("transferPeer");
        assertThat(peer).containsEntry("date", "2026-01-02").containsEntry("description", "Umbuchung")
                .containsEntry("accountName", "Girokonto").containsEntry("amount", -500.0);

        String result = commit(mockMvc, preview, entry -> category(user, "Investitionen"), true)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mockMvc.perform(delete("/api/imports/{id}", ((Number) JsonPath.read(result, "$.batch.id")).longValue()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(stored))
                .andExpect(jsonPath("$[0].transfer").value(true))
                .andExpect(jsonPath("$[0].categoryId").isEmpty());
    }

    @Test
    void aStoredTransferWithItsOtherSideIsNoCounterpart() throws Exception {
        long depot = idOf(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot\"}")).andExpect(status().isCreated()));
        bookTransfer(mockMvc, -500, "Umbuchung", "2026-01-02", null);
        bookTransfer(mockMvc, 500, "Umbuchung", "2026-01-02", depot);

        String preview = previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC);
        Map<String, Object> incoming = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(incoming.get("transfer")).isEqualTo(false);
    }

    // US34, code review 08.11.2026: undoing the import gives the stored counterpart its category back
    @Test
    void undoingTheImportGivesTheCounterpartItsCategoryBack() throws Exception {
        long wohnen = category(user, "Wohnen");
        long stored = idOf(book(mockMvc, -500, "Aufs Depot", "2026-01-02", wohnen));
        String result = commit(mockMvc, previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC),
                entry -> category(user, "Investitionen"), true)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long batch = ((Number) JsonPath.read(result, "$.batch.id")).longValue();

        mockMvc.perform(delete("/api/imports/{id}", batch)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(stored))
                .andExpect(jsonPath("$[0].transfer").value(false))
                .andExpect(jsonPath("$[0].categoryId").value(wohnen));
    }

    @Test
    void aCounterpartChangedByHandStaysAsItIsOnUndo() throws Exception {
        long wohnen = category(user, "Wohnen");
        long freizeit = category(user, "Freizeit");
        long stored = idOf(book(mockMvc, -500, "Aufs Depot", "2026-01-02", wohnen));
        String result = commit(mockMvc, previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC),
                entry -> category(user, "Investitionen"), true)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long batch = ((Number) JsonPath.read(result, "$.batch.id")).longValue();
        mockMvc.perform(put("/api/transactions/{id}", stored).contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -500, "description": "Aufs Depot", "date": "2026-01-02", "categoryId": %d}"""
                        .formatted(freizeit)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/imports/{id}", batch)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$[0].transfer").value(false))
                .andExpect(jsonPath("$[0].categoryId").value(freizeit));
    }

    @Test
    void theIbanOfAnOwnAccountIsACertainTransfer() throws Exception {
        long giro = ((Number) JsonPath.read(mockMvc.perform(get("/api/bank-accounts")).andReturn().getResponse()
                .getContentAsString(), "$[0].id")).longValue();
        mockMvc.perform(put("/api/bank-accounts/{id}", giro).contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Girokonto", "iban": "%s", "archived": false, "defaultAccount": true}"""
                        .formatted(GIRO_IBAN)))
                .andExpect(status().isOk());

        String preview = previewJson(mockMvc, BankCsvTest.TRADE_REPUBLIC);

        Map<String, Object> incoming = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(incoming.get("transfer")).isEqualTo(true);
        assertThat(incoming.get("transferCertain")).isEqualTo(true);
        assertThat(incoming.get("categoryId")).isNull();
    }

    // --- Sparkasse (decision 47) ---

    @Test
    void aSparkasseBookingIsImportedOnceWhicheverExportComesLater() throws Exception {
        String camt = previewJson(mockMvc, BankCsvTest.SPARKASSE_CAMT);
        assertThat(JsonPath.<String>read(camt, "$.profile")).isEqualTo("SPARKASSE");
        assertThat(JsonPath.<String>read(camt, "$.profileLabel")).isEqualTo("Sparkasse");
        assertThat(JsonPath.<Integer>read(camt, "$.rows")).isEqualTo(6);
        assertThat(JsonPath.<Integer>read(camt, "$.newRows")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(camt, "$.skipped")).isEqualTo(4);
        assertThat(JsonPath.<String>read(camt, "$.sources[0].key")).isEqualTo("SPARKASSE:" + GIRO_IBAN);
        assertThat(JsonPath.<String>read(camt, "$.sources[0].suggestedName")).isEqualTo("Sparkasse …3000");
        List<String> reasons = JsonPath.read(camt, "$.entries[?(@.status == 'SKIPPED')].reason");
        assertThat(reasons).containsExactlyInAnyOrder("ohne Betrag", "vorgemerkt (noch nicht gebucht)",
                "vorgemerkt (noch nicht gebucht)", "Status unbekannt: Umsatz storniert");
        long freizeit = category(user, "Freizeit");
        commit(mockMvc, camt, entry -> freizeit, true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(2))
                .andExpect(jsonPath("$.batch.profile").value("SPARKASSE"));

        // The same bookings as MT940 and "mit Kategorien" are already imported; only the new one is open
        String mt940 = previewJson(mockMvc, BankCsvTest.SPARKASSE_MT940);
        assertThat(JsonPath.<Integer>read(mt940, "$.duplicates")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(mt940, "$.newRows")).isEqualTo(1);
        assertThat(JsonPath.<Object>read(mt940, "$.sources[0].accountId")).isNotNull();
        String categories = previewJson(mockMvc, BankCsvTest.SPARKASSE_CATEGORIES);
        assertThat(JsonPath.<Integer>read(categories, "$.duplicates")).isEqualTo(2);
    }

    @Test
    void aSourceGoesToTheOwnAccountWithItsIban() throws Exception {
        long giro = ((Number) JsonPath.read(mockMvc.perform(get("/api/bank-accounts")).andReturn().getResponse()
                .getContentAsString(), "$[0].id")).longValue();
        mockMvc.perform(put("/api/bank-accounts/{id}", giro).contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Girokonto", "iban": "%s", "archived": false, "defaultAccount": true}"""
                        .formatted("DE89 3704 0044 0532 0130 00")))
                .andExpect(status().isOk());

        String preview = previewJson(mockMvc, BankCsvTest.SPARKASSE_MT940);

        assertThat(((Number) JsonPath.read(preview, "$.sources[0].accountId")).longValue()).isEqualTo(giro);
    }

    // --- VR-Bank (decision 64) ---

    @Test
    void aVrBankFileIsImportedOnceWithTheMerchantOfACardPayment() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.VR_BANK);
        assertThat(JsonPath.<String>read(preview, "$.profile")).isEqualTo("VR_BANK");
        assertThat(JsonPath.<String>read(preview, "$.profileLabel")).isEqualTo("VR-Bank");
        assertThat(JsonPath.<Integer>read(preview, "$.rows")).isEqualTo(7);
        assertThat(JsonPath.<Integer>read(preview, "$.newRows")).isEqualTo(6);
        assertThat(JsonPath.<Integer>read(preview, "$.skipped")).isEqualTo(1);
        assertThat(JsonPath.<String>read(preview, "$.sources[0].key")).isEqualTo("VR_BANK:" + GIRO_IBAN);
        assertThat(JsonPath.<String>read(preview, "$.sources[0].suggestedName")).isEqualTo("VR-Bank …3000");
        Map<String, Object> card = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 2)]").getFirst();
        assertThat(card.get("description")).isEqualTo("Baeckerei Beispiel");
        assertThat(card.get("counterparty")).isEqualTo("Baeckerei Beispiel");
        assertThat(card.get("bankCategory")).isEqualTo("Kartenzahlung girocard");
        List<String> reasons = JsonPath.read(preview, "$.entries[?(@.status == 'SKIPPED')].reason");
        assertThat(reasons).containsExactly("vorgemerkt (noch nicht gebucht)");
        // R33: the VR-Bank only delivers the kind of booking, so it has no bank categories to map

        long freizeit = category(user, "Freizeit");
        commit(mockMvc, preview, entry -> freizeit, true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(6))
                .andExpect(jsonPath("$.batch.profile").value("VR_BANK"));

        String again = previewJson(mockMvc, BankCsvTest.VR_BANK);
        assertThat(JsonPath.<Integer>read(again, "$.duplicates")).isEqualTo(6);
        assertThat(JsonPath.<Integer>read(again, "$.newRows")).isZero();
    }

    // Decision 92: the balance of the file comes with its source and can be taken over alone (stage 1, decision 91)
    @Test
    void theBalanceOfTheFileCanBeTakenOverWithoutRows() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.VR_BANK);
        assertThat(JsonPath.<String>read(preview, "$.sources[0].balanceDate")).isEqualTo("2026-11-10");
        assertThat(JsonPath.<Double>read(preview, "$.sources[0].balanceAmount")).isEqualTo(1395.85);
        // Decision 91: the setup wizard gets budget suggestions and the income of the file
        assertThat(JsonPath.<List<Object>>read(preview, "$.budgetSuggestions")).isNotNull();
        assertThat(JsonPath.<Map<String, Object>>read(preview, "$.income")).containsKey("months");

        String key = JsonPath.read(preview, "$.sources[0].key");
        String withoutBalance = "{\"profile\":\"VR_BANK\",\"sources\":[{\"key\":\"%s\",\"newAccountName\":\"VR Giro\"}],\"rows\":[]}"
                .formatted(key);
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(withoutBalance))
                .andExpect(status().isBadRequest());

        String onlyBalance = ("{\"profile\":\"VR_BANK\",\"sources\":[{\"key\":\"%s\",\"newAccountName\":\"VR Giro\","
                + "\"balanceDate\":\"2026-11-10\",\"balanceAmount\":1395.85}],\"rows\":[]}").formatted(key);
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(onlyBalance))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(0));
        mockMvc.perform(get("/api/accounts"))
                .andExpect(jsonPath("$[0].accounts[?(@.name == 'VR Giro')].statementAmount").value(1395.85))
                .andExpect(jsonPath("$[0].accounts[?(@.name == 'VR Giro')].statementDate").value("2026-11-10"));
    }

    // --- Deutsche Bank (decision 76) ---

    @Test
    void aDeutscheBankFileIsImportedOnceWithTheAccountOfThePreamble() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.DEUTSCHE_BANK);
        assertThat(JsonPath.<String>read(preview, "$.profile")).isEqualTo("DEUTSCHE_BANK");
        assertThat(JsonPath.<String>read(preview, "$.profileLabel")).isEqualTo("Deutsche Bank");
        assertThat(JsonPath.<Integer>read(preview, "$.rows")).isEqualTo(6);
        assertThat(JsonPath.<Integer>read(preview, "$.newRows")).isEqualTo(5);
        assertThat(JsonPath.<Integer>read(preview, "$.skipped")).isEqualTo(1);
        assertThat(JsonPath.<String>read(preview, "$.sources[0].key")).isEqualTo("DEUTSCHE_BANK:" + GIRO_IBAN);
        assertThat(JsonPath.<String>read(preview, "$.sources[0].suggestedName")).isEqualTo("Deutsche Bank …3000");
        Map<String, Object> debit = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 9)]").getFirst();
        assertThat(debit.get("counterparty")).isEqualTo("Beispiel Medien GmbH");
        assertThat(debit.get("bankCategory")).isEqualTo("SEPA Lastschrift");
        List<String> reasons = JsonPath.read(preview, "$.entries[?(@.status == 'SKIPPED')].reason");
        assertThat(reasons).containsExactly("ohne Betrag");
        // R33: the Deutsche Bank only delivers the kind of booking

        long freizeit = category(user, "Freizeit");
        commit(mockMvc, preview, entry -> freizeit, true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(5))
                .andExpect(jsonPath("$.batch.profile").value("DEUTSCHE_BANK"));

        String again = previewJson(mockMvc, BankCsvTest.DEUTSCHE_BANK);
        assertThat(JsonPath.<Integer>read(again, "$.duplicates")).isEqualTo(5);
        assertThat(JsonPath.<Integer>read(again, "$.newRows")).isZero();
    }

    // --- PayPal (decision 95) ---

    @Test
    void aPayPalFileIsImportedOnceWithNettoTheFeeInTheDetailsAndItsBalance() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.PAYPAL);
        assertThat(JsonPath.<String>read(preview, "$.profile")).isEqualTo("PAYPAL");
        assertThat(JsonPath.<String>read(preview, "$.profileLabel")).isEqualTo("PayPal");
        assertThat(JsonPath.<Integer>read(preview, "$.rows")).isEqualTo(9);
        assertThat(JsonPath.<Integer>read(preview, "$.newRows")).isEqualTo(7);
        assertThat(JsonPath.<Integer>read(preview, "$.skipped")).isEqualTo(2);
        assertThat(JsonPath.<String>read(preview, "$.sources[0].key")).isEqualTo("PAYPAL:PayPal");
        assertThat(JsonPath.<String>read(preview, "$.sources[0].suggestedName")).isEqualTo("PayPal");
        assertThat(JsonPath.<String>read(preview, "$.sources[0].balanceDate")).isEqualTo("2026-10-12");
        assertThat(JsonPath.<Double>read(preview, "$.sources[0].balanceAmount")).isEqualTo(15.0);
        Map<String, Object> income = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 2)]").getFirst();
        assertThat(income.get("amount")).isEqualTo(96.75);
        assertThat(income.get("description")).isEqualTo("Person A");
        assertThat(JsonPath.<Double>read(income, "$.details.charges")).isEqualTo(-3.25);
        assertThat(JsonPath.<String>read(income, "$.details.kind")).isEqualTo("Allgemeine Zahlung");
        List<String> reasons = JsonPath.read(preview, "$.entries[?(@.status == 'SKIPPED')].reason");
        assertThat(reasons).containsOnly("vorgemerkt (noch nicht gebucht)");

        long freizeit = category(user, "Freizeit");
        commit(mockMvc, preview, entry -> freizeit, true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(7))
                .andExpect(jsonPath("$.batch.profile").value("PAYPAL"));

        String again = previewJson(mockMvc, BankCsvTest.PAYPAL);
        assertThat(JsonPath.<Integer>read(again, "$.duplicates")).isEqualTo(7);
        assertThat(JsonPath.<Integer>read(again, "$.newRows")).isZero();
        // The source is remembered on the new account "PayPal"
        assertThat(JsonPath.<Object>read(again, "$.sources[0].accountId")).isNotNull();
    }

    // C24 with the PayPal direct debit of a purchase (7 days after the top-up) and a withdrawal from PayPal (6 days),
    // fictional values in the format of the real export
    static final String C24_WITH_PAYPAL = """
            Transaktionstyp,Buchungsdatum,Karteneinsatz,Betrag,Zahlungsempfänger,IBAN,BIC,Verwendungszweck,Beschreibung,Kontonummer,Kontoname,Kategorie,Unterkategorie,Bargeldabhebung
            SEPA-Lastschrift,12.10.2026,,"-49,90 €",PayPal Europe S.a.r.l. et Cie S.C.A,LU280019400644750000,PPLXLUL2,"1000000000001/PP.1234.PP/. Beispiel Shop GmbH, Ihr Einkauf bei Beispiel Shop GmbH",,1000000001,Ausgabenkonto,Freizeit & Unterhaltung,,
            Gutschrift,09.10.2026,,"96,75 €",PayPal Europe S.a.r.l. et Cie S.C.A,LU280019400644750000,PPLXLUL2,PayPal Europe,,1000000001,Ausgabenkonto,,,
            """;

    // R30, decision 95: a PayPal direct debit is named after the merchant, so the category follows the merchant; the
    // purpose of the bank stays in the details
    @Test
    void aPayPalDirectDebitIsNamedAfterTheMerchant() throws Exception {
        String preview = previewJson(mockMvc, C24_WITH_PAYPAL);

        Map<String, Object> debit = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 2)]").getFirst();
        assertThat(debit.get("description")).isEqualTo("Beispiel Shop GmbH · PayPal");
        assertThat(debit.get("counterparty")).isEqualTo("Beispiel Shop GmbH");
        assertThat(debit.get("suggestionKey")).isEqualTo("beispiel shop");
        assertThat(JsonPath.<String>read(debit, "$.details.purpose")).endsWith("Ihr Einkauf bei Beispiel Shop GmbH");
        // Without "Ihr Einkauf bei" the row stays as the bank delivers it
        Map<String, Object> credit = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 3)]").getFirst();
        assertThat(credit.get("counterparty")).isEqualTo("PayPal Europe S.a.r.l. et Cie S.C.A");
    }

    // R27 (c) and the PayPal pair (decision 95): top-up and withdrawal are transfers and turn the stored bank rows into
    // transfers, so only the payment to the merchant counts
    @Test
    void thePayPalTopUpAndWithdrawalTurnTheStoredBankRowsIntoTransfers() throws Exception {
        long freizeit = category(user, "Freizeit");
        commit(mockMvc, previewJson(mockMvc, C24_WITH_PAYPAL), entry -> freizeit, true).andExpect(status().isCreated());

        String preview = previewJson(mockMvc, BankCsvTest.PAYPAL);
        Map<String, Object> topUp = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 5)]").getFirst();
        assertThat(topUp.get("description")).isEqualTo("Aufladung für Beispiel Shop GmbH");
        assertThat(topUp.get("transfer")).isEqualTo(true);
        assertThat(topUp.get("transferCertain")).isEqualTo(true);
        // 33g: the stored debit is named after the merchant
        assertThat(JsonPath.<String>read(topUp, "$.transferPeer.description")).isEqualTo("Beispiel Shop GmbH · PayPal");
        Map<String, Object> withdrawal = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 3)]").getFirst();
        assertThat(withdrawal.get("transferCertain")).isEqualTo(true);
        assertThat(withdrawal.get("transferPeerId")).isNotNull();
        Map<String, Object> card = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 7)]").getFirst();
        assertThat(card.get("transfer")).isEqualTo(true);
        assertThat(card.get("transferPeerId")).isNull();
        Map<String, Object> purchase = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(purchase.get("transfer")).isEqualTo(false);

        commit(mockMvc, preview, entry -> freizeit, true).andExpect(status().isCreated());
        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$[?(@.amount == -49.9 && @.accountName != 'PayPal')].transfer").value(true))
                .andExpect(jsonPath("$[?(@.amount == 96.75 && @.accountName != 'PayPal')].transfer").value(true))
                .andExpect(jsonPath("$[?(@.description == 'Beispiel Shop GmbH')].transfer").value(false));
    }

    // Decision 95 (5): the USD rows are skipped, the euro row of the conversion counts with the name of the payment
    @Test
    void aPayPalPaymentInAnotherCurrencyCountsWithItsEuroConversion() throws Exception {
        String preview = previewJson(mockMvc, BankCsvTest.PAYPAL_USD);

        List<String> reasons = JsonPath.read(preview, "$.entries[?(@.line == 11 || @.line == 12)].reason");
        assertThat(reasons).containsOnly("andere Währung als EUR (USD)");
        Map<String, Object> euro = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 13)]").getFirst();
        assertThat(euro.get("description")).isEqualTo("Example Store Inc");
        assertThat(euro.get("counterparty")).isEqualTo("Example Store Inc");
        assertThat(euro.get("amount")).isEqualTo(-18.4);
        assertThat(euro.get("transfer")).isEqualTo(false);
        Map<String, Object> topUp = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 14)]").getFirst();
        assertThat(topUp.get("description")).isEqualTo("Aufladung für Example Store Inc");
        assertThat(topUp.get("transfer")).isEqualTo(true);
    }

    // --- R30 possible duplicates ---

    @Test
    void aBookingByHandIsAPossibleDuplicate() throws Exception {
        long id = idOf(book(mockMvc, -24, "Kino", "2026-01-15", category(user, "Freizeit")));

        String preview = previewJson(mockMvc, BankCsvTest.N26);

        Map<String, Object> cinema = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(cinema.get("status")).isEqualTo("POSSIBLE_DUPLICATE");
        @SuppressWarnings("unchecked")
        Map<String, Object> duplicateOf = (Map<String, Object>) cinema.get("duplicateOf");
        assertThat(((Number) duplicateOf.get("id")).longValue()).isEqualTo(id);
        assertThat(duplicateOf.get("description")).isEqualTo("Kino");
    }

    // Code review 08.11.2026: a booking by hand that replaces an occurrence (R28) still warns of a duplicate
    @Test
    void aBookingByHandThatReplacesAnOccurrenceIsAPossibleDuplicate() throws Exception {
        long freizeit = category(user, "Freizeit");
        String series = mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Kino-Abo", "amount": -24, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                         "anchorDate": "2025-12-15", "validFrom": "2025-12"}""".formatted(freizeit)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long recurringId = ((Number) JsonPath.read(series, "$.id")).longValue();
        long id = idOf(mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -24, "description": "Kino", "date": "2026-01-15", "categoryId": %d,
                         "replaces": {"recurringId": %d, "date": "2026-01-15"}}""".formatted(freizeit, recurringId)))
                .andExpect(status().isCreated()));

        String preview = previewJson(mockMvc, BankCsvTest.N26);

        Map<String, Object> cinema = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 4)]").getFirst();
        assertThat(cinema.get("status")).isEqualTo("POSSIBLE_DUPLICATE");
        @SuppressWarnings("unchecked")
        Map<String, Object> duplicateOf = (Map<String, Object>) cinema.get("duplicateOf");
        assertThat(((Number) duplicateOf.get("id")).longValue()).isEqualTo(id);
        assertThat(cinema.get("transfer")).isEqualTo(false);
    }

    // --- R31 monthly series ---

    @Test
    void suggestsAMonthlySeriesAndItsRowsReplaceTheOccurrencesOnceItExists() throws Exception {
        String file = """
                "Booking Date","Value Date","Partner Name","Partner Iban",Type,"Payment Reference","Account Name","Amount (EUR)"
                2026-08-01,2026-08-01,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
                2026-08-31,2026-08-31,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
                2026-10-01,2026-10-01,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
                2026-11-02,2026-11-02,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
                2026-11-03,2026-11-03,"Kino Nord",,Presentment,,Hauptkonto,-12.00
                """;
        String preview = previewJson(mockMvc, file);
        assertThat(JsonPath.<List<Integer>>read(preview, "$.series[0].lines")).containsExactly(2, 3, 4, 5);
        assertThat(JsonPath.<String>read(preview, "$.series[0].startDate")).isEqualTo("2026-08-01");
        assertThat(JsonPath.<String>read(preview, "$.series[0].description")).isEqualTo("Firma Beispiel · Lohn");
        assertThat(JsonPath.<String>read(preview, "$.series[0].source")).isEqualTo("N26:Hauptkonto");
        // Issue #119: the median amount and the range of the rows
        assertThat(JsonPath.<Double>read(preview, "$.series[0].amount")).isEqualTo(2500.0);
        assertThat(JsonPath.<Double>read(preview, "$.series[0].lowest")).isEqualTo(2500.0);
        assertThat(JsonPath.<Double>read(preview, "$.series[0].highest")).isEqualTo(2500.0);
        assertThat(JsonPath.<List<Object>>read(preview, "$.series")).hasSize(1);

        mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Firma Beispiel · Lohn", "amount": 2500, "categoryId": %d, "rhythmUnit": "MONTH",
                         "rhythmCount": 1, "anchorDate": "2026-08-01", "validFrom": "2026-08"}"""
                        .formatted(category(user, "Gehalt/Lohn (netto)"))))
                .andExpect(status().isCreated());

        String again = previewJson(mockMvc, file);
        assertThat(JsonPath.<List<Object>>read(again, "$.series")).isEmpty();
        assertThat(JsonPath.<List<String>>read(again, "$.entries[?(@.line < 6)].replaces.date"))
                .containsExactly("2026-08-01", "2026-09-01", "2026-10-01", "2026-11-01");
    }

    // P6, AP 27g: a row that fulfils a term with an automatic entry replaces it; the result lists the automatic entries
    // of the account within the dates of the file that the file does not contain
    @Test
    void replacesAutomaticEntriesAndReportsTheMissingOnes() throws Exception {
        java.time.LocalDate today = java.time.LocalDate.now(clock);
        long account = idOf(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"N26 Hauptkonto\"}")).andExpect(status().isCreated()));
        long strom = autoItem("Stromanbieter Nord", "-50", account, today);
        autoItem("Fitnessstudio", "-20", account, today);
        mockMvc.perform(get("/api/transactions").param("from", today.toString()).param("to", today.toString()))
                .andExpect(jsonPath("$", hasSize(2)));

        String file = """
                "Booking Date","Value Date","Partner Name","Partner Iban",Type,"Payment Reference","Account Name","Amount (EUR)"
                %s,%s,"Stromanbieter Nord",,"Direct Debit","Abschlag",Hauptkonto,-52.00
                """.formatted(today, today);
        String preview = previewJson(mockMvc, file);
        Map<String, Object> row = JsonPath.<List<Map<String, Object>>>read(preview, "$.entries[?(@.line == 2)]").getFirst();
        assertThat(row.get("status")).isEqualTo("NEW");
        @SuppressWarnings("unchecked")
        Map<String, Object> replaces = (Map<String, Object>) row.get("replaces");
        assertThat(replaces.get("autoEntryId")).isNotNull();
        assertThat(((Number) replaces.get("recurringId")).longValue()).isEqualTo(strom);

        String body = """
                {"profile": "%s", "sources": [{"key": "%s", "accountId": %d}], "rows": [{"fingerprint": "%s",
                 "source": "%s", "date": "%s", "amount": -52.00, "description": "%s", "categoryId": %d,
                 "transfer": false, "replaces": {"recurringId": %d, "date": "%s"}}]}""".formatted(
                JsonPath.read(preview, "$.profile"), row.get("source"), account, row.get("fingerprint"), row.get("source"),
                today, row.get("description"), category(user, "Nebenkosten"), strom, today);
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.replacedAuto").value(1))
                .andExpect(jsonPath("$.missingAuto", hasSize(1)))
                .andExpect(jsonPath("$.missingAuto[0].description").value("Fitnessstudio"));

        mockMvc.perform(get("/api/transactions").param("from", today.toString()).param("to", today.toString()))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.amount == -52.0)].auto").value(false))
                .andExpect(jsonPath("$[?(@.amount == -52.0)].fix").value(true))
                .andExpect(jsonPath("$[?(@.amount == -50.0)]", hasSize(0)));
    }

    // Ticket #142 (decision 78): the purpose counts for the shared word, the salary may come at the end of the previous
    // month, and a fixed cost with the same amount needs no shared word
    @Test
    void findsTheTermsByThePurposeTheEarlySalaryAndTheSameAmount() throws Exception {
        mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Gehalt", "amount": 2500, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                         "anchorDate": "2026-10-01", "validFrom": "2026-10"}"""
                        .formatted(category(user, "Gehalt/Lohn (netto)"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Handy", "amount": -24.99, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                         "anchorDate": "2026-10-10", "validFrom": "2026-10"}""".formatted(category(user, "Nebenkosten"))))
                .andExpect(status().isCreated());

        String file = """
                "Booking Date","Value Date","Partner Name","Partner Iban",Type,"Payment Reference","Account Name","Amount (EUR)"
                2026-10-27,2026-10-27,"Firma Beispiel",,"Credit Transfer","Lohn/Gehalt 11/2026",Hauptkonto,2480.00
                2026-10-12,2026-10-12,"Mobilfunk Nord",,"Direct Debit","Kundennr 4711",Hauptkonto,-24.99
                """;
        String preview = previewJson(mockMvc, file);

        assertThat(JsonPath.<List<String>>read(preview, "$.entries[?(@.line == 2)].replaces.date"))
                .containsExactly("2026-11-01");
        assertThat(JsonPath.<List<String>>read(preview, "$.entries[?(@.line == 3)].replaces.date"))
                .containsExactly("2026-10-10");
    }

    private long autoItem(String name, String amount, long account, java.time.LocalDate anchor) throws Exception {
        return idOf(mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "%s", "amount": %s, "categoryId": %d, "accountId": %d, "rhythmUnit": "MONTH",
                         "rhythmCount": 1, "anchorDate": "%s", "entryMode": "AUTO", "validFrom": "%s"}"""
                        .formatted(name, amount, category(user, "Nebenkosten"), account, anchor,
                                java.time.YearMonth.from(anchor))))
                .andExpect(status().isCreated()));
    }

    private static final String SALARIES = """
            "Booking Date","Value Date","Partner Name","Partner Iban",Type,"Payment Reference","Account Name","Amount (EUR)"
            2026-08-01,2026-08-01,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
            2026-08-31,2026-08-31,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
            2026-10-01,2026-10-01,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
            2026-11-02,2026-11-02,"Firma Beispiel",,"Credit Transfer","Lohn",Hauptkonto,2500.00
            """;

    // Code review 08.11.2026: a suggested series is created only with the import, its rows replace its occurrences
    @Test
    void createsTheSeriesWithTheImportAndUndoesBoth() throws Exception {
        long salary = category(user, "Gehalt/Lohn (netto)");
        String preview = previewJson(mockMvc, SALARIES);
        String body = withSeries(commitBody(preview, entry -> salary, true), "2026-08-01", salary, "N26:Hauptkonto");

        String result = mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(4))
                .andReturn().getResponse().getContentAsString();
        long batch = ((Number) JsonPath.read(result, "$.batch.id")).longValue();

        mockMvc.perform(get("/api/plan").param("month", "2026-09"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].name").value("Firma Beispiel · Lohn"))
                .andExpect(jsonPath("$.items[0].accountName").value("N26 Hauptkonto"))
                .andExpect(jsonPath("$.items[0].entryMode").value("TICK"));
        // Every occurrence is replaced: September counts the salary of 31 August once, as recurring
        mockMvc.perform(get("/api/dashboard").param("month", "2026-09"))
                .andExpect(jsonPath("$.incomeTotal").value(0.00));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-08"))
                .andExpect(jsonPath("$.incomeTotal").value(5000.00));
        // A later file meets the new series (R28) and suggests no other
        String again = previewJson(mockMvc, SALARIES
                + "2026-12-01,2026-12-01,\"Firma Beispiel\",,\"Credit Transfer\",\"Lohn\",Hauptkonto,2500.00\n");
        assertThat(JsonPath.<List<Object>>read(again, "$.series")).isEmpty();
        assertThat(JsonPath.<List<String>>read(again, "$.entries[?(@.status == 'NEW')].replaces.date"))
                .containsExactly("2026-12-01");

        mockMvc.perform(delete("/api/imports/{id}", batch)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/plan").param("month", "2026-09")).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-08")).andExpect(jsonPath("$.incomeTotal").value(0.00));
    }

    // Decision 106: in stage 1 a series is stored without rows, as an item the user enters himself (decision 89)
    @Test
    void inStageOneASeriesIsStoredWithoutRowsAsSelfEntered() throws Exception {
        mockMvc.perform(put("/api/account/stage").contentType(MediaType.APPLICATION_JSON).content("{\"stage\": 1}"))
                .andExpect(status().isOk());
        long salary = category(user, "Gehalt/Lohn (netto)");
        String body = """
                {"profile":"N26","sources":[{"key":"N26:Hauptkonto","newAccountName":"N26 Hauptkonto"}],
                "series":[{"startDate":"2026-08-01","amount":2500,"description":"Firma Beispiel · Lohn","categoryId":%d,"source":"N26:Hauptkonto"}],
                "rows":[]}""".formatted(salary);

        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(0));
        mockMvc.perform(get("/api/plan").param("month", "2026-09"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].name").value("Firma Beispiel · Lohn"))
                .andExpect(jsonPath("$.items[0].accountName").value("N26 Hauptkonto"))
                .andExpect(jsonPath("$.items[0].entryMode").value("MANUAL"));
        // Nothing was booked, so there is no import to undo
        mockMvc.perform(get("/api/imports")).andExpect(jsonPath("$", hasSize(0)));
    }

    // Decision 106: a series without a row of the import is created too and undone with the import
    @Test
    void aSeriesWithoutARowOfTheImportIsCreatedAndUndoneWithIt() throws Exception {
        long salary = category(user, "Gehalt/Lohn (netto)");
        String preview = previewJson(mockMvc, SALARIES);
        String series = """
                "series":[{"startDate":"2026-08-01","amount":2500,"description":"Firma Beispiel · Lohn","categoryId":%d,"source":"N26:Hauptkonto"}],"""
                .formatted(salary);
        String body = commitBody(preview, entry -> salary, true).replace("\"rows\":[", series + "\"rows\":[");

        String result = mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(4))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/plan").param("month", "2026-09"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].entryMode").value("TICK"));

        long batch = ((Number) JsonPath.read(result, "$.batch.id")).longValue();
        mockMvc.perform(delete("/api/imports/{id}", batch)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/plan").param("month", "2026-09")).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void aRowFarFromEveryOccurrenceStoresNothing() throws Exception {
        long salary = category(user, "Gehalt/Lohn (netto)");
        String preview = previewJson(mockMvc, SALARIES);
        String body = withSeries(commitBody(preview, entry -> salary, true), "2026-08-15", salary, "N26:Hauptkonto");

        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows[0].series"));
        mockMvc.perform(get("/api/plan").param("month", "2026-09")).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/imports")).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/bank-accounts")).andExpect(jsonPath("$", hasSize(1)));
    }

    // Every row of the body belongs to one new monthly series
    private static String withSeries(String body, String startDate, long categoryId, String source) {
        String series = """
                "series":[{"startDate":"%s","amount":2500,"description":"Firma Beispiel · Lohn","categoryId":%d,"source":"%s"}],"""
                .formatted(startDate, categoryId, source);
        return body.replace("\"rows\":[", series + "\"rows\":[").replace("\"transfer\":false}", "\"transfer\":false,\"series\":0}");
    }

    // --- Saving in the import (decision 67) ---

    private static final String SAVINGS_IBAN = "DE02120300000000202051";

    private static final String SAVING_PLAN = """
            "Booking Date","Value Date","Partner Name","Partner Iban",Type,"Payment Reference","Account Name","Amount (EUR)"
            2026-08-03,2026-08-03,"Person A","DE02120300000000202051","Outgoing Transfer","Sparplan",Hauptkonto,-200.00
            2026-09-03,2026-09-03,"Person A","DE02120300000000202051","Outgoing Transfer","Sparplan",Hauptkonto,-200.00
            2026-10-03,2026-10-03,"Person A","DE02120300000000202051","Outgoing Transfer","Sparplan",Hauptkonto,-200.00
            """;

    private void savingsAccount() throws Exception {
        mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Tagesgeld", "iban": "%s", "role": "SAVINGS"}""".formatted(SAVINGS_IBAN)))
                .andExpect(status().isCreated());
    }

    // The rows of the body are saving, and with series the body creates one saving series of all of them
    private static String asSaving(String body, boolean series) {
        String saving = body.replace("\"transfer\":true}", "\"transfer\":true,\"saving\":true" + (series ? ",\"series\":0}" : "}"));
        return !series ? saving : saving.replace("\"rows\":[", """
                "series":[{"startDate":"2026-08-03","amount":-200,"description":"Person A · Sparplan","source":"N26:Hauptkonto","saving":true}],"rows":[""");
    }

    @Test
    void aTransferToASavingsAccountIsSuggestedAsSavingWithASavingSeries() throws Exception {
        savingsAccount();

        String preview = previewJson(mockMvc, SAVING_PLAN);

        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].transfer")).containsOnly(true);
        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].saving")).containsOnly(true);
        assertThat(JsonPath.<List<Object>>read(preview, "$.series")).hasSize(1);
        assertThat(JsonPath.<Boolean>read(preview, "$.series[0].saving")).isTrue();
        assertThat(JsonPath.<Object>read(preview, "$.series[0].categoryId")).isNull();
    }

    // E40: the preview preselects the direction from the own account; a chosen direction is stored with the row
    @Test
    void theDirectionOfASavingRowIsPreselectedAndStoredAsChosen() throws Exception {
        savingsAccount();
        String preview = previewJson(mockMvc, SAVING_PLAN);
        // An outflow from the everyday account is Sparen
        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].withdrawal")).containsOnly(false);

        String body = commitBody(preview, entry -> null, true)
                .replace("\"transfer\":true}", "\"transfer\":true,\"saving\":true,\"withdrawal\":true}");
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/dashboard").param("month", "2026-09"))
                .andExpect(jsonPath("$.saving.actual").value(-200.0));
    }

    // R95: the row that brings back what a goal on the savings account paid is no Entsparen and settles the hint; undoing
    // the import asks again
    @Test
    void anImportedTransferOverTheOpenSumSettlesTheRefund() throws Exception {
        savingsAccount();
        commit(mockMvc, previewJson(mockMvc, SAVING_PLAN), entry -> null, true).andExpect(status().isCreated());
        String accounts = mockMvc.perform(get("/api/bank-accounts")).andReturn().getResponse().getContentAsString();
        int savings = JsonPath.<List<Integer>>read(accounts, "$[?(@.name == 'Tagesgeld')].id").get(0);
        int main = JsonPath.<List<Integer>>read(accounts, "$[?(@.name != 'Tagesgeld' && @.defaultAccount == false)].id").get(0);
        java.time.LocalDate today = java.time.LocalDate.now(clock);
        long goal = idOf(mockMvc.perform(post("/api/saving-goals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Urlaub\", \"accountId\": %d, \"opening\": 500}".formatted(savings))));
        long category = JsonPath.<Number>read(mockMvc.perform(get("/api/categories")).andReturn().getResponse()
                .getContentAsString(), "$[0].id").longValue();
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -480, "description": "Flug", "date": "%s", "categoryId": %d, "accountId": %d,
                         "savingGoalId": %d}""".formatted(today, category, main, goal)))
                .andExpect(status().isCreated());
        refund(480.0);

        String preview = previewJson(mockMvc, SAVING_PLAN.lines().findFirst().orElseThrow()
                + "\n%s,%s,\"Person A\",\"%s\",\"Incoming Transfer\",\"Umbuchung\",Hauptkonto,480.00\n"
                        .formatted(today, today, SAVINGS_IBAN));
        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].transfer")).containsExactly(true);
        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].saving")).containsExactly(false);
        String done = commit(mockMvc, preview, entry -> null, true).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        refund(null);

        mockMvc.perform(delete("/api/imports/{id}", JsonPath.<Integer>read(done, "$.batch.id")))
                .andExpect(status().is2xxSuccessful());
        refund(480.0);
    }

    // R95, decision 186: the same for the transfer of an assigned leftover to the account of its goal
    @Test
    void anImportedTransferOverTheLeftoverSettlesIt() throws Exception {
        savingsAccount();
        commit(mockMvc, previewJson(mockMvc, SAVING_PLAN), entry -> null, true).andExpect(status().isCreated());
        String accounts = mockMvc.perform(get("/api/bank-accounts")).andReturn().getResponse().getContentAsString();
        int savings = JsonPath.<List<Integer>>read(accounts, "$[?(@.name == 'Tagesgeld')].id").get(0);
        int main = JsonPath.<List<Integer>>read(accounts, "$[?(@.name != 'Tagesgeld' && @.defaultAccount == false)].id").get(0);
        // The account of the file is the default one, where a leftover lies
        mockMvc.perform(post("/api/bank-accounts/{id}/merge",
                        JsonPath.<List<Integer>>read(accounts, "$[?(@.defaultAccount == true)].id").get(0))
                .contentType(MediaType.APPLICATION_JSON).content("{\"targetId\": %d}".formatted(main)))
                .andExpect(status().is2xxSuccessful());
        java.time.LocalDate today = java.time.LocalDate.now(clock);
        java.time.YearMonth last = java.time.YearMonth.from(today).minusMonths(1);
        long goal = idOf(mockMvc.perform(post("/api/saving-goals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(savings))));
        long category = JsonPath.<Number>read(mockMvc.perform(get("/api/categories")).andReturn().getResponse()
                .getContentAsString(), "$[0].id").longValue();
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": 480, "description": "Gehalt", "date": "%s", "categoryId": %d, "accountId": %d}"""
                        .formatted(last.atDay(1), category, main))).andExpect(status().isCreated());
        mockMvc.perform(post("/api/month-closings/" + last).contentType(MediaType.APPLICATION_JSON)
                .content("{\"savingGoalId\": %d}".formatted(goal))).andExpect(status().isOk());
        assertThat(toMove()).containsExactly(480.0);

        String preview = previewJson(mockMvc, SAVING_PLAN.lines().findFirst().orElseThrow()
                + "\n%s,%s,\"Person A\",\"%s\",\"Outgoing Transfer\",\"Umbuchung\",Hauptkonto,-480.00\n"
                        .formatted(today, today, SAVINGS_IBAN));
        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].saving")).containsExactly(false);
        commit(mockMvc, preview, entry -> null, true).andExpect(status().isCreated());
        assertThat(toMove()).isEmpty();
    }

    private List<Double> toMove() throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/pots/accounts")).andReturn().getResponse().getContentAsString(),
                "$[*].toMove.amount");
    }

    private void refund(Double amount) throws Exception {
        String accounts = mockMvc.perform(get("/api/pots/accounts")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Object>>read(accounts, "$[*].refund.amount"))
                .isEqualTo(amount == null ? List.of() : List.of(amount));
    }

    @Test
    void aTransferBetweenEverydayAccountsIsNoSavingAndNoSeries() throws Exception {
        mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Zweitkonto", "iban": "%s"}""".formatted(SAVINGS_IBAN)))
                .andExpect(status().isCreated());

        String preview = previewJson(mockMvc, SAVING_PLAN);

        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].transfer")).containsOnly(true);
        assertThat(JsonPath.<List<Boolean>>read(preview, "$.entries[*].saving")).containsOnly(false);
        assertThat(JsonPath.<List<Object>>read(preview, "$.series")).isEmpty();
    }

    @Test
    void createsASavingItemWhoseRowsAreSavingAndALaterFileFulfilsIt() throws Exception {
        savingsAccount();
        String body = asSaving(commitBody(previewJson(mockMvc, SAVING_PLAN), entry -> null, true), true);

        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(3));

        mockMvc.perform(get("/api/plan").param("month", "2026-09"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].saving").value(true))
                .andExpect(jsonPath("$.items[0].categoryId").isEmpty())
                .andExpect(jsonPath("$.items[0].entryMode").value("TICK"))
                .andExpect(jsonPath("$.items[0].group").value("SAVING"));
        mockMvc.perform(get("/api/transactions").param("month", "2026-09"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].saving").value(true))
                .andExpect(jsonPath("$[0].transfer").value(true));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-09"))
                .andExpect(jsonPath("$.saving.lines[0].amount").value(200.00))
                .andExpect(jsonPath("$.saving.actual").value(200.00));

        // The next month meets the saving item by its word and suggests no series
        String again = previewJson(mockMvc, SAVING_PLAN
                + "2026-11-03,2026-11-03,\"Person A\",\"DE02120300000000202051\",\"Outgoing Transfer\",\"Sparplan\",Hauptkonto,-200.00\n");
        assertThat(JsonPath.<List<Object>>read(again, "$.series")).isEmpty();
        assertThat(JsonPath.<List<String>>read(again, "$.entries[?(@.status == 'NEW')].replaces.date"))
                .containsExactly("2026-11-03");
        assertThat(JsonPath.<List<Boolean>>read(again, "$.entries[?(@.status == 'NEW')].saving")).containsExactly(true);
        assertThat(JsonPath.<List<Object>>read(again, "$.entries[?(@.status == 'NEW')].replaces.categoryId"))
                .containsExactly((Object) null);
    }

    @Test
    void anExpenseRowCanBeSavingButNotWithACategory() throws Exception {
        long freizeit = category(user, "Freizeit");
        String preview = previewJson(mockMvc, BankCsvTest.N26);
        String saving = commitBody(preview, entry -> null, true)
                .replace("\"categoryId\":null,\"transfer\":false", "\"categoryId\":null,\"transfer\":false,\"saving\":true");
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(saving))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$[*].saving", everyItem(org.hamcrest.Matchers.is(true))));

        String withCategory = commitBody(previewJson(mockMvc, SALARIES), entry -> freizeit, true)
                .replaceFirst("\"transfer\":false", "\"transfer\":false,\"saving\":true");
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(withCategory))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows[0].categoryId"));
    }

    @Test
    void theRowsOfASavingSeriesMustBeSavingAndAPlainTransferBelongsToNoSeries() throws Exception {
        savingsAccount();
        String preview = previewJson(mockMvc, SAVING_PLAN);
        String plainTransfer = asSaving(commitBody(preview, entry -> null, true), true).replace(",\"saving\":true,\"series\"", ",\"series\"");
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(plainTransfer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows[0].series"));

        String withCategory = asSaving(commitBody(preview, entry -> null, true), true)
                .replace("\"saving\":true}]", "\"saving\":true,\"categoryId\":" + category(user, "Freizeit") + "}]");
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(withCategory))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("series[0].categoryId"));
        mockMvc.perform(get("/api/plan").param("month", "2026-09")).andExpect(jsonPath("$.items", hasSize(0)));
    }

    // --- US34 ---

    @Test
    void listsAndUndoesAnImport() throws Exception {
        long freizeit = category(user, "Freizeit");
        String result = commit(mockMvc, previewJson(mockMvc, BankCsvTest.N26), entry -> freizeit, true)
                .andReturn().getResponse().getContentAsString();
        long batch = ((Number) JsonPath.read(result, "$.batch.id")).longValue();

        mockMvc.perform(get("/api/imports"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(batch))
                .andExpect(jsonPath("$[0].profileLabel").value("N26"))
                .andExpect(jsonPath("$[0].count").value(3));
        other.perform(get("/api/imports")).andExpect(jsonPath("$", hasSize(0)));
        other.perform(delete("/api/imports/{id}", batch)).andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/imports/{id}", batch)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/imports")).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/transactions").param("month", "2026-01")).andExpect(jsonPath("$", hasSize(0)));
        // Afterwards the rows are new again
        assertThat(JsonPath.<Integer>read(previewJson(mockMvc, BankCsvTest.N26), "$.newRows")).isEqualTo(3);
    }

    // --- R15 ---

    @Test
    void anotherUsersAccountCategoryOrCounterpartIsInvalid() throws Exception {
        long othersAccount = ((Number) JsonPath.read(other.perform(get("/api/bank-accounts")).andReturn().getResponse()
                .getContentAsString(), "$[0].id")).longValue();
        long othersBooking = idOf(book(other, -500, "Fremd", "2026-01-03", category(otherUser, "Wohnen")));
        String preview = previewJson(mockMvc, BankCsvTest.N26);

        String withForeignAccount = commitBody(preview, entry -> category(user, "Freizeit"), true)
                .replace("\"newAccountName\":\"N26 Hauptkonto\"", "\"accountId\":" + othersAccount);
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(withForeignAccount))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sources[0].accountId"));
        commit(mockMvc, preview, entry -> category(otherUser, "Freizeit"), true)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows[0].categoryId"));
        String withForeignPeer = commitBody(preview, entry -> null, true)
                .replaceFirst("\"categoryId\":null,\"transfer\":false", "\"categoryId\":null,\"transfer\":true,\"transferPeerId\":" + othersBooking);
        mockMvc.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON).content(withForeignPeer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows[0].transferPeerId"));
        other.perform(get("/api/transactions").param("month", "2026-01"))
                .andExpect(jsonPath("$[0].transfer").value(false));
    }

    // --- helpers ---

    private ResultActions preview(MockMvc client, String file) throws Exception {
        return client.perform(multipart("/api/imports/preview")
                .file(new MockMultipartFile("file", "export.csv", "text/csv", file.getBytes(StandardCharsets.UTF_8))));
    }

    private String previewJson(MockMvc client, String file) throws Exception {
        return preview(client, file).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions commit(MockMvc client, String preview, Function<Map<String, Object>, Long> category,
            boolean mapSources) throws Exception {
        return client.perform(post("/api/imports").contentType(MediaType.APPLICATION_JSON)
                .content(commitBody(preview, category, mapSources)));
    }

    // Every new row; a suggested transfer stays a transfer, every other row gets the category of the function
    private static String commitBody(String preview, Function<Map<String, Object>, Long> category, boolean mapSources) {
        List<Map<String, Object>> sources = JsonPath.read(preview, "$.sources");
        List<String> mappings = new ArrayList<>();
        if (mapSources) {
            for (Map<String, Object> source : sources) {
                Object accountId = source.get("accountId");
                mappings.add(accountId != null
                        ? "{\"key\":%s,\"accountId\":%s}".formatted(quote(source.get("key")), accountId)
                        : "{\"key\":%s,\"newAccountName\":%s}".formatted(quote(source.get("key")),
                                quote(source.get("suggestedName"))));
            }
        }
        List<String> rows = new ArrayList<>();
        List<Map<String, Object>> entries = JsonPath.read(preview, "$.entries[?(@.status == 'NEW' || @.status == 'POSSIBLE_DUPLICATE')]");
        Map<Object, Object> fingerprintByLine = new java.util.HashMap<>();
        entries.forEach(entry -> fingerprintByLine.put(entry.get("line"), entry.get("fingerprint")));
        for (Map<String, Object> entry : entries) {
            boolean transfer = Boolean.TRUE.equals(entry.get("transfer"));
            Long categoryId = transfer ? null : category.apply(entry);
            // Ticket #238: like the page, the IBAN of the other side and the counterpart in the same file
            @SuppressWarnings("unchecked")
            Map<String, Object> details = (Map<String, Object>) entry.get("details");
            @SuppressWarnings("unchecked")
            Map<String, Object> peer = (Map<String, Object>) entry.get("transferPeer");
            Object peerFingerprint = transfer && peer != null ? fingerprintByLine.get(peer.get("line")) : null;
            rows.add(("{\"fingerprint\":%s,\"source\":%s,\"date\":%s,\"amount\":%s,\"description\":%s,"
                    + "\"counterparty\":%s,\"bankCategory\":%s,\"counterpartyIban\":%s,"
                    + "\"transferPeerFingerprint\":%s,\"categoryId\":%s,\"transfer\":%s%s}").formatted(
                    quote(entry.get("fingerprint")), quote(entry.get("source")), quote(entry.get("date")),
                    entry.get("amount"), quote(entry.get("description")), quote(entry.get("counterparty")),
                    quote(entry.get("bankCategory")), quote(details == null ? null : details.get("counterpartyIban")),
                    quote(peerFingerprint), categoryId, transfer,
                    entry.get("transferPeerId") == null ? "" : ",\"transferPeerId\":" + entry.get("transferPeerId")));
        }
        return "{\"profile\":%s,\"sources\":[%s],\"rows\":[%s]}".formatted(
                quote(JsonPath.read(preview, "$.profile")), String.join(",", mappings), String.join(",", rows));
    }

    private static String quote(Object value) {
        return value == null ? "null" : "\"" + value.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private ResultActions book(MockMvc client, double amount, String description, String date, long categoryId)
            throws Exception {
        return client.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": %s, "description": "%s", "date": "%s", "categoryId": %d}"""
                        .formatted(amount, description, date, categoryId)))
                .andExpect(status().isCreated());
    }

    // A transfer booked by hand (R27), on the default account when accountId is null
    private ResultActions bookTransfer(MockMvc client, double amount, String description, String date, Long accountId)
            throws Exception {
        return client.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": %s, "description": "%s", "date": "%s", "transfer": true%s}"""
                        .formatted(amount, description, date, accountId == null ? "" : ", \"accountId\": " + accountId)))
                .andExpect(status().isCreated());
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private long category(User owner, String name) {
        return categoryRepository.findAllByOwner(owner).stream()
                .filter(c -> c.getName().equals(name))
                .map(Category::getId)
                .findFirst()
                .orElseThrow();
    }
}
