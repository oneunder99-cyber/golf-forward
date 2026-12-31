package kr.golfforward;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** 설정, 기록, 전송 대기열, 중복 방지 정보를 폰 안에 저장한다. */
final class Prefs {

    private static final String NAME = "golf_forward";
    static final long DEDUPE_MS = 30L * 60 * 1000;
    private static final int MAX_LOG = 100;
    private static final int MAX_ROOMS = 12;

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /* ---------- 설정 ---------- */

    static boolean enabled(Context c) { return sp(c).getBoolean("enabled", true); }
    static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("enabled", v).apply(); }

    static String room(Context c) { return sp(c).getString("room", "").trim(); }
    static void setRoom(Context c, String v) { sp(c).edit().putString("room", v == null ? "" : v.trim()).apply(); }

    static String golfWords(Context c) { return sp(c).getString("golf", GolfFilter.DEFAULT_GOLF); }
    static String requiredWords(Context c) { return sp(c).getString("required", GolfFilter.DEFAULT_REQUIRED); }
    static String excludeWords(Context c) { return sp(c).getString("exclude", GolfFilter.DEFAULT_EXCLUDE); }

    static void setWords(Context c, String golf, String required, String exclude) {
        sp(c).edit().putString("golf", golf).putString("required", required).putString("exclude", exclude).apply();
    }

    static GolfFilter filter(Context c) {
        return new GolfFilter(golfWords(c), requiredWords(c), excludeWords(c));
    }

    static long getLong(Context c, String key, long def) { return sp(c).getLong(key, def); }
    static void putLong(Context c, String key, long v) { sp(c).edit().putLong(key, v).apply(); }

    static String lastScreen(Context c) { return sp(c).getString("lastScreen", ""); }
    static void setLastScreen(Context c, String v) { sp(c).edit().putString("lastScreen", v).apply(); }

    /* ---------- 기록 ---------- */

    static synchronized void log(Context c, String msg) {
        JSONArray old = arr(sp(c).getString("log", "[]"));
        JSONArray now = new JSONArray();
        now.put(stamp() + "  " + msg);
        for (int i = 0; i < old.length() && now.length() < MAX_LOG; i++) now.put(old.optString(i));
        sp(c).edit().putString("log", now.toString()).apply();
    }

    static synchronized List<String> logs(Context c) {
        JSONArray a = arr(sp(c).getString("log", "[]"));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    static synchronized void clearLog(Context c) { sp(c).edit().putString("log", "[]").apply(); }

    /* ---------- 최근 알림이 온 단톡방 이름 (화면에서 눌러서 선택) ---------- */

    static synchronized void noteRoom(Context c, String room) {
        if (room == null || room.trim().isEmpty()) return;
        room = room.trim();
        JSONArray old = arr(sp(c).getString("rooms", "[]"));
        if (old.length() > 0 && room.equals(old.optString(0))) return;
        JSONArray now = new JSONArray();
        now.put(room);
        for (int i = 0; i < old.length() && now.length() < MAX_ROOMS; i++) {
            if (!room.equals(old.optString(i))) now.put(old.optString(i));
        }
        sp(c).edit().putString("rooms", now.toString()).apply();
    }

    static synchronized List<String> recentRooms(Context c) {
        JSONArray a = arr(sp(c).getString("rooms", "[]"));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    /* ---------- 중복 방지 ---------- */

    /** 30분 안에 같은 내용을 이미 처리했으면 true. 처음이면 기록하고 false. */
    static synchronized boolean checkAndMarkSeen(Context c, String key) {
        JSONObject o = obj(sp(c).getString("seen", "{}"));
        long now = System.currentTimeMillis();
        List<String> expired = new ArrayList<>();
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (now - o.optLong(k) > DEDUPE_MS) expired.add(k);
        }
        for (String k : expired) o.remove(k);

        boolean dup = o.has(key);
        if (!dup) {
            try { o.put(key, now); } catch (JSONException ignored) {}
        }
        sp(c).edit().putString("seen", o.toString()).apply();
        return dup;
    }

    /* ---------- 전송 대기열 (폰이 꺼졌다 켜져도 남아 있음) ---------- */

    static synchronized void queueAdd(Context c, String text, String source) {
        JSONArray q = arr(sp(c).getString("queue", "[]"));
        JSONObject item = new JSONObject();
        try {
            item.put("t", text);
            item.put("s", source);
            item.put("at", System.currentTimeMillis());
        } catch (JSONException ignored) {}
        q.put(item);
        sp(c).edit().putString("queue", q.toString()).apply();
    }

    static synchronized JSONObject queuePeek(Context c) {
        JSONArray q = arr(sp(c).getString("queue", "[]"));
        return q.length() == 0 ? null : q.optJSONObject(0);
    }

    static synchronized void queueRemoveHead(Context c) {
        JSONArray q = arr(sp(c).getString("queue", "[]"));
        if (q.length() == 0) return;
        q.remove(0);
        sp(c).edit().putString("queue", q.toString()).apply();
    }

    static synchronized int queueSize(Context c) {
        return arr(sp(c).getString("queue", "[]")).length();
    }

    static synchronized void queueClear(Context c) {
        sp(c).edit().putString("queue", "[]").apply();
    }

    /* ---------- 도구 ---------- */

    static String stamp() {
        return new SimpleDateFormat("MM/dd HH:mm:ss", Locale.KOREA).format(new Date());
    }

    private static JSONArray arr(String s) {
        try { return new JSONArray(s); } catch (JSONException e) { return new JSONArray(); }
    }

    private static JSONObject obj(String s) {
        try { return new JSONObject(s); } catch (JSONException e) { return new JSONObject(); }
    }
}
