package io.github.mirco104.budget.bankaccount;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** R100 to R103 (section 31.8): every account with its forecast to the end of the month; amounts without sign. */
public record AccountForecastResponse(YearMonth month, Total total, List<AccountLine> accounts, List<GoalLine> outside) {

    /** The accounts with a forecast together, also what lies between today and the end (R115); free is negative when money is missing; missing: accounts without balance. */
    public record Total(BigDecimal today, BigDecimal monthEnd, BigDecimal free, int accounts, int missing,
            BigDecimal incoming, BigDecimal outgoing, BigDecimal budgets, BigDecimal reserves, BigDecimal goals) {
    }

    /** balance null without one from the bank (R110); forecast null without a balance and for a depot. */
    public record AccountLine(long id, String name, AccountRole role, BigDecimal balance, ForecastLine forecast,
            List<GoalLine> goals) {
    }

    /** goals is the sum of its saving goals; free is negative when money is missing ("Fehlbetrag"); shortage null without one. */
    public record ForecastLine(TermGroup incoming, TermGroup outgoing, Budgets budgets, BigDecimal monthEnd,
            Reserves reserves, BigDecimal goals, BigDecimal free, ShortageLine shortage) {
    }

    public record TermGroup(BigDecimal amount, List<TermLine> terms) {
    }

    /**
     * An open term: itemId and date name it for "Abhaken" (P7). It is not tickable when it is entered automatically on
     * its day (P6) or booked: a booking of a later day, with the term it fulfils or itemId null. otherAccount is the other side of a transfer, null
     * without one in the app.
     */
    public record TermLine(Long itemId, LocalDate date, LocalDate dueDate, String name, BigDecimal amount,
            String otherAccount, boolean tickable, boolean booked) {

        TermLine with(BankAccount other) {
            return new TermLine(itemId, date, dueDate, name, amount, other == null ? null : other.getName(),
                    tickable, booked);
        }
    }

    public record Budgets(BigDecimal amount, List<BudgetLine> list) {
    }

    /** itemIds: the planned items of the budget, to open them (R115). */
    public record BudgetLine(String name, BigDecimal planned, BigDecimal open, List<Long> itemIds) {
    }

    public record Reserves(BigDecimal amount, List<ReserveLine> list) {
    }

    /** amount at the end of the month, payment what is paid each time, nextDue the next payment after the month. */
    public record ReserveLine(UUID itemKey, String name, BigDecimal amount, BigDecimal payment, LocalDate nextDue) {
    }

    /** amount at the end of the month after R102; neededMonthly null without a target date or when it is over. */
    public record GoalLine(long id, String name, BigDecimal amount, BigDecimal targetAmount, LocalDate targetDate,
            BigDecimal neededMonthly, boolean reached) {
    }

    /** R103: from the day on below the limit, lowest is the lowest balance until the account is back above it. */
    public record ShortageLine(LocalDate from, BigDecimal lowest, BigDecimal limit) {
    }
}
