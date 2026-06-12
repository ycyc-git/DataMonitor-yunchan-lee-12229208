# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

DataMonitor is a Java application built with Gradle 9.3.0. It is currently in early development — the main class (`org.example.Main`) is a skeleton placeholder.

## Build and Run Commands

All commands use the Gradle wrapper (`gradlew.bat` on Windows):

```
gradlew.bat build          # Compile and assemble
gradlew.bat compileJava    # Compile only
gradlew.bat run            # Run the application (if application plugin added)
gradlew.bat test           # Run all tests
gradlew.bat clean          # Delete build outputs
gradlew.bat tasks          # List all available tasks
```

To run directly after building:
```
java -cp build\classes\java\main org.example.Main
```

## Architecture

```
Main
 ├── demo/DemoDataSeeder      – Writes simulated metrics to CSV file, JSON file,
 │                              and H2 in-memory DB every 1 s (random-walk values)
 ├── source/DataSourceManager – Holds registered DataSource instances
 │    ├── FileDataSource       – Polls a CSV file (name,value,unit per line)
 │    ├── JsonDataSource       – Polls a JSON file or HTTP URL (flat/nested objects)
 │    └── JdbcDataSource       – Polls a SQL query via JDBC (SELECT name,value,unit)
 ├── DataStore                – ConcurrentHashMap store; each record keyed as
 │                              "{sourceId}_{metricName}"; 30-value history per record
 └── AdminConsole             – 1 s refresh loop (main thread); daemon input thread
                                feeds commands via LinkedBlockingQueue
```

**DataRecord** has a `source` field ("FILE", "JSON", "DB") shown as a colored column.

**Demo data layout** (auto-created in `demo/` on startup):
- `demo/metrics.csv` → FILE source (cpu, memory, disk, api latency, active users)
- `demo/system.json` → JSON source (temperature, humidity, pressure, co2, network)
- H2 in-memory DB `MONITORING_DATA` → DB source (db connections, cache hit rate, queue depth, error rate)

**Admin commands:**

| Command | Description |
|---|---|
| `list` | Reset filter and show all records |
| `filter name <substr>` | Filter by metric name substring |
| `filter source <FILE\|JSON\|DB>` | Filter by data source type |
| `filter status <OK\|WARN\|ERROR>` | Filter by status |
| `sort <source\|name\|value\|status\|updated>` | Change sort field |
| `stats` | Status summary + anomalies |
| `sources` | Data source connection status |
| `watch <id\|name>` | Single-record detail with sparkline |
| `refresh <sec>` | Change refresh interval |
| `quit` | Exit |

**Runtime dependencies**: H2 2.2.224 (embedded DB), Jackson Databind 2.16.1 (JSON parsing).

- **Test framework**: JUnit Jupiter 5 (via `org.junit:junit-bom:6.0.0`); tests go in `src/test/java/`
- **Build config**: `build.gradle` (group `org.example`, version `1.0-SNAPSHOT`)
