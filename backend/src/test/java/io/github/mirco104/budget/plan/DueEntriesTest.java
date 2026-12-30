package io.github.mirco104.budget.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.mirco104.budget.pot.PotConversion;
import io.github.mirco104.budget.user.AppUserDetails;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.Role;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** P6: a parallel request that entered the same terms first does not make the page fail. */
class DueEntriesTest {

    private static final CurrentUser USER = mock(CurrentUser.class);

    static {
        when(USER.details()).thenReturn(new AppUserDetails(1L, "person-a@example.test", "", Role.USER));
    }

    @Test
    void requestsOfOneUserEnterOneAfterTheOther() throws Exception {
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        TermService termService = mock(TermService.class);
        when(termService.enterDue()).thenAnswer(call -> {
            most.accumulateAndGet(inside.incrementAndGet(), Math::max);
            Thread.sleep(30);
            inside.decrementAndGet();
            return 0;
        });
        DueEntries dueEntries = new DueEntries(termService, mock(PotConversion.class), USER);

        try (var pool = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                pool.submit(dueEntries::enter);
            }
        }

        verify(termService, times(4)).enterDue();
        assertThat(most).hasValue(1);
    }

    @Test
    void entersTheDueTerms() {
        TermService termService = mock(TermService.class);

        new DueEntries(termService, mock(PotConversion.class), USER).enter();

        verify(termService).enterDue();
    }

    @Test
    void goesOnWhenAParallelRequestEnteredTheSameTerm() {
        TermService termService = mock(TermService.class);
        when(termService.enterDue()).thenThrow(new DataIntegrityViolationException("uk_item_terms_key_date"));

        assertThatCode(() -> new DueEntries(termService, mock(PotConversion.class), USER).enter()).doesNotThrowAnyException();
    }

    @Test
    void otherErrorsStillFail() {
        TermService termService = mock(TermService.class);
        when(termService.enterDue()).thenThrow(new IllegalStateException("something else"));

        assertThatThrownBy(() -> new DueEntries(termService, mock(PotConversion.class), USER).enter()).isInstanceOf(IllegalStateException.class);
    }

    // Decision 234
    @Test
    void aFailingTakeOverLetsTheRequestGoOnAndIsTriedAgain() {
        TermService termService = mock(TermService.class);
        PotConversion conversion = mock(PotConversion.class);
        doThrow(new IllegalStateException("something else")).doThrow(new NullPointerException()).doNothing()
                .when(conversion).run();
        DueEntries dueEntries = new DueEntries(termService, conversion, USER);

        assertThatCode(dueEntries::takeOver).doesNotThrowAnyException();
        assertThatCode(dueEntries::enter).doesNotThrowAnyException();
        // The entries would change what the take-over still has to compare with
        verify(termService, never()).enterDue();

        dueEntries.takeOver();
        dueEntries.takeOver();
        verify(conversion, times(3)).run();
        dueEntries.enter();
        verify(termService).enterDue();
    }
}
