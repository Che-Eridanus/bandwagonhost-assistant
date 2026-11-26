package app.vpsdesk.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class HostStore {
    private static final String ALIAS = "vpsdesk.hosts.v1";
    private final SharedPreferences preferences;

    HostStore(Context context) {
        preferences = context.getSharedPreferences("vpsdesk", Context.MODE_PRIVATE);
    }

    List<Host> load() throws Exception {
        List<Host> hosts = new ArrayList<>();
        String saved = preferences.getString("hosts", null);
        if (saved == null) {
            return hosts;
        }
        byte[] plain = KeystoreCipher.decrypt(ALIAS, saved, null);
        JSONArray items = new JSONArray(new String(plain, StandardCharsets.UTF_8));
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            hosts.add(new Host(item.getString("veid"), item.getString("name"), item.getString("key")));
        }
        return hosts;
    }

    void save(List<Host> hosts, String selected) throws Exception {
        JSONArray items = new JSONArray();
        for (Host host : hosts) {
            items.put(new JSONObject().put("veid", host.veid()).put("name", host.name()).put("key", host.key()));
        }
        String saved = KeystoreCipher.encrypt(ALIAS, items.toString().getBytes(StandardCharsets.UTF_8), null);
        if (!preferences.edit().putString("hosts", saved).putString("selected", selected).commit()) {
            throw new IOException("Cannot save profiles");
        }
    }

    String selected() {
        return preferences.getString("selected", "");
    }

    void select(String veid) {
        preferences.edit().putString("selected", veid).apply();
    }
}
