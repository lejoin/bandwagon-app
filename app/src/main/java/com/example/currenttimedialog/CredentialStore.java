package com.example.currenttimedialog;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class CredentialStore {
    private static final String ALIAS = "kiwivm_credentials_v1";
    private static final String PREFS = "secure_servers";
    private static final String VALUE = "encrypted_value";
    private final SharedPreferences preferences;

    public CredentialStore(Context context) { preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    public synchronized List<ServerCredential> load() {
        List<ServerCredential> result = new ArrayList<>();
        String encrypted = preferences.getString(VALUE, null);
        if (encrypted == null) return result;
        try {
            JSONArray array = new JSONArray(decrypt(encrypted));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                result.add(new ServerCredential(item.getString("id"), item.optString("name"), item.getString("veid"), item.getString("apiKey")));
            }
        } catch (Exception ignored) { preferences.edit().remove(VALUE).apply(); }
        return result;
    }

    public synchronized void save(List<ServerCredential> servers) throws Exception {
        JSONArray array = new JSONArray();
        for (ServerCredential server : servers) {
            JSONObject item = new JSONObject();
            item.put("id", server.id); item.put("name", server.name); item.put("veid", server.veid); item.put("apiKey", server.apiKey);
            array.put(item);
        }
        preferences.edit().putString(VALUE, encrypt(array.toString())).apply();
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (store.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) store.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    private String encrypt(String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] data = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "." + Base64.encodeToString(data, Base64.NO_WRAP);
    }

    private String decrypt(String encrypted) throws Exception {
        String[] parts = encrypted.split("\\.", 2);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }
}
