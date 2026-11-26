package app.vpsdesk.android;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

final class KiwiData {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    static String text(JSONObject value, String field) {
        return value.isNull(field) ? "" : value.optString(field).trim();
    }

    static double number(JSONObject object, String field) {
        double value = object.optDouble(field);
        return Double.isFinite(value) && value >= 0 ? value : Double.NaN;
    }

    static String bytes(double value) {
        if (!Double.isFinite(value) || value < 0) {
            return "未知";
        }
        String[] units = {"B", "KiB", "MiB", "GiB", "TiB", "PiB"};
        int index = 0;
        while (value >= 1024 && index < units.length - 1) {
            value /= 1024;
            index++;
        }
        return String.format(Locale.US, "%.1f %s", value, units[index]);
    }

    static String date(long seconds) {
        return seconds <= 0 ? "" : DATE.format(Instant.ofEpochSecond(seconds));
    }

    static List<String> strings(JSONArray values) {
        List<String> result = new ArrayList<>();
        if (values != null) {
            for (int i = 0; i < values.length(); i++) {
                String value = values.optString(i, "").trim();
                if (!values.isNull(i) && !value.isEmpty()) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    static List<Item> backups(JSONObject response) {
        List<Item> result = new ArrayList<>();
        JSONObject keyed = response.optJSONObject("backups");
        if (keyed != null) {
            Iterator<String> keys = keyed.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject value = keyed.optJSONObject(key);
                if (value != null && !key.isEmpty()) {
                    result.add(new Item(key, value));
                }
            }
        }
        JSONArray sequence = response.optJSONArray("backups");
        if (sequence != null) {
            for (int i = 0; i < sequence.length(); i++) {
                JSONObject value = sequence.optJSONObject(i);
                if (value != null) {
                    result.add(new Item(text(value, "backupToken"), value));
                }
            }
        }
        result.sort(Comparator.comparingLong((Item item) -> item.data.optLong("timestamp")).reversed());
        return result;
    }

    static List<Sample> samples(JSONObject response) {
        List<Sample> result = new ArrayList<>();
        JSONArray rows = response.optJSONArray("data");
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || row.optLong("timestamp") <= 0) {
                    continue;
                }
                result.add(new Sample(row.optLong("timestamp"), new double[]{
                        number(row, "cpu_usage"), number(row, "network_in_bytes"),
                        number(row, "network_out_bytes"), number(row, "disk_read_bytes"),
                        number(row, "disk_write_bytes")
                }));
            }
        }
        result.sort(Comparator.comparingLong(Sample::time));
        return result;
    }

    record Item(String id, JSONObject data) {}

    record Sample(long time, double[] values) {}
}
