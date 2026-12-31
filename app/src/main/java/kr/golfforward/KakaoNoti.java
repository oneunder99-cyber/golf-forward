package kr.golfforward;

import android.app.Notification;
import android.app.RemoteInput;
import android.os.Bundle;
import android.os.Parcelable;

import java.util.HashMap;
import java.util.Map;

/** 카카오톡 알림 해석 + 단톡방 '답장' 통로(세션) 보관 */
final class KakaoNoti {

    private KakaoNoti() {}

    /* ---------- 단톡방 답장 통로 ---------- */

    private static final Map<String, Notification.Action> sessions = new HashMap<>();

    static synchronized void putSession(String room, Notification.Action action) {
        sessions.put(room, action);
    }

    static synchronized Notification.Action getSession(String room) {
        return sessions.get(room);
    }

    static synchronized void removeSession(String room) {
        sessions.remove(room);
    }

    static synchronized boolean hasSession(String room) {
        return sessions.containsKey(room);
    }

    /* ---------- 알림 해석 ---------- */

    /** 알림 속 마지막 메시지 본문 (대화형 알림 → 펼친 글 → 기본 글 순) */
    static String message(Bundle ex) {
        if (ex == null) return null;
        try {
            Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
                CharSequence t = ((Bundle) msgs[msgs.length - 1]).getCharSequence("text");
                if (t != null && t.length() > 0) return t.toString();
            }
        } catch (Exception ignored) {}
        CharSequence big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (big != null && big.length() > 0) return big.toString();
        CharSequence txt = ex.getCharSequence(Notification.EXTRA_TEXT);
        return txt == null ? null : txt.toString();
    }

    private static String str(Bundle ex, String key) {
        CharSequence cs = ex.getCharSequence(key);
        if (cs == null) return null;
        String s = cs.toString().trim();
        return s.isEmpty() ? null : s;
    }

    /** 채팅방 이름. 단톡방은 대화 제목/부제목, 1:1·채널은 보낸 사람 이름 */
    static String room(Bundle ex) {
        if (ex == null) return null;
        String conv = str(ex, Notification.EXTRA_CONVERSATION_TITLE);
        if (conv != null) return conv;
        String sub = str(ex, Notification.EXTRA_SUB_TEXT);
        if (sub != null) return sub;
        String sum = str(ex, Notification.EXTRA_SUMMARY_TEXT);
        if (sum != null) return sum;
        String hidden = str(ex, "android.hiddenConversationTitle");
        if (hidden != null) return hidden;
        // 단톡방인데 방 이름이 없으면 제목은 '보낸 사람'이다. 방 이름으로 쓰면 엉뚱한 방으로 나갈 수 있다.
        if (ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)) return null;
        return str(ex, Notification.EXTRA_TITLE);
    }

    /** 방 이름을 못 찾을 때 원인 확인용. 메시지 본문은 넣지 않는다. */
    static String describe(Bundle ex) {
        return "제목=" + str(ex, Notification.EXTRA_TITLE)
                + ", 대화=" + str(ex, Notification.EXTRA_CONVERSATION_TITLE)
                + ", 부제=" + str(ex, Notification.EXTRA_SUB_TEXT)
                + ", 요약=" + str(ex, Notification.EXTRA_SUMMARY_TEXT)
                + ", 단톡=" + ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);
    }

    /** 단톡방(여러 명) 알림인지 */
    static boolean isGroup(Bundle ex) {
        if (ex == null) return false;
        if (ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)) return true;
        String title = str(ex, Notification.EXTRA_TITLE);
        String conv = str(ex, Notification.EXTRA_CONVERSATION_TITLE);
        String sub = str(ex, Notification.EXTRA_SUB_TEXT);
        if (conv != null && !conv.equals(title)) return true;
        return sub != null && !sub.equals(title);
    }

    /** 알림에 붙은 '답장' 버튼 */
    static Notification.Action replyAction(Notification n) {
        if (n.actions == null) return null;
        for (Notification.Action a : n.actions) {
            RemoteInput[] ris = a.getRemoteInputs();
            if (ris != null && ris.length > 0 && a.actionIntent != null) return a;
        }
        return null;
    }
}
