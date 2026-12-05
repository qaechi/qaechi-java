package io.github.qaechi.outbox;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A JDBC connection that records statements instead of running them. */
final class FakeJdbc {

    record Executed(String sql, Map<Integer, Object> params) {
    }

    final List<Executed> executed = new ArrayList<>();
    boolean autoCommit;
    String product = "PostgreSQL";
    /** Rows each DELETE "affects", in order; then 0. */
    final List<Integer> updates = new ArrayList<>();

    Connection connection() {
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> autoCommit;
                    case "getMetaData" -> metaData();
                    case "prepareStatement" -> statement((String) args[0]);
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private DatabaseMetaData metaData() {
        return (DatabaseMetaData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {DatabaseMetaData.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getDatabaseProductName")) {
                        return product;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private PreparedStatement statement(String sql) {
        Map<Integer, Object> params = new TreeMap<>();
        return (PreparedStatement) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {PreparedStatement.class}, (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.startsWith("set") && args.length == 2) {
                        params.put((Integer) args[0], args[1]);
                        return null;
                    }
                    return switch (name) {
                        case "executeUpdate" -> {
                            executed.add(new Executed(sql, new TreeMap<>(params)));
                            yield updates.isEmpty() ? 1 : updates.remove(0);
                        }
                        case "close" -> null;
                        default -> throw new UnsupportedOperationException(name);
                    };
                });
    }
}
