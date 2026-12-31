package kr.golfforward;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;

/** 화면을 켜고(잠금화면이 없거나 스와이프일 때 해제) 카톡 공유 화면을 연 뒤 바로 닫힌다. */
public class WakeShareActivity extends Activity {

    static final String EXTRA_TEXT = "text";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        setTurnScreenOn(true);

        final String text = getIntent().getStringExtra(EXTRA_TEXT);
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) {
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override public void onDismissSucceeded() { openKakaoShare(text); }
                @Override public void onDismissError() { openKakaoShare(text); }
                @Override public void onDismissCancelled() {
                    Prefs.log(WakeShareActivity.this, "화면 잠금을 풀 수 없음 (법인폰 화면 잠금을 '없음' 또는 '스와이프'로)");
                    finish();
                }
            });
        } else {
            openKakaoShare(text);
        }
    }

    private void openKakaoShare(String text) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, text);
            send.setPackage(NotiListener.KAKAO);
            // 지난번 공유 화면이 남아 있으면 옛 내용이 나갈 수 있어서 항상 새로 연다
            send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(send);
        } catch (Exception e) {
            Prefs.log(this, "카톡 공유 화면 열기 실패: " + e.getClass().getSimpleName());
        }
        finish();
    }
}
