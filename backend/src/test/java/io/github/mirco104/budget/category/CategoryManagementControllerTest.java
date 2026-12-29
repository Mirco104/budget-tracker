package io.github.mirco104.budget.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** US10: create, rename, reorder, archive and delete categories. */
@SpringBootTest
@Transactional
class CategoryManagementControllerTest {

    private static final String MONTH = "2026-10";
    private static final String IN_USE =
            "Es gibt Einträge unter dieser Kategorie. Die Kategorie kann nur archiviert werden.";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void signIn() {
        user = TestUsers.create(userService, "person-b@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
    }

    @Autowired
    private CategoryRepository categoryRepository;

    // --- POST /api/categories ---

    // Decision 38: a new category takes its alphabetical place
    @Test
    void createsCategoryAtItsAlphabeticalPlaceWithTrimmedName() throws Exception {
        var result = postCategory("{\"name\": \"  Haustier  \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Haustier"))
                .andExpect(jsonPath("$.sortOrder").doesNotExist())
                .andExpect(jsonPath("$.archived").value(false));
        int id = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
        result.andExpect(header().string("Location", endsWith("/api/categories/" + id)));

        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$", hasSize(27)))
                .andExpect(jsonPath("$[7].name").value("Handy"))
                .andExpect(jsonPath("$[8].name").value("Haustier"));
    }

    // Umlauts sort like their base letter and case does not matter (German collation)
    @Test
    void sortsUmlautsAndLowerCaseLikeGerman() throws Exception {
        postCategory("{\"name\": \"ärztliche Kosten\"}").andExpect(status().isCreated());
        postCategory("{\"name\": \"Zoo\"}").andExpect(status().isCreated());
        postCategory("{\"name\": \"bücher\"}").andExpect(status().isCreated());

        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$[0].name").value("Abos"))
                .andExpect(jsonPath("$[1].name").value("ärztliche Kosten"))
                .andExpect(jsonPath("$[2].name").value("Bildung"))
                .andExpect(jsonPath("$[3].name").value("bücher"))
                .andExpect(jsonPath("$[4].name").value("Einnahmen Selbstständigkeit"))
                .andExpect(jsonPath("$[28].name").value("Zoo"));
    }

