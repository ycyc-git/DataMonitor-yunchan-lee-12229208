package org.example.source;

import org.example.DataRecord;
import org.example.DataStore;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Polls a SQL query via JDBC every N ms.
 * Query must return columns in order: name (STRING), value (DOUBLE), [unit (STRING)].
 * Each row becomes a DataRecord keyed as "{id}_{name}".
 */
public class JdbcDataSource implements DataSource {

    private final String id;
    private final String jdbcUrl;
    private final String query;
    private final int pollIntervalMs;

    private volatile DataStore store;
    private volatile SourceStatus status = SourceStatus.STARTING;
    private volatile String lastError = "";
    private final AtomicInteger recordCount = new AtomicInteger(0);
    private final Set<String> managedIds = Collections.synchronizedSet(new HashSet<>());

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        return t;
    });

    public JdbcDataSource(String id, String jdbcUrl, String query, int pollIntervalMs) {
        this.id = id;
        this.jdbcUrl = jdbcUrl;
        this.query = query;
        this.pollIntervalMs = pollIntervalMs;
    }

    @Override
    public void start(DataStore store) {
        this.store = store;
        // Slight delay so the DB seeder has time to insert initial rows
        scheduler.scheduleAtFixedRate(this::poll, 800, pollIntervalMs, TimeUnit.MILLISECONDS);
    }

    private void poll() {
        try (Connection conn = DriverManager.getConnection(jdbcUrl);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(query)) {

            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();

            while (rs.next()) {
                String name  = rs.getString(1);
                double value = rs.getDouble(2);
                String unit  = colCount >= 3 ? Objects.toString(rs.getString(3), "") : "";

                String recordId = id + "_" + name;
                if (!managedIds.contains(recordId)) {
                    store.put(new DataRecord(recordId, name, unit, value, "DB"));
                    managedIds.add(recordId);
                } else {
                    store.update(recordId, value, DataRecord.Status.OK, unit);
                }
            }

            recordCount.set(managedIds.size());
            status = SourceStatus.CONNECTED;
            lastError = "";

        } catch (Exception e) {
            status = SourceStatus.ERROR;
            lastError = e.getMessage();
        }
    }

    @Override public void stop()                { scheduler.shutdownNow(); status = SourceStatus.STOPPED; }
    @Override public String getId()             { return id; }
    @Override public String getType()           { return "DB"; }
    @Override public String getTarget()         { return jdbcUrl; }
    @Override public SourceStatus getStatus()   { return status; }
    @Override public String getLastError()      { return lastError; }
    @Override public int getRecordCount()       { return recordCount.get(); }
}
