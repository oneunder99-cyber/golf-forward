package kr.golfforward;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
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
    private static final String[] CONFIRM_WORDS = {"확인", "보내기", "전송"};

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
        int tabTries = 0, extraConfirms = 0;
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
            finish(j, false, "시간 초과");
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        CharSequence pkg = root.getPackageName();
        if (pkg == null || !KAKAO.contentEquals(pkg)) return;

        if (j.state == 0) {
            AccessibilityNodeInfo n = findExact(root, j.room);
            if (n != null && clickUp(n)) {
                j.state = 1;
                j.stateAt = now;
                return;
            }
            // 친구 목록이 먼저 보이면 '채팅' 탭으로
            if (now - j.stateAt > 1500 && j.tabTries < 2) {
                AccessibilityNodeInfo tab = findExact(root, "채팅");
                if (tab != null) clickUp(tab);
                j.tabTries++;
                j.stateAt = now;
                return;
            }
            // 그래도 안 보이면 검색창에 방 이름 입력
            if (!j.searched && now - j.startedAt > 5000) {
                AccessibilityNodeInfo et = findEditText(root);
                if (et != null) {
                    Bundle b = new Bundle();
                    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, j.room);
                    et.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                }
                j.searched = true;
                j.stateAt = now;
            }
        } else if (j.state == 1) {
            if (now - j.stateAt < 400) return;
            AccessibilityNodeInfo btn = findButton(root);
            if (btn != null && clickUp(btn)) {
                j.state = 2;
                j.stateAt = now;
                return;
            }
            // 방을 누르자마자 바로 보내지는 화면이면 확인 버튼이 없음
            if (now - j.stateAt > 5000) {
                Prefs.log(this, "확인 버튼 없이 마무리 (단톡방에 올라갔는지 한 번 확인해 주세요)");
                finish(j, true, null);
            }
        } else {
            if (now - j.stateAt < 1200) return;
            AccessibilityNodeInfo btn = findButton(root);
            if (btn != null && j.extraConfirms < 1) {   // 한 번 더 묻는 화면 대비
                clickUp(btn);
                j.extraConfirms++;
                j.stateAt = now;
                return;
            }
            finish(j, true, null);
        }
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

    private static AccessibilityNodeInfo findExact(AccessibilityNodeInfo root, String text) {
        List<AccessibilityNodeInfo> list = root.findAccessibilityNodeInfosByText(text);
        if (list == null) return null;
        for (AccessibilityNodeInfo n : list) {
            if (n.isEditable()) continue;
            if (same(n.getText(), text) || same(n.getContentDescription(), text)) return n;
        }
        return null;
    }

    private static boolean same(CharSequence cs, String text) {
        return cs != null && cs.toString().trim().equals(text);
    }

    private static AccessibilityNodeInfo findButton(AccessibilityNodeInfo root) {
        for (AccessibilityNodeInfo n : all(root)) {
            String s = label(n);
            if (s == null) continue;
            for (String w : CONFIRM_WORDS) {
                if (s.equals(w) || (s.startsWith(w) && s.length() <= w.length() + 4)) return n;
            }
        }
        return null;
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
