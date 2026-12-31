package kr.golfforward;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;

import org.json.JSONObject;

/**
 * 전송 담당. 모든 일은 전용 작업 스레드 하나에서 순서대로 처리한다.
 *
 *  1) 빠른 전송: 단톡방 알림의 '답장' 기능으로 보냄 (화면 꺼져 있어도 됨, 1초 내외)
 *  2) 공유 방식: 1)이 안 되면 화면을 켜고 카톡 공유 화면에서 단톡방을 눌러 보냄 (접근성 필요)
 *  3) 둘 다 안 되면 대기열에 남겨 두고 다시 시도
 */
final class Forwarder {

    private static Forwarder instance;

    static synchronized Forwarder get(Context c) {
        if (instance == null) instance = new Forwarder(c.getApplicationContext());
        return instance;
    }

    private static final long LOOP_MS = 60_000;
    private static final long UPDATE_EVERY_MS = 30L * 60 * 1000;
    private static final long WAIT_LOG_EVERY_MS = 10L * 60 * 1000;

    private final Context ctx;
    private final Handler worker;

    private boolean shareBusy = false;
    private long nextShareAt = 0;
    private int shareFailures = 0;
    private boolean warnedNoRoom = false;
    private long lastWaitLogAt = 0;
    private long lastUpdateCheckAt = 0;

    private Forwarder(Context c) {
        ctx = c;
        HandlerThread t = new HandlerThread("gf-worker");
        t.start();
        worker = new Handler(t.getLooper());
        worker.postDelayed(loop, 5_000);
    }

    Handler worker() { return worker; }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            processNow();
            long now = System.currentTimeMillis();
            if (!shareBusy && Prefs.queueSize(ctx) == 0 && now - lastUpdateCheckAt > UPDATE_EVERY_MS) {
                lastUpdateCheckAt = now;
                Updater.check(ctx, false);
            }
            worker.postDelayed(this, LOOP_MS);
        }
    };

    /** 골프 예약으로 판단된 내용을 보낸다 (중복이면 무시) */
    void submit(final String text, final String source) {
        worker.post(() -> {
            if (!Prefs.enabled(ctx)) return;
            String key = GolfFilter.normalize(text);
            if (key.isEmpty()) return;
            if (Prefs.checkAndMarkSeen(ctx, key)) {
                Prefs.log(ctx, "중복이라 건너뜀 (" + source + ")");
                return;
            }
            Prefs.queueAdd(ctx, text, source);
            Prefs.log(ctx, "골프 예약 감지 (" + source + ")");
            processNow();
        });
    }

    /** 화면의 [테스트 전송] */
    void submitTest(final String text) {
        worker.post(() -> {
            Prefs.queueAdd(ctx, text, "테스트");
            Prefs.log(ctx, "테스트 전송 요청");
            nextShareAt = 0;
            processNow();
        });
    }

    /** 단톡방 답장 통로가 새로 생겼을 때 등 */
    void kick() { worker.post(this::processNow); }

    /** 공유 방식 재시도 대기를 무시하고 바로 시도 */
    void retryNow() {
        worker.post(() -> {
            nextShareAt = 0;
            shareFailures = 0;
            processNow();
        });
    }

    private void processNow() {
        if (shareBusy) return;
        JSONObject item = Prefs.queuePeek(ctx);
        if (item == null) return;

        String room = Prefs.room(ctx);
        if (room.isEmpty()) {
            if (!warnedNoRoom) {
                Prefs.log(ctx, "⚠ 단톡방 이름이 비어 있어서 보내지 못하고 대기 중");
                warnedNoRoom = true;
            }
            return;
        }
        warnedNoRoom = false;

        final String text = item.optString("t");
        final String source = item.optString("s");

        // 1) 빠른 전송
        if (sendViaReply(room, text)) {
            Prefs.queueRemoveHead(ctx);
            shareFailures = 0;
            nextShareAt = 0;
            Prefs.log(ctx, "✅ 전송 완료 [빠른 전송] (" + source + ")");
            worker.post(this::processNow);
            return;
        }

        // 2) 공유 방식
        if (!ShareSendService.isRunning()) {
            long now = System.currentTimeMillis();
            if (now - lastWaitLogAt > WAIT_LOG_EVERY_MS) {
                lastWaitLogAt = now;
                Prefs.log(ctx, "대기 중 " + Prefs.queueSize(ctx) + "건: 단톡방 알림을 아직 못 받았고 접근성 권한이 꺼져 있음");
            }
            return;
        }
        if (System.currentTimeMillis() < nextShareAt) return;

        shareBusy = true;
        Prefs.log(ctx, "빠른 전송 불가 → 공유 방식으로 전송 시도");
        ShareSendService.request(room, text, ok -> worker.post(() -> {
            shareBusy = false;
            if (ok) {
                Prefs.queueRemoveHead(ctx);
                shareFailures = 0;
                nextShareAt = 0;
                Prefs.log(ctx, "✅ 전송 완료 [공유 방식] (" + source + ")");
                processNow();
            } else {
                shareFailures++;
                long wait = Math.min(60_000L << Math.min(shareFailures - 1, 5), 30L * 60 * 1000);
                nextShareAt = System.currentTimeMillis() + wait;
                Prefs.log(ctx, "❌ 공유 방식 실패 → " + (wait / 60_000) + "분 뒤 다시 시도 (대기 "
                        + Prefs.queueSize(ctx) + "건)");
            }
        }));
    }

    private boolean sendViaReply(String room, String text) {
        Notification.Action a = KakaoNoti.getSession(room);
        if (a == null) return false;
        try {
            RemoteInput[] ris = a.getRemoteInputs();
            Intent intent = new Intent();
            Bundle results = new Bundle();
            for (RemoteInput ri : ris) results.putCharSequence(ri.getResultKey(), text);
            RemoteInput.addResultsToIntent(ris, intent, results);
            a.actionIntent.send(ctx, 0, intent);
            return true;
        } catch (PendingIntent.CanceledException e) {
            KakaoNoti.removeSession(room);
            return false;
        } catch (Exception e) {
            Prefs.log(ctx, "빠른 전송 오류: " + e.getClass().getSimpleName());
            return false;
        }
    }
}
