package kr.golfforward;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 공유 방식 전송 (접근성).
 * 카톡 '공유하기' 화면을 연 뒤 → 단톡방 이름을 찾아 누르고 → 확인/보내기 버튼을 누른다.
 * 실패하면 화면에 보이던 글자들을 기록에 남겨서 원인을 찾을 수 있게 한다.
 */
public class ShareSendService extends AccessibilityService {

    interface Callback { void done(boolean ok); }

    private static final String KAKAO = "com.kakao.talk";
    private static final long TIMEOUT_MS = 25_000;

    private static volatile ShareSendService running;

    static boolean isRunning() { return running != null; }

    static void request(String room, String text, Callback cb) {
        ShareSendService s = running;
        if (s == null) { cb.done(false); return; }
        s.main.post(() -> s.startJob(new Job(room, text, cb)));
    }

    private static final class Job {
        final String room, text;
        final Callback cb;
        int state = 0;          // 0: 방 고르기, 1: 확인 누르기, 2: 마무리
        long startedAt, stateAt;
        int clicks = 0;
        boolean searched = false;
        Job(String room, String text, Callback cb) { this.room = room; this.text = text; this.cb = cb; }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Job job;

    @Override protected void onServiceConnected() { running = this; }

    @Override public boolean onUnbind(Intent intent) {
        running = null;
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        running = null;
        super.onDestroy();
    }

    @Override public void onInterrupt() {}

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        Job j = job;
        if (j != null) step(j);
    }

