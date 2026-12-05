package io.github.qaechi.outbox.autoconfigure;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;

/**
 * A data source whose connections record what is done with them: SQL, commits, rollbacks. Enough
 * for Spring's transaction manager and the outbox, without a database.
 */
final class FakeDataSource {

    final List<String> log = new CopyOnWriteArrayList<>();
    volatile int deleteRows;

    DataSource dataSource() {
        return (DataSource) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {DataSource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConnection" -> connection();
                    case "toString" -> "FakeDataSource";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private Connection connection() {
        boolean[] autoCommit = {true};
        boolean[] readOnly = {false};
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> autoCommit[0];
                    case "setAutoCommit" -> {
                        autoCommit[0] = (Boolean) args[0];
                        yield null;
                    }
                    case "isReadOnly" -> readOnly[0];
                    case "setReadOnly" -> {
                        readOnly[0] = (Boolean) args[0];
                        yield null;
                    }
                    case "commit", "rollback" -> {
                        log.add(method.getName());
                        yield null;
                    }
                    case "getMetaData" -> metaData();
                    case "prepareStatement" -> statement((String) args[0]);
                    case "createStatement" -> statement(null);
                    case "toString" -> "FakeConnection";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private DatabaseMetaData metaData() {
        return (DatabaseMetaData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {DatabaseMetaData.class},
                (proxy, method, args) -> method.getName().equals("getDatabaseProductName") ? "PostgreSQL"
                        : defaultValue(method.getReturnType()));
    }

    private Object statement(String prepared) {
        Class<?> type = prepared == null ? Statement.class : PreparedStatement.class;
        List<Object> params = new CopyOnWriteArrayList<>();
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.startsWith("set") && args != null && args.length == 2) {
                        params.add(args[1]);
                        return null;
                    }
                    return switch (name) {
                        case "execute" -> {
                            log.add(((String) args[0]).replaceAll("\\s+", " ").strip());
                            yield false;
                        }
                        case "executeUpdate" -> {
                            log.add(prepared + " " + params);
                            int n = prepared.startsWith("DELETE") ? deleteRows : 1;
                            deleteRows = 0;
                            params.clear();
                            yield n;
                        }
                        default -> defaultValue(method.getReturnType());
                    };
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        return null;
    }
}
