package com.fabianlewis.wavecast;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** Everything WAVECAST remembers, kept on the phone. */
public class Store {
    private final SharedPreferences sp;

    public Store(Context c) { sp = c.getSharedPreferences("wavecast", 0); }

    public String str(String k, String d) { return sp.getString(k, d); }
    public void str(String k, String v) { sp.edit().putString(k, v).apply(); }
    public int num(String k, int d) { return sp.getInt(k, d); }
    public void num(String k, int v) { sp.edit().putInt(k, v).apply(); }
    public boolean flag(String k, boolean d) { return sp.getBoolean(k, d); }
    public void flag(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }

    public JSONArray list(String k) {
        try { return new JSONArray(sp.getString(k, "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    public void list(String k, JSONArray a) { sp.edit().putString(k, a.toString()).apply(); }

    public static JSONArray remove(JSONArray a, int i) {
        JSONArray o = new JSONArray();
        for (int j = 0; j < a.length(); j++) if (j != i) o.put(a.opt(j));
        return o;
    }

    public static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put(String.valueOf(kv[i]), kv[i + 1]); } catch (Exception ignored) { }
        return o;
    }
}
