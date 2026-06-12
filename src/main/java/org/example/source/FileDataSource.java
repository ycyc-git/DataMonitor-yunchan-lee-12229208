package org.example.source;

import org.example.DataRecord;
import org.example.DataStore;

import java.io.BufferedReader;
import java.io.FileReader;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Polls a CSV file every N ms.
 * Format: name,value[,unit]  — lines starting with '#' are comments.
 * Each unique metric name becomes a DataRecord keyed as "{id}_{name}".
 */
public class FileDataSource implements DataSource {

    private final String id;
    private final Path filePath;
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

    public FileDataSource(String id, String filePath, int pollIntervalMs) {
        this.id = id;
        this.filePath = Paths.get(filePath);
        this.pollIntervalMs = pollIntervalMs;
    }

    @Override
    public void start(DataStore store) {
        this.store = store;
        scheduler.scheduleAtFixedRate(this::poll, 0, pollIntervalMs, TimeUnit.MILLISECONDS);
    }

    private void poll() {
        try {
            if (!Files.exists(filePath)) {
                status = SourceStatus.ERROR;
                lastError = "File not found: " + filePath.toAbsolutePath();
                return;
            }

            Map<String, String[]> parsed = new LinkedHashMap<>();
            try (BufferedReader reader = new BufferedReader(new FileReader(filePath.toFile()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    String[] cols = line.split(",", 3);
                    if (cols.length >= 2) {
                        parsed.put(cols[0].trim(), new String[]{
                            cols[1].trim(),
                            cols.length >= 3 ? cols[2].trim() : ""
                        });
                    }
                }
            }

            for (Map.Entry<String, String[]> entry : parsed.entrySet()) {
                String name = entry.getKey();
                String[] meta = entry.getValue();
                String recordId = id + "_" + name;
                try {
                    double value = Double.parseDouble(meta[0]);
                    if (!managedIds.contains(recordId)) {
                        store.put(new DataRecord(recordId, name, meta[1], value, "FILE"));
                        managedIds.add(recordId);
                    } else {
                        store.update(recordId, value, DataRecord.Status.OK, meta[1]);
                    }
                } catch (NumberFormatException ignored) {
                    // skip non-numeric values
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
    @Override public String getType()           { return "FILE"; }
    @Override public String getTarget()         { return filePath.toAbsolutePath().toString(); }
    @Override public SourceStatus getStatus()   { return status; }
    @Override public String getLastError()      { return lastError; }
    @Override public int getRecordCount()       { return recordCount.get(); }
}
