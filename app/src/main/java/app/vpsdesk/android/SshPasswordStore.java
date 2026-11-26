package app.vpsdesk.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class SshPasswordStore {
    private static final String ALIAS = "vpsdesk.ssh.passwords.v1";
    private final SharedPreferences preferences;

    SshPasswordStore(Context context) {
        preferences = context.getSharedPreferences("ssh_passwords", Context.MODE_PRIVATE);
    }

    Saved load(String profile) throws JSONException {
        String value = preferences.getString(profile, null);
        if (value == null) {
            return null;
        }
        JSONObject saved = new JSONObject(value);
        return new Saved(saved.getString("host"), saved.getInt("port"),
                saved.getString("user"), saved.getString("ciphertext"));
    }

    byte[] unlock(String profile, Saved saved) throws Exception {
        return KeystoreCipher.decrypt(ALIAS, saved.ciphertext(),
                binding(profile, saved.host(), saved.port(), saved.user()));
    }

    void save(String profile, SshShell.Login login) throws Exception {
        byte[] binding = binding(profile, login.host(), login.port(), login.username());
        JSONObject saved = new JSONObject()
                .put("host", login.host())
                .put("port", login.port())
                .put("user", login.username())
                .put("ciphertext", KeystoreCipher.encrypt(ALIAS, login.secret(), binding));
        if (!preferences.edit().putString(profile, saved.toString()).commit()) {
            throw new IOException("Cannot save SSH password");
        }
    }

    void forget(String profile) {
        preferences.edit().remove(profile).apply();
    }

    private static byte[] binding(String profile, String host, int port, String user) {
        return new JSONArray().put(profile).put(host.toLowerCase(Locale.ROOT)).put(port).put(user)
                .toString().getBytes(StandardCharsets.UTF_8);
    }

    record Saved(String host, int port, String user, String ciphertext) {
        boolean matches(String address, int destination, String username) {
            return port == destination && user.equals(username) && host.equalsIgnoreCase(address);
        }
    }
}