    private void startJob(Job j) {
        if (job != null) finish(job, false, "이전 작업이 끝나지 않아 정리");
        job = j;
        j.startedAt = j.stateAt = SystemClock.uptimeMillis();
        Intent i = new Intent(this, WakeShareActivity.class);
        i.putExtra(WakeShareActivity.EXTRA_TEXT, j.text);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try {
            startActivity(i);
        } catch (Exception e) {
            finish(j, false, "화면 켜기 실패: " + e.getClass().getSimpleName());
            return;
        }
        main.postDelayed(tick, 800);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Job j = job;
            if (j == null) return;
            step(j);
            if (job == j) main.postDelayed(this, 500);
        }
    };

    private void step(Job j) {
        long now = SystemClock.uptimeMillis();
        if (now - j.startedAt > TIMEOUT_MS) {
            finish(j, false, "시간 초과 (단계 " + j.state + ")");
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        CharSequence pkg = root.getPackageName();
        boolean kakao = pkg != null && KAKAO.contentEquals(pkg);

        if (j.state == 2) {
            // '보내기'를 누른 뒤: 버튼이 화면에서 사라져야만 성공으로 본다
            if (now - j.stateAt < 1200) return;
            AccessibilityNodeInfo btn = kakao ? findSend(root) : null;
            if (btn == null) {
                finish(j, true, null);
            } else if (j.clicks < 3 && now - j.stateAt > 2500) {
                press(btn, j);
                j.stateAt = now;
            } else if (now - j.stateAt > 4000) {
                finish(j, false, "'보내기'를 눌러도 화면이 그대로임");
            }
            return;
        }
        if (!kakao) return;

        if (j.state == 0) {
            AccessibilityNodeInfo n = findRoom(root, j.room);
            if (n != null && clickUp(n)) {
                j.state = 1;
                j.stateAt = now;
                return;
            }
            // 목록에 바로 안 보이면 검색창에 방 이름 입력
            if (!j.searched && now - j.stateAt > 2000) {
                AccessibilityNodeInfo et = findEditText(root);
                if (et != null) {
                    Bundle b = new Bundle();
                    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, j.room);
                    j.searched = et.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                }
            }
            return;
        }

        // state 1: 방이 선택됐으니 '1 보내기' 버튼을 누른다
        if (now - j.stateAt < 500) return;
        AccessibilityNodeInfo btn = findSend(root);
        if (btn != null) {
            if (SendButton.count(label(btn)) > 1) {
                finish(j, false, "방이 2개 이상 선택돼서 보내지 않음");
                return;
            }
            if (press(btn, j)) {
                j.state = 2;
                j.stateAt = now;
                return;
            }
        }
        if (now - j.stateAt > 6000) finish(j, false, "'보내기' 버튼을 찾지 못함");
    }

    /** 일반 클릭, 안 되면 버튼 위치를 직접 터치 */
    private boolean press(AccessibilityNodeInfo n, Job j) {
        j.clicks++;
        if (j.clicks == 1 && clickUp(n)) return true;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        Path p = new Path();
        p.moveTo(r.centerX(), r.centerY());
        return dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    private void finish(Job j, boolean ok, String reason) {
        if (job != j) return;
        if (!ok) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            Prefs.log(this, "공유 방식 실패 원인: " + reason + " / 화면 글자: " + visibleTexts(root));
        }
        job = null;
        main.removeCallbacks(tick);
        performGlobalAction(GLOBAL_ACTION_HOME);
        j.cb.done(ok);
    }

    /* ---------- 화면 탐색 도구 ---------- */

    /** 방 이름과 똑같은 글자. 위쪽 폴더 탭과 이름이 겹칠 수 있어 가장 아래 것을 고른다. */
    private static AccessibilityNodeInfo findRoom(AccessibilityNodeInfo root, String text) {
        List<AccessibilityNodeInfo> list = root.findAccessibilityNodeInfosByText(text);
        if (list == null) return null;
        AccessibilityNodeInfo best = null;
        for (AccessibilityNodeInfo n : list) {
            if (n.isEditable()) continue;
            if (!same(n.getText(), text) && !same(n.getContentDescription(), text)) continue;
            if (best == null || top(n) > top(best)) best = n;
        }
        return best;
    }

    private static int top(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return r.top;
    }

    private static boolean same(CharSequence cs, String text) {
        return cs != null && cs.toString().trim().equals(text);
    }

    /** '보내기' 버튼. 화면 가장 아래 것을 고른다. */
    private static AccessibilityNodeInfo findSend(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo best = null;
        for (AccessibilityNodeInfo n : all(root)) {
            if (n.isEditable() || SendButton.count(label(n)) == SendButton.NOT_SEND) continue;
            if (best == null || top(n) > top(best)) best = n;
        }
        return best;
    }

    private static AccessibilityNodeInfo findEditText(AccessibilityNodeInfo root) {
        for (AccessibilityNodeInfo n : all(root)) {
            CharSequence cls = n.getClassName();
            if (n.isEditable() || (cls != null && cls.toString().contains("EditText"))) return n;
        }
        return null;
    }

    private static String label(AccessibilityNodeInfo n) {
        CharSequence cs = n.getText();
        if (cs == null || cs.length() == 0) cs = n.getContentDescription();
        if (cs == null) return null;
        String s = cs.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean clickUp(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 6 && cur != null; i++) {
            if (cur.isClickable() && cur.isEnabled()) return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            cur = cur.getParent();
        }
        return false;
    }

    private static List<AccessibilityNodeInfo> all(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        if (root == null) return out;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        while (!q.isEmpty() && out.size() < 600) {
            AccessibilityNodeInfo n = q.poll();
            out.add(n);
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo ch = n.getChild(i);
                if (ch != null) q.add(ch);
            }
        }
        return out;
    }

    private static String visibleTexts(AccessibilityNodeInfo root) {
        if (root == null) return "(화면 없음)";
        CharSequence pkg = root.getPackageName();
        if (pkg == null || !KAKAO.contentEquals(pkg)) return "(카톡이 아닌 화면: " + pkg + ")";
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(root.getPackageName()).append("] ");
        int count = 0;
        for (AccessibilityNodeInfo n : all(root)) {
            String s = label(n);
            if (s == null) continue;
            if (s.length() > 20) s = s.substring(0, 20) + "…";
            sb.append(s).append(" | ");
            if (++count >= 30) break;
        }
        return sb.toString();
    }
}
