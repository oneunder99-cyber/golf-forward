package kr.golfforward;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 휴대폰 문자함에서 새 문자 원문을 직접 읽는다.
 * - 단문(SMS): content://sms
 * - 장문/[Web발신](LMS·MMS): content://mms (본문은 part 에 있음)
 * 알림 글자는 길면 잘릴 수 있어서, 원문은 문자함에서 가져온다.
 */
final class SmsReader {

    static final class Msg {
        final String key;
        final String body;
        Msg(String key, String body) { this.key = key; this.body = body; }
    }

    private static final Uri SMS_ALL = Uri.parse("content://sms");
    private static final Uri SMS_INBOX = Uri.parse("content://sms/inbox");
    private static final Uri MMS_ALL = Uri.parse("content://mms");
    private static final Uri MMS_INBOX = Uri.parse("content://mms/inbox");
    private static final Uri MMS_PART = Uri.parse("content://mms/part");

    private static final int MMS_TYPE_NOTIFICATION = 130; // 아직 내려받는 중
    private static final long NOT_READY_GIVE_UP_MS = 3 * 60 * 1000;

    private SmsReader() {}

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    /** 처음 권한을 받은 순간까지의 문자는 옛 문자로 보고 건너뛴다. */
    static synchronized void initBaseline(Context c) {
        if (!hasPermission(c)) return;
        if (Prefs.getLong(c, "lastSms", -1) < 0) Prefs.putLong(c, "lastSms", maxId(c, SMS_ALL));
        if (Prefs.getLong(c, "lastMms", -1) < 0) Prefs.putLong(c, "lastMms", maxId(c, MMS_ALL));
    }

    private static long maxId(Context c, Uri uri) {
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{"_id"}, null, null, "_id DESC")) {
            if (cur != null && cur.moveToFirst()) return cur.getLong(0);
        } catch (Exception ignored) {}
        return 0;
    }

    /** 지난번 이후 새로 들어온 받은 문자들 (오래된 것부터) */
    static synchronized List<Msg> readNew(Context c) {
        List<Msg> out = new ArrayList<>();
        if (!hasPermission(c)) return out;
        initBaseline(c);

        // 단문
        long lastSms = Prefs.getLong(c, "lastSms", 0);
        try (Cursor cur = c.getContentResolver().query(SMS_INBOX, new String[]{"_id", "body"},
                "_id > ?", new String[]{String.valueOf(lastSms)}, "_id ASC")) {
            if (cur != null) {
                while (cur.moveToNext()) {
                    long id = cur.getLong(0);
                    String body = cur.getString(1);
                    if (id > lastSms) lastSms = id;
                    if (body != null && !body.isEmpty()) out.add(new Msg("sms:" + id, body));
                }
            }
        } catch (Exception ignored) {}
        Prefs.putLong(c, "lastSms", lastSms);

        // 장문 / [Web발신]
        long lastMms = Prefs.getLong(c, "lastMms", 0);
        try (Cursor cur = c.getContentResolver().query(MMS_INBOX, new String[]{"_id", "m_type", "date"},
                "_id > ?", new String[]{String.valueOf(lastMms)}, "_id ASC")) {
            if (cur != null) {
                while (cur.moveToNext()) {
                    long id = cur.getLong(0);
                    int type = cur.getInt(1);
                    long dateMs = cur.getLong(2) * 1000L;
                    boolean old = System.currentTimeMillis() - dateMs > NOT_READY_GIVE_UP_MS;

                    if (type == MMS_TYPE_NOTIFICATION && !old) break;   // 다운로드 끝나면 다시 봄
                    String body = mmsText(c, id);
                    if (body.isEmpty() && !old) break;                   // 본문 저장 전이면 다시 봄

                    lastMms = id;
                    if (!body.isEmpty()) out.add(new Msg("mms:" + id, body));
                }
            }
        } catch (Exception ignored) {}
        Prefs.putLong(c, "lastMms", lastMms);

        return out;
    }

    private static String mmsText(Context c, long mid) {
        StringBuilder sb = new StringBuilder();
        try (Cursor cur = c.getContentResolver().query(MMS_PART, new String[]{"_id", "ct", "_data", "text"},
                "mid=?", new String[]{String.valueOf(mid)}, "_id ASC")) {
            if (cur != null) {
                while (cur.moveToNext()) {
                    if (!"text/plain".equals(cur.getString(1))) continue;
                    String t = cur.getString(2) != null ? readPart(c, cur.getLong(0)) : cur.getString(3);
                    if (t != null && !t.isEmpty()) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(t);
                    }
                }
            }
        } catch (Exception ignored) {}
        return sb.toString();
    }

    private static String readPart(Context c, long partId) {
        try (InputStream in = c.getContentResolver().openInputStream(Uri.parse("content://mms/part/" + partId))) {
            if (in == null) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
