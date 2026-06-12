package org.example;

import org.example.demo.DemoDataSeeder;
import org.example.source.*;

public class Main {
    public static void main(String[] args) throws Exception {
        DataStore dataStore = new DataStore();

        // ── 1. Bootstrap demo backends (CSV file, JSON file, H2 DB) ──────────
        DemoDataSeeder seeder = new DemoDataSeeder();
        seeder.init();   // create files + DB table + initial data
        seeder.start();  // begin 1-second update loop

        // ── 2. Register data sources ──────────────────────────────────────────
        DataSourceManager sourceManager = new DataSourceManager(dataStore);

        sourceManager.register(new FileDataSource(
                "csv-file",
                DemoDataSeeder.CSV_PATH,
                1500));

        sourceManager.register(new JsonDataSource(
                "json-file",
                DemoDataSeeder.JSON_PATH,
                1500));

        sourceManager.register(new JdbcDataSource(
                "h2-db",
                DemoDataSeeder.DB_URL,
                "SELECT metric_name, metric_value, metric_unit FROM MONITORING_DATA ORDER BY metric_name",
                1500));

        sourceManager.startAll();

        // ── 3. Launch admin console ───────────────────────────────────────────
        AdminConsole console = new AdminConsole(dataStore, sourceManager);
        console.start();

        sourceManager.stopAll();
        seeder.stop();
    }
}
