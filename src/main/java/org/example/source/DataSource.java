package org.example.source;

import org.example.DataStore;

public interface DataSource {

    String getId();
    String getType();    // "FILE", "JSON", "DB"
    String getTarget();  // human-readable: file path, URL, JDBC URL
    void start(DataStore store);
    void stop();
    SourceStatus getStatus();
    String getLastError();
    int getRecordCount();

    enum SourceStatus { STARTING, CONNECTED, ERROR, STOPPED }
}
