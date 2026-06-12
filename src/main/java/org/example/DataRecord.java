package org.example;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class DataRecord {

    public enum Status { OK, WARN, ERROR }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String id;
    private final String name;
    private final String source;   // source type: FILE, JSON, DB
    private volatile String unit;
    private volatile double value;
    private volatile Status status;
    private volatile LocalDateTime lastUpdated;
    private volatile int updateCount;

    public DataRecord(String id, String name, String unit, double initialValue, String source) {
        this.id = id;
        this.name = name;
        this.unit = unit;
        this.source = source;
        this.value = initialValue;
        this.status = Status.OK;
        this.lastUpdated = LocalDateTime.now();
        this.updateCount = 0;
    }

    public synchronized void update(double newValue, Status newStatus, String newUnit) {
        this.value = newValue;
        this.status = newStatus;
        if (newUnit != null && !newUnit.isEmpty()) this.unit = newUnit;
        this.lastUpdated = LocalDateTime.now();
        this.updateCount++;
    }

    public String getId()             { return id; }
    public String getName()           { return name; }
    public String getSource()         { return source; }
    public String getUnit()           { return unit; }
    public double getValue()          { return value; }
    public Status getStatus()         { return status; }
    public LocalDateTime getLastUpdated() { return lastUpdated; }
    public int getUpdateCount()       { return updateCount; }
    public String getLastUpdatedStr() { return lastUpdated.format(TIME_FMT); }
}
