package kr.golfforward;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 설정 화면 (한 페이지) */
public class MainActivity extends Activity {

    private static final int REQ_SMS = 1;
    private static final int REQ_NOTI = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private LinearLayout root;
    private EditText roomEdit, golfEdit, requiredEdit, excludeEdit, testEdit;
    private LinearLayout roomsBox, permBox;
    private TextView statusText, logText, testResult;
    private Switch enabledSwitch;

    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshStatus();
            refreshLog();
            ui.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Forwarder.get(this);

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(40));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = text("골프예약 전달기", 22, true);
        root.addView(title);
        root.addView(text("버전 " + BuildConfig.VERSION_NAME, 13, false));

        root.addView(button("🛠 오류 보내기 (Claude)", v -> sendReport()));
        root.addView(hint("누르면 오류 정보가 복사되고 Claude 앱이 열려요. 대화창에 붙여넣고 보내세요."));

        // 상태
        section("작동 상태");
        enabledSwitch = new Switch(this);
        enabledSwitch.setText("자동 전달 켜기");
        enabledSwitch.setTextSize(16);
        enabledSwitch.setChecked(Prefs.enabled(this));
        enabledSwitch.setOnCheckedChangeListener((b, on) -> {
            Prefs.setEnabled(this, on);
            Prefs.log(this, on ? "자동 전달 켬" : "자동 전달 끔");
        });
        root.addView(enabledSwitch);
        statusText = text("", 14, false);
        root.addView(statusText);

        // 단톡방
        section("보낼 단톡방 이름");
        root.addView(hint("카톡 채팅 목록에 보이는 방 이름과 띄어쓰기까지 똑같이 입력하세요."));
        roomEdit = edit(Prefs.room(this), false);
        root.addView(roomEdit);
        root.addView(button("저장", v -> {
            Prefs.setRoom(this, roomEdit.getText().toString());
            Prefs.log(this, "단톡방 이름 저장: " + Prefs.room(this));
            toast("저장했어요");
            Forwarder.get(this).kick();
        }));
        root.addView(hint("최근 알림이 온 단톡방 (눌러서 선택):"));
        roomsBox = new LinearLayout(this);
        roomsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(roomsBox);

        // 권한
        section("권한 (모두 ✅ 여야 해요)");
        permBox = new LinearLayout(this);
        permBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(permBox);
        root.addView(hint("알림 접근·접근성이 회색으로 막혀 있으면: 휴대폰 설정 > 애플리케이션 > 골프예약 전달기 > 오른쪽 위 ⋮ > '제한된 설정 허용'을 먼저 누르세요."));

        // 테스트
        section("테스트");
        root.addView(button("단톡방으로 테스트 메시지 보내기", v -> {
            String time = new SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(new Date());
            Forwarder.get(this).submitTest("[골프예약 전달기 테스트] 이 메시지가 보이면 전송이 정상입니다. (" + time + ")");
            toast("보냈어요. 아래 기록을 확인하세요");
        }));
        root.addView(hint("문자를 붙여넣고 [인식 확인]을 누르면 골프 예약으로 인식되는지만 보여줘요 (전송 안 함)."));
        testEdit = edit("", true);
        root.addView(testEdit);
        root.addView(button("인식 확인", v -> {
            boolean ok = Prefs.filter(this).matches(testEdit.getText().toString());
            testResult.setText(ok ? "✅ 골프 예약으로 인식돼요" : "❌ 골프 예약이 아니라고 판단해요");
        }));
        testResult = text("", 15, true);
        root.addView(testResult);

        // 기록
        section("최근 기록");
        LinearLayout logButtons = new LinearLayout(this);
        logButtons.addView(button("밀린 전송 지금 다시 시도", v -> {
            Forwarder.get(this).retryNow();
            toast("다시 시도해요");
        }));
        logButtons.addView(button("기록 지우기", v -> {
            Prefs.clearLog(this);
            refreshLog();
        }));
        root.addView(logButtons);
        logText = text("", 13, false);
        logText.setTextIsSelectable(true);
        root.addView(logText);

        // 키워드
        section("인식 단어 (쉼표로 구분)");
        root.addView(hint("① 예약 단어 중 하나 + ② 골프 단어 중 하나가 있고, ③ 제외 단어가 없으면 전달해요."));
        root.addView(text("① 예약 단어", 14, true));
        requiredEdit = edit(Prefs.requiredWords(this), true);
        root.addView(requiredEdit);
        root.addView(text("② 골프 단어", 14, true));
        golfEdit = edit(Prefs.golfWords(this), true);
        root.addView(golfEdit);
        root.addView(text("③ 제외 단어", 14, true));
        excludeEdit = edit(Prefs.excludeWords(this), true);
        root.addView(excludeEdit);
        LinearLayout wordButtons = new LinearLayout(this);
        wordButtons.addView(button("단어 저장", v -> {
            Prefs.setWords(this, golfEdit.getText().toString(), requiredEdit.getText().toString(),
                    excludeEdit.getText().toString());
            Prefs.log(this, "인식 단어 저장");
            toast("저장했어요");
        }));
        wordButtons.addView(button("기본값으로", v -> {
            golfEdit.setText(GolfFilter.DEFAULT_GOLF);
            requiredEdit.setText(GolfFilter.DEFAULT_REQUIRED);
            excludeEdit.setText(GolfFilter.DEFAULT_EXCLUDE);
            toast("[단어 저장]을 눌러야 적용돼요");
        }));
        root.addView(wordButtons);

        // 업데이트
        section("업데이트");
        root.addView(hint("30분마다 새 버전을 자동으로 확인해서 설치해요."));
        root.addView(button("지금 업데이트 확인", v -> {
            Updater.check(this, true);
            toast("확인 중… 최근 기록을 보세요");
        }));
        root.addView(hint("자동 설치가 안 되면 아래 버튼으로 받아서 설치하세요. 설정은 그대로 남아요."));
        root.addView(button("브라우저로 받아서 설치", v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Updater.directUrl())));
            } catch (Exception e) {
                toast("브라우저를 열 수 없어요");
            }
        }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refresher);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SMS && SmsReader.hasPermission(this)) {
            SmsReader.initBaseline(this);
            NotiListener.onSmsPermissionGranted();
        }
        refreshStatus();
    }

    /* ---------- 오류 보내기 ---------- */

    private void sendReport() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("오류 보고", report()));
        toast("복사했어요. Claude 대화창에 붙여넣으세요");
        Intent open = getPackageManager().getLaunchIntentForPackage("com.anthropic.claude");
        if (open == null) open = new Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/recents"));
        try { startActivity(open); } catch (Exception e) { toast("Claude를 직접 열어 붙여넣어 주세요"); }
    }

    private String report() {
        String kakao;
        try { kakao = getPackageManager().getPackageInfo(NotiListener.KAKAO, 0).versionName; }
        catch (Exception e) { kakao = "확인 안 됨"; }
        PowerManager pm = getSystemService(PowerManager.class);
        KeyguardManager km = getSystemService(KeyguardManager.class);
        String room = Prefs.room(this);
        StringBuilder sb = new StringBuilder();
        sb.append("[골프예약 전달기 오류 보고] 원인을 찾아 고치고 새 버전을 올려줘. (GitHub: ")
                .append(BuildConfig.UPDATE_REPO).append(")\n");
        sb.append("앱 ").append(BuildConfig.VERSION_NAME).append(" / ").append(Build.MODEL)
                .append(" / 안드로이드 ").append(Build.VERSION.RELEASE).append(" / 카톡 ").append(kakao).append('\n');
        sb.append("켜짐=").append(Prefs.enabled(this)).append(", 감시=").append(NotiListener.isRunning())
                .append(", 접근성 설정=").append(accessibilityEnabled()).append(", 접근성 작동=").append(ShareSendService.isRunning())
                .append(", 문자권한=").append(SmsReader.hasPermission(this))
                .append(", 배터리예외=").append(pm != null && pm.isIgnoringBatteryOptimizations(getPackageName()))
                .append(", 설치허용=").append(getPackageManager().canRequestPackageInstalls())
                .append(", 화면잠금=").append(km != null && km.isKeyguardSecure()).append('\n');
        sb.append("단톡방='").append(room).append("', 빠른전송=").append(KakaoNoti.hasSession(room))
                .append(", 대기=").append(Prefs.queueSize(this)).append("건\n\n[최근 기록]\n");
        List<String> logs = Prefs.logs(this);
        for (int i = 0; i < Math.min(logs.size(), 40); i++) sb.append(logs.get(i)).append('\n');
        String screen = Prefs.lastScreen(this);
        if (!screen.isEmpty()) sb.append("\n[마지막 실패 때 카톡 화면 구조]\n").append(screen);
        return sb.toString();
    }

    /* ---------- 새로고침 ---------- */

    private void refreshStatus() {
        String room = Prefs.room(this);
        StringBuilder sb = new StringBuilder();
        sb.append("감시: ").append(NotiListener.isRunning() ? "작동 중" : "꺼짐 (알림 접근 권한 확인)").append('\n');
        sb.append("빠른 전송: ").append(room.isEmpty() ? "단톡방 이름 없음"
                : KakaoNoti.hasSession(room) ? "준비됨" : "단톡방에 새 메시지가 오면 준비됨").append('\n');
        sb.append("공유 방식: ").append(ShareSendService.isRunning() ? "사용 가능" : "꺼짐 (접근성 권한)").append('\n');
        sb.append("전송 대기: ").append(Prefs.queueSize(this)).append("건");
        statusText.setText(sb.toString());

        // 최근 단톡방
        roomsBox.removeAllViews();
        List<String> rooms = Prefs.recentRooms(this);
        if (rooms.isEmpty()) roomsBox.addView(hint("(아직 없음 - 단톡방에 메시지가 오면 여기에 떠요)"));
        for (String r : rooms) {
            Button b = button(r, v -> {
                roomEdit.setText(r);
                Prefs.setRoom(this, r);
                Prefs.log(this, "단톡방 이름 저장: " + r);
                toast("'" + r + "' 저장했어요");
                Forwarder.get(this).kick();
            });
            roomsBox.addView(b);
        }

        // 권한
        permBox.removeAllViews();
        perm("알림 접근 (문자·카톡 감지)", notificationAccessGranted(),
                () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        perm("문자 읽기 (문자 원문)", SmsReader.hasPermission(this),
                () -> requestPermissions(new String[]{Manifest.permission.READ_SMS}, REQ_SMS));
        perm("접근성 (공유 방식 전송)", accessibilityEnabled(),
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        PowerManager pm = getSystemService(PowerManager.class);
        perm("배터리 제한 없음 (꺼짐 방지)", pm != null && pm.isIgnoringBatteryOptimizations(getPackageName()),
                () -> startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()))));
        if (Build.VERSION.SDK_INT >= 33) {
            perm("알림 표시 (업데이트 안내)",
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                    () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTI));
        }
        perm("앱 설치 허용 (자동 업데이트)", getPackageManager().canRequestPackageInstalls(),
                () -> startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()))));
    }

    private void refreshLog() {
        List<String> logs = Prefs.logs(this);
        StringBuilder sb = new StringBuilder();
        int n = Math.min(logs.size(), 40);
        for (int i = 0; i < n; i++) sb.append(logs.get(i)).append('\n');
        logText.setText(sb.length() == 0 ? "(기록 없음)" : sb.toString());
    }

    private boolean notificationAccessGranted() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationListenerAccessGranted(new ComponentName(this, NotiListener.class));
    }

    private boolean accessibilityEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        ComponentName cn = new ComponentName(this, ShareSendService.class);
        return s.contains(cn.flattenToString()) || s.contains(cn.flattenToShortString());
    }

    /* ---------- 화면 도구 ---------- */

    private void perm(String label, boolean ok, Runnable open) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text((ok ? "✅ " : "❌ ") + label, 15, false);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!ok) {
            row.addView(button("켜기", v -> {
                try { open.run(); } catch (Exception e) { toast("설정 화면을 열 수 없어요"); }
            }));
        }
        permBox.addView(row);
    }

    private void section(String s) {
        TextView t = text(s, 17, true);
        t.setPadding(0, dp(22), 0, dp(6));
        t.setTextColor(Color.rgb(20, 90, 50));
        root.addView(t);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.rgb(30, 30, 30));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private TextView hint(String s) {
        TextView t = text(s, 13, false);
        t.setTextColor(Color.rgb(110, 110, 110));
        return t;
    }

    private EditText edit(String value, boolean multiline) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(15);
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(2);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
