package io.github.mirco104.budget.pot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

/** Decision 234: an error in the take-over (R97) leaves the app usable and the data as it was. */
@SpringBootTest
class PotConversionFailureTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private PlanService planService;

    private User user;
    private MockMvc mockMvc;

    @BeforeEach
    void createPendingStands() {
        user = TestUsers.create(userService, "person-t@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        for (String name : new String[] {"Urlaub", "Notgroschen"}) {
            jdbc.update("insert into saving_goals (owner_id, name, archived) values (?, ?, false)", user.getId(), name);
            jdbc.update("""
                    insert into pot_adjustments (owner_id, saving_goal_id, entry_date, kind, pending_stand)
                    select owner_id, id, ?, 'TAKEN_OVER', 250 from saving_goals where owner_id = ? and name = ?
                    """, LocalDate.of(2026, 10, 1), user.getId(), name);
        }
    }

    @AfterEach
    void deleteUser() throws Exception {
        mockMvc.perform(delete("/api/account").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD))).andExpect(status().isNoContent());
    }

    @Test
    void theAppGoesOnAndTheNextRequestTakesOverEverything() throws Exception {
        // The second step fails, after the first one wrote its differences
        doThrow(new IllegalStateException("broken")).when(planService).findAll();
        mockMvc.perform(get("/api/bank-accounts")).andExpect(status().isOk());
        mockMvc.perform(get("/api/accounts/forecast")).andExpect(status().isOk());
        assertThat(pending()).isEqualTo(2);

        doCallRealMethod().when(planService).findAll();
        mockMvc.perform(get("/api/bank-accounts")).andExpect(status().isOk());
        assertThat(pending()).isZero();
        assertThat(jdbc.queryForObject("select sum(amount) from pot_adjustments where owner_id = ?", Integer.class,
                user.getId())).isEqualTo(500);
    }

    private int pending() {
        return jdbc.queryForObject("select count(*) from pot_adjustments where owner_id = ? and pending_stand is not null",
                Integer.class, user.getId());
    }
}
