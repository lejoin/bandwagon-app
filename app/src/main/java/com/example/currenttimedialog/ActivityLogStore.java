package com.example.currenttimedialog;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

public final class ActivityLogStore {
    private static final int MAX_ITEMS = 200;
    private final SharedPreferences preferences;
    public ActivityLogStore(Context context) { preferences = context.getSharedPreferences("local_activity", Context.MODE_PRIVATE); }
    public List<String> load() {
        List<String> result = new ArrayList<>();
        try { JSONArray a = new JSONArray(preferences.getString("items", "[]")); for (int i = 0; i < a.length(); i++) result.add(a.getString(i)); } catch (Exception ignored) {}
        return result;
    }
    public void save(List<String> items) {
        JSONArray a = new JSONArray(); for (int i = 0; i < Math.min(MAX_ITEMS, items.size()); i++) a.put(items.get(i));
        preferences.edit().putString("items", a.toString()).apply();
    }
}
