package org.example.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.DataRecord;
import org.example.DataStore;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Polls a JSON file or HTTP URL every N ms.
 * Flat and one-level nested JSON objects are supported.
 * Only numeric values become DataRecords; nested keys are dot-joined (e.g. "network.ping_ms").
 */
public class JsonDataSource implements DataSource {

    private final String id;
    private final String target;
    private final int pollIntervalMs;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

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

    public JsonDataSource(String id, String target, int pollIntervalMs) {
        this.id = id;
        this.target = target;
        this.pollIntervalMs = pollIntervalMs;
    }

    @Override
    public void start(DataStore store) {
        this.store = store;
        scheduler.scheduleAtFixedRate(this::poll, 0, pollIntervalMs, TimeUnit.MILLISECONDS);
    }

    private void poll() {
        try {
            JsonNode root = readJson();
            Map<String, Double> values = new LinkedHashMap<>();
            flatten("", root, values);

            for (Map.Entry<String, Double> entry : values.entrySet()) {
                String name = entry.getKey();
                String recordId = id + "_" + name;
                double value = entry.getValue();
                if (!managedIds.contains(recordId)) {
                    store.put(new DataRecord(recordId, name, "", value, "JSON"));
                    managedIds.add(recordId);
                } else {
                    store.update(recordId, value, DataRecord.Status.OK, "");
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

    private JsonNode readJson() throws Exception {
        if (target.startsWith("http://") || target.startsWith("https://")) {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(target))
                    .timeout(Duration.ofSeconds(5))
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200)
                throw new IOException("HTTP " + resp.statusCode());
            return mapper.readTree(resp.body());
        } else {
            Path path = Paths.get(target);
            if (!Files.exists(path))
                throw new IOException("File not found: " + path.toAbsolutePath());
            return mapper.readTree(path.toFile());
        }
    }

    private void flatten(String prefix, JsonNode node, Map<String, Double> out) {
        if (node.isNumber()) {
            out.put(prefix, node.asDouble());
        } else if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = node.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
                flatten(key, e.getValue(), out);
            }
        }
        // arrays and non-numeric leaf values are intentionally skipped
    }

    @Override public void stop()                { scheduler.shutdownNow(); status = SourceStatus.STOPPED; }
    @Override public String getId()             { return id; }
    @Override public String getType()           { return "JSON"; }
    @Override public String getTarget()         { return target; }
    @Override public SourceStatus getStatus()   { return status; }
    @Override public String getLastError()      { return lastError; }
    @Override public int getRecordCount()       { return recordCount.get(); }
}
