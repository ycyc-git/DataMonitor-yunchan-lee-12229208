package org.example;

import org.example.source.DataSource;
import org.example.source.DataSourceManager;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class AdminConsole {

    // ── ANSI ─────────────────────────────────────────────────────────────────
    private static final String R  = "\033[0m";
    private static final String B  = "\033[1m";
    private static final String RED    = "\033[31m";
    private static final String GREEN  = "\033[32m";
    private static final String YELLOW = "\033[33m";
    private static final String BLUE   = "\033[34m";
    private static final String CYAN   = "\033[36m";
    private static final String WHITE  = "\033[97m";
    private static final String CLEAR  = "\033[2J\033[H";

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ── State ─────────────────────────────────────────────────────────────────
    private final DataStore dataStore;
    private final DataSourceManager sourceManager;
    private final LinkedBlockingQueue<String> cmdQueue = new LinkedBlockingQueue<>();
    private volatile boolean running = true;
    private volatile String message = "";
    private volatile String filterDesc = "none";
    private volatile String sortDesc   = "source";
    private volatile String mode       = "list";   // list | stats | watch | sources
    private volatile String watchId    = null;
    private int refreshMs = 1000;

    private Predicate<DataRecord>  currentFilter = r -> true;
    private Comparator<DataRecord> currentSort   =
            Comparator.comparing(DataRecord::getSource).thenComparing(DataRecord::getName);

    public AdminConsole(DataStore dataStore, DataSourceManager sourceManager) {
        this.dataStore = dataStore;
        this.sourceManager = sourceManager;
    }

    // ── Entry point ───────────────────────────────────────────────────────────
    public void start() {
        Thread input = new Thread(this::inputLoop, "console-input");
        input.setDaemon(true);
        input.start();

        while (running) {
            drainCommands();
            render();
            try { Thread.sleep(refreshMs); } catch (InterruptedException e) { break; }
        }
        System.out.println(R + "\nDataMonitor stopped.");
    }

    // ── Input loop ────────────────────────────────────────────────────────────
    private void inputLoop() {
        Scanner sc = new Scanner(System.in);
        while (running) {
            System.out.print(CYAN + "cmd> " + R);
            System.out.flush();
            if (!sc.hasNextLine()) {
                // stdin closed or unavailable (e.g. piped output) — back off
                try { Thread.sleep(200); } catch (InterruptedException e) { break; }
                continue;
            }
            String line = sc.nextLine().trim();
            if (!line.isEmpty()) cmdQueue.offer(line);
        }
    }

    private void drainCommands() {
        String cmd;
        while ((cmd = cmdQueue.poll()) != null) processCommand(cmd);
    }

    // ── Command processor ─────────────────────────────────────────────────────
    private void processCommand(String raw) {
        String[] p = raw.split("\\s+", 3);
        switch (p[0].toLowerCase()) {

            case "list" -> {
                mode = "list"; currentFilter = r -> true; filterDesc = "none";
                message = "Showing all records.";
            }

            case "filter" -> {
                if (p.length < 3) { message = "Usage: filter <field> <value>"; break; }
                applyFilter(p[1].toLowerCase(), p[2]);
                mode = "list";
            }

            case "sort" -> {
                if (p.length < 2) { message = "Usage: sort <source|name|value|status|updated>"; break; }
                applySort(p[1].toLowerCase());
            }

            case "stats"   -> { mode = "stats"; message = "Stats view."; }
            case "sources" -> { mode = "sources"; message = "Data sources."; }

            case "watch" -> {
                if (p.length < 2) { message = "Usage: watch <id|name>"; break; }
                applyWatch(p[1]);
            }

            case "refresh" -> {
                if (p.length < 2) { message = "Usage: refresh <seconds>"; break; }
                try {
                    refreshMs = Math.max(200, Integer.parseInt(p[1]) * 1000);
                    message = "Refresh: " + (refreshMs / 1000) + "s";
                } catch (NumberFormatException e) { message = "Invalid number."; }
            }

            case "help" -> message =
                "list | filter <field> <value> | sort <field> | " +
                "stats | sources | watch <id|name> | refresh <sec> | quit";

            case "quit", "exit" -> running = false;

            default -> message = "Unknown: '" + p[0] + "'. Type 'help'.";
        }
    }

    private void applyFilter(String field, String value) {
        switch (field) {
            case "status" -> {
                try {
                    DataRecord.Status s = DataRecord.Status.valueOf(value.toUpperCase());
                    currentFilter = r -> r.getStatus() == s;
                    filterDesc = "status=" + s;
                    message = "Filtered: status=" + s;
                } catch (IllegalArgumentException e) { message = "Use: OK, WARN, ERROR"; }
            }
            case "name" -> {
                currentFilter = r -> r.getName().toLowerCase().contains(value.toLowerCase());
                filterDesc = "name~'" + value + "'";
                message = "Filtered: name contains '" + value + "'";
            }
            case "source" -> {
                currentFilter = r -> r.getSource().equalsIgnoreCase(value);
                filterDesc = "source=" + value.toUpperCase();
                message = "Filtered: source=" + value.toUpperCase();
            }
            case "id" -> {
                currentFilter = r -> r.getId().contains(value);
                filterDesc = "id~'" + value + "'";
                message = "Filtered: id contains '" + value + "'";
            }
            default -> message = "Unknown field. Use: id, name, source, status";
        }
    }

    private void applySort(String field) {
        switch (field) {
            case "source"  -> { currentSort = Comparator.comparing(DataRecord::getSource).thenComparing(DataRecord::getName); sortDesc = "source"; }
            case "name"    -> { currentSort = Comparator.comparing(DataRecord::getName);                                       sortDesc = "name"; }
            case "value"   -> { currentSort = Comparator.comparingDouble(DataRecord::getValue).reversed();                     sortDesc = "value↓"; }
            case "status"  -> { currentSort = Comparator.comparingInt(r -> r.getStatus().ordinal());                           sortDesc = "status"; }
            case "updated" -> { currentSort = Comparator.comparing(DataRecord::getLastUpdated).reversed();                     sortDesc = "updated↓"; }
            default        -> { message = "Unknown sort field."; return; }
        }
        message = "Sorted by: " + sortDesc;
    }

    private void applyWatch(String target) {
        Optional<DataRecord> found = dataStore.getById(target);
        if (found.isEmpty()) found = dataStore.findByName(target);
        // fuzzy: match by id substring
        if (found.isEmpty()) {
            found = dataStore.getAll().stream()
                    .filter(r -> r.getId().contains(target) || r.getName().contains(target))
                    .findFirst();
        }
        if (found.isPresent()) {
            watchId = found.get().getId();
            mode = "watch";
            message = "Watching: " + found.get().getName();
        } else {
            message = "Not found: " + target;
        }
    }

    // ── Renderer ──────────────────────────────────────────────────────────────
    private void render() {
        StringBuilder sb = new StringBuilder();
        sb.append(CLEAR);
        renderHeader(sb);
        switch (mode) {
            case "stats"   -> renderStats(sb);
            case "watch"   -> renderWatch(sb);
            case "sources" -> renderSources(sb);
            default        -> renderList(sb);
        }
        renderFooter(sb);
        System.out.print(sb);
        System.out.flush();
    }

    private void renderHeader(StringBuilder sb) {
        String now = LocalDateTime.now().format(DT);
        sb.append(B).append(WHITE)
          .append("+----------------------------------------------------------------------+\n")
          .append(String.format("|  %s>%s DataMonitor Admin Console          %s  |\n", CYAN, WHITE, now))
          .append("+----------------------------------------------------------------------+\n")
          .append(R);
    }

    // ── LIST view ─────────────────────────────────────────────────────────────
    private void renderList(StringBuilder sb) {
        List<DataRecord> rows = dataStore.getAll().stream()
                .filter(currentFilter).sorted(currentSort)
                .collect(Collectors.toList());

        sb.append(B)
          .append(String.format("  %-6s %-24s %14s  %-6s %-8s %6s%n",
                  "SRC", "Name", "Value", "Status", "Updated", "Upd#"))
          .append(R)
          .append("  ").append("-".repeat(70)).append("\n");

        String prevSrc = null;
        for (DataRecord r : rows) {
            // Source group separator
            if (!r.getSource().equals(prevSrc)) {
                if (prevSrc != null) sb.append("  ").append("- ".repeat(35)).append("\n");
                prevSrc = r.getSource();
            }
            String srcLabel = srcColor(r.getSource()) + String.format("%-6s", r.getSource()) + R;
            String valStr   = String.format("%10.2f %-4s", r.getValue(), r.getUnit()).trim();
            String statusStr = colorStatus(r.getStatus(), String.format("%-6s", r.getStatus()));
            sb.append(String.format("  %s %-24s %14s  %s %-8s %6d%n",
                    srcLabel, truncate(r.getName(), 24), valStr,
                    statusStr, r.getLastUpdatedStr(), r.getUpdateCount()));
        }

        sb.append("  ").append("-".repeat(70)).append("\n");
        sb.append(String.format("  %d / %d records   filter: %-20s sort: %s%n",
                rows.size(), dataStore.size(), filterDesc, sortDesc));
    }

    // ── STATS view ────────────────────────────────────────────────────────────
    private void renderStats(StringBuilder sb) {
        sb.append(B).append("  [ Statistics ]\n").append(R)
          .append("  ").append("─".repeat(70)).append("\n");

        Map<DataRecord.Status, Long> summary = dataStore.getStatusSummary();
        long ok    = summary.getOrDefault(DataRecord.Status.OK,    0L);
        long warn  = summary.getOrDefault(DataRecord.Status.WARN,  0L);
        long error = summary.getOrDefault(DataRecord.Status.ERROR, 0L);

        sb.append(String.format("  Total: %d   %s: %d   %s: %d   %s: %d%n",
                ok + warn + error,
                colorStatus(DataRecord.Status.OK,    "OK"),    ok,
                colorStatus(DataRecord.Status.WARN,  "WARN"),  warn,
                colorStatus(DataRecord.Status.ERROR, "ERROR"), error));

        // Per-source breakdown
        sb.append("\n");
        Map<String, List<DataRecord>> bySrc = dataStore.getAll().stream()
                .collect(Collectors.groupingBy(DataRecord::getSource));

        bySrc.entrySet().stream()
             .sorted(Map.Entry.comparingByKey())
             .forEach(e -> {
                 long cnt = e.getValue().size();
                 long errCnt  = e.getValue().stream().filter(r -> r.getStatus() == DataRecord.Status.ERROR).count();
                 long warnCnt = e.getValue().stream().filter(r -> r.getStatus() == DataRecord.Status.WARN).count();
                 sb.append(String.format("  %s%-6s%s  records: %2d   WARN: %d   ERROR: %d%n",
                         srcColor(e.getKey()), e.getKey(), R, cnt, warnCnt, errCnt));
             });

        // Anomalies
        List<DataRecord> anomalies = dataStore.getAll().stream()
                .filter(r -> r.getStatus() != DataRecord.Status.OK)
                .sorted(Comparator.comparingInt(r -> r.getStatus().ordinal()))
                .collect(Collectors.toList());

        if (!anomalies.isEmpty()) {
            sb.append("\n  ").append(B).append("Anomalies:\n").append(R);
            for (DataRecord r : anomalies) {
                sb.append(String.format("  %-6s %-24s %10.2f %-4s  %s%n",
                        srcColor(r.getSource()) + r.getSource() + R,
                        r.getName(), r.getValue(), r.getUnit(),
                        colorStatus(r.getStatus(), r.getStatus().name())));
            }
        }

        sb.append("  ").append("-".repeat(70)).append("\n");
    }

    // ── SOURCES view ──────────────────────────────────────────────────────────
    private void renderSources(StringBuilder sb) {
        sb.append(B).append("  [ Data Sources ]\n").append(R)
          .append("  ").append("─".repeat(70)).append("\n");

        sb.append(B).append(String.format("  %-8s %-6s %-10s %6s  %s%n",
                "ID", "TYPE", "STATUS", "REC", "TARGET")).append(R);

        for (DataSource src : sourceManager.getSources()) {
            String statusStr = switch (src.getStatus()) {
                case CONNECTED  -> GREEN  + "CONNECTED" + R;
                case ERROR      -> RED    + "ERROR    " + R;
                case STARTING   -> YELLOW + "STARTING " + R;
                case STOPPED    -> "STOPPED  ";
            };
            String target = truncate(src.getTarget(), 45);
            sb.append(String.format("  %-8s %s%-6s%s %-18s %6d  %s%n",
                    src.getId(),
                    srcColor(src.getType()), src.getType(), R,
                    statusStr,
                    src.getRecordCount(),
                    target));

            if (src.getStatus() == DataSource.SourceStatus.ERROR && !src.getLastError().isEmpty()) {
                sb.append(RED).append("           ↳ ").append(truncate(src.getLastError(), 60)).append(R).append("\n");
            }
        }

        sb.append("  ").append("-".repeat(70)).append("\n");
        sb.append("  Type 'list' to return to record view.\n");
    }

    // ── WATCH view ────────────────────────────────────────────────────────────
    private void renderWatch(StringBuilder sb) {
        if (watchId == null) { sb.append("  No watch target.\n"); return; }
        Optional<DataRecord> opt = dataStore.getById(watchId);
        if (opt.isEmpty())   { sb.append("  Record not found.\n"); return; }

        DataRecord r = opt.get();
        sb.append(B).append("  [ Watch: ").append(r.getName()).append(" ]\n").append(R)
          .append("  ").append("─".repeat(70)).append("\n");
        sb.append(String.format("  Source   : %s%s%s%n", srcColor(r.getSource()), r.getSource(), R));
        sb.append(String.format("  ID       : %s%n",     r.getId()));
        sb.append(String.format("  Name     : %s%n",     r.getName()));
        sb.append(String.format("  Value    : %.4f %s%n", r.getValue(), r.getUnit()));
        sb.append(String.format("  Status   : %s%n",     colorStatus(r.getStatus(), r.getStatus().name())));
        sb.append(String.format("  Updated  : %s  (#%d)%n", r.getLastUpdatedStr(), r.getUpdateCount()));

        List<Double> hist = dataStore.getHistory(watchId);
        if (!hist.isEmpty()) {
            sb.append("\n  Recent values:\n  ");
            for (Double v : hist) sb.append(String.format("%.1f  ", v));
            sb.append("\n\n");
            sb.append("  Trend: ").append(sparkline(hist)).append("\n");
        }

        sb.append("  ").append("-".repeat(70)).append("\n");
        sb.append("  Type 'list' to return.\n");
    }

    // ── Footer ────────────────────────────────────────────────────────────────
    private void renderFooter(StringBuilder sb) {
        sb.append("\n");
        if (!message.isEmpty())
            sb.append(YELLOW).append("  ► ").append(message).append(R).append("\n");
        sb.append(B)
          .append("  Commands: ").append(R)
          .append("list | filter <field> <value> | sort <field> | ")
          .append("stats | sources | watch <id|name> | refresh <sec> | quit\n\n");
    }

    // ── Helpers ───────────────────────────────────────────────────────────────
    private String colorStatus(DataRecord.Status s, String label) {
        return switch (s) {
            case OK    -> GREEN        + label + R;
            case WARN  -> YELLOW       + label + R;
            case ERROR -> RED + B      + label + R;
        };
    }

    private String srcColor(String src) {
        return switch (src.toUpperCase()) {
            case "FILE" -> BLUE;
            case "JSON" -> CYAN;
            case "DB"   -> YELLOW;
            default     -> WHITE;
        };
    }

    private String sparkline(List<Double> values) {
        String[] bars = {" ", ".", ":", "!", "|", "I", "H", "#", "@"};
        double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
        double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        double range = max - min;
        StringBuilder sb = new StringBuilder();
        for (double v : values) {
            int idx = range == 0 ? 4 : (int) Math.round((v - min) / range * (bars.length - 1));
            sb.append(CYAN).append(bars[Math.max(0, Math.min(bars.length - 1, idx))]).append(R);
        }
        sb.append(String.format("  [%.1f ~ %.1f]", min, max));
        return sb.toString();
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
