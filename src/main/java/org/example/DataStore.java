package org.example;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class DataStore {

    private static final int HISTORY_SIZE = 30;

    private final ConcurrentHashMap<String, DataRecord> records = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Double>> history = new ConcurrentHashMap<>();

    public void put(DataRecord record) {
        records.put(record.getId(), record);
        history.put(record.getId(), new ArrayDeque<>(HISTORY_SIZE));
    }

    public void update(String id, double value, DataRecord.Status status, String unit) {
        DataRecord record = records.get(id);
        if (record == null) return;
        record.update(value, status, unit);
        Deque<Double> hist = history.get(id);
        if (hist != null) {
            synchronized (hist) {
                if (hist.size() >= HISTORY_SIZE) hist.pollFirst();
                hist.addLast(value);
            }
        }
    }

    public Collection<DataRecord> getAll() {
        return Collections.unmodifiableCollection(records.values());
    }

    public Optional<DataRecord> getById(String id) {
        return Optional.ofNullable(records.get(id));
    }

    public Optional<DataRecord> findByName(String name) {
        return records.values().stream()
                .filter(r -> r.getName().equalsIgnoreCase(name))
                .findFirst();
    }

    public List<Double> getHistory(String id) {
        Deque<Double> hist = history.get(id);
        if (hist == null) return Collections.emptyList();
        synchronized (hist) { return new ArrayList<>(hist); }
    }

    public Map<DataRecord.Status, Long> getStatusSummary() {
        return records.values().stream()
                .collect(Collectors.groupingBy(DataRecord::getStatus, Collectors.counting()));
    }

    public int size() { return records.size(); }
}
