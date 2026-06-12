package org.example.source;

import org.example.DataStore;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class DataSourceManager {

    private final DataStore dataStore;
    private final Map<String, DataSource> sources = new ConcurrentHashMap<>();

    public DataSourceManager(DataStore dataStore) {
        this.dataStore = dataStore;
    }

    public void register(DataSource source) {
        sources.put(source.getId(), source);
    }

    public void startAll() {
        sources.values().forEach(s -> s.start(dataStore));
    }

    public void stopAll() {
        sources.values().forEach(DataSource::stop);
    }

    public Collection<DataSource> getSources() {
        return Collections.unmodifiableCollection(sources.values());
    }
}
