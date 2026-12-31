package kr.golfforward;

import android.app.Notification;
import android.content.ComponentName;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.List;

/**
 * 알림 감시 + 문자함 감시. 알림 접근 권한을 주면 시스템이 계속 켜 둔다.
 *  - 카톡 알림: 알림톡/1:1 → 골프 예약이면 전달, 목적지 단톡방 → 답장 통로 저장
 *  - 문자: 문자함 변화 또는 문자 알림이 오면 문자함에서 새 문자 원문을 읽음
 */
public class NotiListener extends NotificationListenerService {

    static final String KAKAO = "com.kakao.talk";
    static final List<String> SMS_PKGS = Arrays.asList(
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging");

    private static final int SMS_FALLBACK_TRIES = 3;

    private static volatile NotiListener running;

    static boolean isRunning() { return running != null; }

    /** 문자 권한을 나중에 준 경우 화면에서 호출 */
    static void onSmsPermissionGranted() {
        NotiListener l = running;
        if (l != null) l.fw.worker().post(l::registerSmsObserver);
    }

    private Forwarder fw;
    private ContentObserver smsObserver;
    private boolean loggedNoRoom = false;

    // 문자함에서 못 읽었을 때 쓰는 알림 글자 (작업 스레드에서만 사용)
    private String smsFallback;
    private int smsFallbackTries;

    @Override
    public void onListenerConnected() {
        running = this;
        fw = Forwarder.get(this);
        fw.worker().post(this::registerSmsObserver);
        Prefs.log(this, "알림 감시 시작");
        fw.kick();
    }

    @Override
    public void onListenerDisconnected() {
        running = null;
        unregisterSmsObserver();
        try {
            requestRebind(new ComponentName(this, NotiListener.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onDestroy() {
        running = null;
        unregisterSmsObserver();
        super.onDestroy();
    }

    private void registerSmsObserver() {
        if (smsObserver != null || !SmsReader.hasPermission(this)) return;
        SmsReader.initBaseline(this);
        smsObserver = new ContentObserver(fw.worker()) {
            @Override public void onChange(boolean selfChange) { scheduleSmsCheck(null); }
        };
        try {
            getContentResolver().registerContentObserver(Uri.parse("content://mms-sms/"), true, smsObserver);
        } catch (Exception e) {
            smsObserver = null;
            Prefs.log(this, "문자함 감시 등록 실패: " + e.getClass().getSimpleName());
        }
    }

    private void unregisterSmsObserver() {
        if (smsObserver != null) {
            try { getContentResolver().unregisterContentObserver(smsObserver); } catch (Exception ignored) {}
            smsObserver = null;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!Prefs.enabled(this) || fw == null) return;
            String pkg = sbn.getPackageName();
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;

            if (KAKAO.equals(pkg)) {
                handleKakao(n);
            } else if (SMS_PKGS.contains(pkg)) {
                scheduleSmsCheck(KakaoNoti.message(n.extras));
            }
        } catch (Exception e) {
            Prefs.log(this, "알림 처리 오류: " + e.getClass().getSimpleName());
        }
    }

    private void handleKakao(Notification n) {
        Bundle ex = n.extras;
        String room = KakaoNoti.room(ex);
        boolean group = KakaoNoti.isGroup(ex);
        String target = Prefs.room(this);

        if (group) {
            Prefs.noteRoom(this, room);
            if (room == null && !loggedNoRoom) {
                loggedNoRoom = true;
                Prefs.log(this, "단톡방 알림에 방 이름이 없음 (" + KakaoNoti.describe(ex) + ")");
            }
        }

        if (room != null && !target.isEmpty() && room.equals(target)) {
            Notification.Action reply = KakaoNoti.replyAction(n);
            if (reply != null) {
                boolean had = KakaoNoti.hasSession(target);
                KakaoNoti.putSession(target, reply);
                if (!had) Prefs.log(this, "단톡방 빠른 전송 준비 완료");
                fw.kick();
            }
            return;
        }

        if (group) return; // 다른 단톡방 대화는 전달하지 않음

        String text = KakaoNoti.message(ex);
        if (text != null && Prefs.filter(this).matches(text)) {
            fw.submit(text, "카톡: " + room);
        }
    }

    /* ---------- 문자 ---------- */

    private void scheduleSmsCheck(final String notificationText) {
        if (fw == null) return;
        fw.worker().post(() -> {
            if (notificationText != null) {
                smsFallback = notificationText;
                smsFallbackTries = 0;
            }
            fw.worker().removeCallbacks(smsCheck);
            fw.worker().postDelayed(smsCheck, 1200);
        });
    }

    private final Runnable smsCheck = new Runnable() {
        @Override public void run() {
            GolfFilter filter = Prefs.filter(NotiListener.this);
            boolean matchedFromInbox = false;
            for (SmsReader.Msg m : SmsReader.readNew(NotiListener.this)) {
                if (filter.matches(m.body)) {
                    matchedFromInbox = true;
                    fw.submit(m.body, "문자");
                }
            }

            if (smsFallback == null) return;
            if (matchedFromInbox || !filter.matches(smsFallback)) {
                smsFallback = null;
                return;
            }
            // 알림은 골프 예약인데 문자함에서 아직 못 찾음 → 잠깐 뒤 다시, 그래도 없으면 알림 글자로 보냄
            smsFallbackTries++;
            if (smsFallbackTries < SMS_FALLBACK_TRIES) {
                fw.worker().postDelayed(this, 2500);
            } else {
                fw.submit(smsFallback, "문자(알림)");
                smsFallback = null;
            }
        }
    };
}
