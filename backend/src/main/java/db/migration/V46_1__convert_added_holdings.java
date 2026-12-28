package db.migration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * R72: until V46 a holding ("Bestand übernehmen", OPENING) added its units to the trades before it; from then on it sets
 * them. A holding with units before it (by date, then id) in the same asset and depot gets the sum of the old rule and
 * the average price of it, so no number changes. Written in Java because the running average cost cannot be calculated
 * in SQL for both H2 and PostgreSQL. Never change this file once merged.
 */
public class V46_1__convert_added_holdings extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws SQLException {
        try (Statement select = context.getConnection().createStatement();
             ResultSet trade = select.executeQuery("select id, asset_id, depot_account_id, kind, units, price, fee"
                     + " from security_trades order by asset_id, depot_account_id, trade_date, id");
             PreparedStatement update = context.getConnection().prepareStatement(
                     "update security_trades set units = ?, price = ?, amount = ? where id = ?")) {
            long asset = -1;
            long depot = -1;
            BigDecimal units = BigDecimal.ZERO;
            BigDecimal cost = BigDecimal.ZERO;
            while (trade.next()) {
                if (trade.getLong("asset_id") != asset || trade.getLong("depot_account_id") != depot) {
                    asset = trade.getLong("asset_id");
                    depot = trade.getLong("depot_account_id");
                    units = BigDecimal.ZERO;
                    cost = BigDecimal.ZERO;
                }
                BigDecimal own = trade.getBigDecimal("units");
                BigDecimal amount = own.multiply(trade.getBigDecimal("price"));
                switch (trade.getString("kind")) {
                    case "BUY" -> {
                        units = units.add(own);
                        cost = cost.add(amount).add(trade.getBigDecimal("fee"));
                    }
                    case "SELL" -> {
                        if (units.signum() > 0) {
                            BigDecimal sold = own.min(units);
                            cost = cost.subtract(cost.multiply(sold).divide(units, 10, RoundingMode.HALF_UP));
                            units = units.subtract(sold);
                        }
                    }
                    default -> {
                        boolean added = units.signum() > 0;
                        units = units.add(own);
                        cost = cost.add(amount);
                        if (added) {
                            update.setBigDecimal(1, units);
                            update.setBigDecimal(2, cost.divide(units, 6, RoundingMode.HALF_UP));
                            update.setBigDecimal(3, cost.setScale(2, RoundingMode.HALF_UP));
                            update.setLong(4, trade.getLong("id"));
                            update.addBatch();
                        }
                    }
                }
            }
            update.executeBatch();
        }
    }
}
