package eu.tealhelix.howibuy.dao.impl;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Plain JDBC on the database of a DAO test, for what the test does outside the mapping it tests: emptying tables between
 * tests and reading back the rows the mapping wrote.
 */
final class TestDatabase {
	private final PostgreSQLContainer postgres;

	TestDatabase(PostgreSQLContainer postgres) {
		this.postgres = postgres;
	}

	void execute(String... statements) throws SQLException {
		try (var c = connect(); var s = c.createStatement()) {
			for (var statement : statements) {
				s.execute(statement);
			}
		}
	}

	/**
	 * @return The first column of the first row, as a {@code long}
	 */
	long scalar(String sql) throws SQLException {
		try (var c = connect(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	/**
	 * @return The rows, each a map of its columns by their names; a timestamp as a {@code LocalDateTime}
	 */
	List<Map<String, Object>> rows(String sql) throws SQLException {
		try (var c = connect(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			var rows = new ArrayList<Map<String, Object>>();
			var columnCount = rs.getMetaData().getColumnCount();
			while (rs.next()) {
				var row = new HashMap<String, Object>();
				for (int i = 1; i <= columnCount; i++) {
					var value = rs.getObject(i);
					row.put(rs.getMetaData().getColumnName(i), value instanceof Timestamp timestamp ? timestamp.toLocalDateTime() : value);
				}
				rows.add(row);
			}
			return rows;
		}
	}

	/**
	 * A connection of the test's own, outside the sessions of the DAO.
	 */
	Connection connect() throws SQLException {
		return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
	}
}
