package org.example.demo;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Simulates live data by periodically writing to three backends:
 *   - demo/metrics.csv   (FILE source)
 *   - demo/system.json   (JSON source)
 *   - H2 in-memory DB    (DB source)
 *
 * The DataSource implementations read from these backends independently,
 * demonstrating a real data-flow pipeline.
 */
public class DemoDataSeeder {

    public static final String DB_URL   = "jdbc:h2:mem:datamonitor;DB_CLOSE_DELAY=-1";
    public static final String CSV_PATH = "demo/metrics.csv";
    public static final String JSON_PATH = "demo/system.json";

    private final Random random = new Random();
    private final ObjectMapper mapper = new ObjectMapper();

    // ── Stateful random-walk values ─────────────────────────────────────────
    private double cpuTotal    = 35.0;
    private double memUsed     = 55.0;
    private double diskIo      = 150.0;
    private double apiLatency  = 120.0;
    private double activeUsers = 42.0;
    private double tempC       = 23.5;
    private double humidity    = 65.0;
    private double pressure    = 1013.25;
    private double co2         = 412.0;
    private double pingMs      = 12.0;
    private double dbConn      = 8.0;
    private double queryLatMs  = 25.0;
    private double cacheHit    = 85.0;
    private double queueDepth  = 200.0;
    private double errorRate   = 0.5;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "demo-seeder");
        t.setDaemon(true);
        return t;
    });

    public void init() throws Exception {
        Files.createDirectories(Paths.get("demo"));
        try (Connection conn = DriverManager.getConnection(DB_URL);
             Statement stmt = conn.createStatement()) {
            stmt.execute(
                "CREATE TABLE IF NOT EXISTS MONITORING_DATA " +
                "(metric_name VARCHAR(100) PRIMARY KEY, metric_value DOUBLE, metric_unit VARCHAR(20))"
            );
        }
        // Write initial data so sources don't start with missing files
        seed();
    }

    public void start() {
        scheduler.scheduleAtFixedRate(this::seed, 1000, 1000, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        scheduler.shutdownNow();
    }

    // ── Core seed tick ───────────────────────────────────────────────────────
    private void seed() {
        try {
            step();
            writeCsv();
            writeJson();
            writeDb();
        } catch (Exception e) {
            System.err.println("[seeder] " + e.getMessage());
        }
    }

    private void step() {
        cpuTotal    = clamp(cpuTotal    + rw(5.0),   0, 100);
        memUsed     = clamp(memUsed     + rw(1.5),   0, 100);
        diskIo      = clamp(diskIo      + rw(20.0),  0, 2000);
        apiLatency  = clamp(apiLatency  + rw(15.0),  5, 3000);
        activeUsers = clamp(activeUsers + rw(3.0),   0, 500);
        tempC       = clamp(tempC       + rw(0.3),  10, 40);
        humidity    = clamp(humidity    + rw(1.0),  20, 100);
        pressure    = clamp(pressure    + rw(0.5), 990, 1040);
        co2         = clamp(co2         + rw(2.0), 350, 600);
        pingMs      = clamp(pingMs      + rw(2.0),   1, 500);
        dbConn      = clamp(dbConn      + rw(1.0),   0, 200);
        queryLatMs  = clamp(queryLatMs  + rw(5.0),   1, 5000);
        cacheHit    = clamp(cacheHit    + rw(2.0),   0, 100);
        queueDepth  = clamp(queueDepth  + rw(50.0),  0, 10000);
        errorRate   = clamp(Math.abs(rw(0.5)),        0, 100);
    }

    // ── FILE source data ─────────────────────────────────────────────────────
    private void writeCsv() throws Exception {
        String content =
            "# DataMonitor — auto-generated CSV (name,value,unit)\n" +
            String.format("cpu.total,%.2f,%%\n",       cpuTotal) +
            String.format("memory.used,%.2f,%%\n",     memUsed) +
            String.format("disk.iops,%.1f,iops\n",     diskIo) +
            String.format("api.latency,%.1f,ms\n",     apiLatency) +
            String.format("active.users,%.0f,users\n", activeUsers);
        Files.writeString(Paths.get(CSV_PATH), content);
    }

    // ── JSON source data ─────────────────────────────────────────────────────
    private void writeJson() throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("temperature",  fmt(tempC));
        root.put("humidity",     fmt(humidity));
        root.put("pressure",     fmt(pressure));
        root.put("co2_ppm",      fmt(co2));

        Map<String, Object> net = new LinkedHashMap<>();
        net.put("ping_ms",        fmt(pingMs));
        net.put("packet_loss_pct", fmt(Math.abs(rw(0.3))));
        root.put("network", net);

        Files.writeString(Paths.get(JSON_PATH),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root));
    }

    // ── DB source data ───────────────────────────────────────────────────────
    private void writeDb() throws Exception {
        Object[][] rows = {
            {"db.connections",   dbConn,      "conn"},
            {"db.query_latency", queryLatMs,  "ms"},
            {"cache.hit_rate",   cacheHit,    "%"},
            {"queue.depth",      queueDepth,  "msgs"},
            {"app.error_rate",   errorRate,   "/min"},
        };
        try (Connection conn = DriverManager.getConnection(DB_URL)) {
            String sql = "MERGE INTO MONITORING_DATA (metric_name, metric_value, metric_unit) " +
                         "KEY(metric_name) VALUES (?, ?, ?)";
            for (Object[] row : rows) {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, (String) row[0]);
                    ps.setDouble(2, ((Number) row[1]).doubleValue());
                    ps.setString(3, (String) row[2]);
                    ps.executeUpdate();
                }
            }
        }
    }

    private double rw(double vol) { return random.nextGaussian() * vol; }
    private double clamp(double v, double lo, double hi) { return Math.min(hi, Math.max(lo, v)); }
    private double fmt(double v) { return Math.round(v * 100.0) / 100.0; }
}