    @Test
    void rejectsBlankName() throws Exception {
        postCategory("{\"name\": \"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Der Name ist Pflicht."));
    }

    @Test
    void rejectsNameLongerThan50Characters() throws Exception {
        postCategory("{\"name\": \"" + "x".repeat(51) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Der Name darf höchstens 50 Zeichen haben."));
        postCategory("{\"name\": \"" + "x".repeat(50) + "\"}").andExpect(status().isCreated());
    }

    // Decision 142: the existing category is used and stays as it is, whatever name spelling or icon comes with it
    @Test
    void usesTheExistingCategoryOfThatNameIgnoringCaseAndBlanks() throws Exception {
        Category wohnen = category("Wohnen");

        postCategory("{\"name\": \"  wohnen \", \"icon\": \"car\"}")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.id").value(wohnen.getId()))
                .andExpect(jsonPath("$.name").value("Wohnen"))
                .andExpect(jsonPath("$.icon").value("home"));

        mockMvc.perform(get("/api/categories")).andExpect(jsonPath("$", hasSize(26)));
    }

    // Decision 142: a pasted name can end with a non-breaking space (U+00A0, U+202F)
    @Test
    void ignoresUnicodeBlanksAtTheEndsOfAName() throws Exception {
        postCategory("{\"name\": \"\\u00a0Wohnen\\u202f \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(category("Wohnen").getId()));
        postCategory("{\"name\": \"\\u00a0Bad\\u00a0Homburg\\u00a0\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Bad\u00a0Homburg"));
        postCategory("{\"name\": \"\\u00a0\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Der Name ist Pflicht."));
        putCategory(category("Urlaub").getId(), "Reisen\\u00a0", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Reisen"));
        putCategory(category("Freizeit").getId(), "Wohnen\\u00a0", false).andExpect(status().isConflict());
    }

    // Decision 142: like "Wiederherstellen" in the settings
    @Test
    void reactivatesAnArchivedCategoryOfThatName() throws Exception {
        Category urlaub = category("Urlaub");
        putCategory(urlaub.getId(), "Urlaub", true).andExpect(status().isOk());

        postCategory("{\"name\": \"urlaub\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(urlaub.getId()))
                .andExpect(jsonPath("$.name").value("Urlaub"))
                .andExpect(jsonPath("$.archived").value(false));
    }

    // R24: the response of an existing category tells the truth about its entries
    @Test
    void theExistingCategoryKeepsIncomeOnly() throws Exception {
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": 100, "description": "Aushilfe", "date": "2026-10-01", "categoryId": %d}
                        """.formatted(category("Nebenjob").getId())))
                .andExpect(status().isCreated());

        postCategory("{\"name\": \"Nebenjob\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incomeOnly").value(true));
    }

    // R15: another user's category of that name is neither used nor changed
    @Test
    void doesNotUseAnotherUsersCategoryOfThatName() throws Exception {
        User other = TestUsers.create(userService, "person-c@example.test");
        Category foreign = categoryRepository.save(new Category(other, "Haustier", 500, "heart"));
        foreign.setArchived(true);

        postCategory("{\"name\": \"Haustier\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.not(foreign.getId().intValue())))
                .andExpect(jsonPath("$.icon").value("tag"));
        assertThat(foreign.isArchived()).isTrue();
    }

    // --- PUT /api/categories/{id} ---

    @Test
    void renamesCategory() throws Exception {
        Category category = category("Urlaub");

        putCategory(category.getId(), "Reisen", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Reisen"));
    }

    @Test
    void keepsOwnNameWithDifferentCase() throws Exception {
        Category category = category("Urlaub");

        putCategory(category.getId(), "URLAUB", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("URLAUB"));
    }

    @Test
    void rejectsRenameToExistingName() throws Exception {
        Category category = category("Urlaub");

        putCategory(category.getId(), "Freizeit", false)
                .andExpect(status().isConflict());
    }

    // Decision 38: there is no own order any more; a renamed category moves to its alphabetical place
    @Test
    void movesARenamedCategoryToItsAlphabeticalPlace() throws Exception {
        Category wohnen = category("Wohnen");

        putCategory(wohnen.getId(), "Abfall", false).andExpect(status().isOk());

        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$[0].name").value("Abfall"))
                .andExpect(jsonPath("$[3].name").value("Abos"));
    }

    // Older clients still send a sortOrder; it is ignored
    @Test
    void ignoresASortOrderInTheRequest() throws Exception {
        Category wohnen = category("Wohnen");

        putCategory(wohnen.getId(), "{\"name\": \"Wohnen\", \"sortOrder\": 10, \"archived\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sortOrder").doesNotExist());

        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$[0].name").value("Abos"))
                .andExpect(jsonPath("$[23].name").value("Wohnen"));
    }

    @Test
    void archivesAndReactivatesCategory() throws Exception {
        Category category = category("Kredite");

        putCategory(category.getId(), "Kredite", true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true));
        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$[?(@.name == 'Kredite')].archived", contains(true)));

        putCategory(category.getId(), "Kredite", false)
                .andExpect(jsonPath("$.archived").value(false));
    }

    @Test
    void rejectsIncompleteUpdate() throws Exception {
        mockMvc.perform(put("/api/categories/{id}", category("Kredite").getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Kredite\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returns404WhenUpdatingUnknownCategory() throws Exception {
        putCategory(999_999L, "Neu", false)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Kategorie 999999 wurde nicht gefunden."));
    }

    // Past months keep showing an archived category (US10)
    @Test
    void dashboardStillShowsArchivedCategoryInPastMonths() throws Exception {
        Category category = category("Geschenke");
        postTransaction(category.getId(), "2026-09-10").andExpect(status().isCreated());

        putCategory(category.getId(), "Geschenke", true).andExpect(status().isOk());

        mockMvc.perform(get("/api/dashboard").param("month", "2026-09"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[?(@.name == 'Geschenke')].actual", contains(20.00)));
    }

    // --- Icons (US28) ---

    @Test
    void newCategoryWithoutIconGetsTag() throws Exception {
        postCategory("{\"name\": \"Haustier\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.icon").value("tag"));
    }

    @Test
    void createsCategoryWithIcon() throws Exception {
        postCategory("{\"name\": \"Haustier\", \"icon\": \"heart\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.icon").value("heart"));

        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$[?(@.name == 'Haustier')].icon", contains("heart")));
    }

    @Test
    void rejectsUnknownIconOnCreate() throws Exception {
        postCategory("{\"name\": \"Haustier\", \"icon\": \"rocket\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("icon"))
                .andExpect(jsonPath("$.errors[0].message").value("Das Icon gibt es nicht."));
    }

    @Test
    void changesIcon() throws Exception {
        Category category = category("Urlaub");

        putCategory(category.getId(), "{\"name\": \"Urlaub\", \"archived\": false, \"icon\": \"car\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.icon").value("car"));
    }

    @Test
    void keepsIconWhenUpdateHasNone() throws Exception {
        Category category = category("Urlaub");

        putCategory(category.getId(), "Ferien", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.icon").value("suitcase"));
    }

    @Test
    void rejectsUnknownIconOnUpdate() throws Exception {
        Category category = category("Urlaub");

        putCategory(category.getId(), "{\"name\": \"Urlaub\", \"archived\": false, \"icon\": \"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("icon"));
        mockMvc.perform(get("/api/categories").param("month", MONTH))
                .andExpect(jsonPath("$[?(@.name == 'Urlaub')].icon", contains("suitcase")));
    }

    // R15: another user's category is 404, also when only the icon changes
    @Test
    void returns404WhenChangingIconOfAnotherUsersCategory() throws Exception {
        User other = TestUsers.create(userService, "person-c@example.test");
        Category foreign = categoryRepository.findAllByOwner(other).stream()
                .filter(category -> category.getName().equals("Wohnen"))
                .findFirst().orElseThrow();

        putCategory(foreign.getId(), "{\"name\": \"Wohnen\", \"archived\": false, \"icon\": \"car\"}")
                .andExpect(status().isNotFound());
        assertThat(categoryRepository.findById(foreign.getId()).orElseThrow().getIcon())
                .isEqualTo("home");
    }

    // --- DELETE /api/categories/{id} ---

    @Test
    void deletesUnusedCategory() throws Exception {
        long id = category("Spenden").getId();

        mockMvc.perform(delete("/api/categories/{id}", id)).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/categories").param("month", MONTH)).andExpect(jsonPath("$", hasSize(25)));
    }

    @Test
    void rejectsDeletingCategoryWithTransaction() throws Exception {
        long id = category("Spenden").getId();
        postTransaction(id, "2026-10-01").andExpect(status().isCreated());

        mockMvc.perform(delete("/api/categories/{id}", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(IN_USE));
    }

    @Test
    void rejectsDeletingCategoryWithAPlannedItem() throws Exception {
        long id = category("Spenden").getId();
        mockMvc.perform(post("/api/planned-items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Spende\", \"amount\": -10, \"categoryId\": " + id
                                + ", \"validFrom\": \"" + MONTH + "\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(delete("/api/categories/{id}", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(IN_USE));
    }

    @Test
    void returns404WhenDeletingUnknownCategory() throws Exception {
        mockMvc.perform(delete("/api/categories/{id}", 999_999L)).andExpect(status().isNotFound());
    }

    private ResultActions postCategory(String body) throws Exception {
        return mockMvc.perform(post("/api/categories").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putCategory(long id, String name, boolean archived) throws Exception {
        return putCategory(id, "{\"name\": \"%s\", \"archived\": %b}".formatted(name, archived));
    }

    private ResultActions putCategory(long id, String body) throws Exception {
        return mockMvc.perform(put("/api/categories/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions postTransaction(long categoryId, String date) throws Exception {
        return mockMvc.perform(post("/api/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"amount": -20, "description": "Test", "date": "%s", "categoryId": %d}
                        """.formatted(date, categoryId)));
    }

    private Category category(String name) {
        return categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals(name))
                .findFirst().orElseThrow();
    }
}
